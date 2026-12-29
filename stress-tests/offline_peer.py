# SPDX-License-Identifier: EPL-2.0
"""Loopback-only Huly subset and a lossy packet relay for the mobile driver."""
import asyncio
import contextlib
import json
import os
from pathlib import Path
import resource
import socket
import ssl
import sys
import time

from websockets.asyncio.server import serve
from websockets.exceptions import ConnectionClosed

HOST = "127.0.0.1"
COUNT = 500
LIMIT_KIB = 220 * 1024


def port(listener):
    return listener.sockets[0].getsockname()[1]


class Relay:
    """Forward ordered TLS bytes across a lossy UDP hop in each direction.

    Drop actual datagrams at the receiving end and retransmit the same bytes
    after a short delay. Apply the two long stalls independently. The mobile
    client still uses normal TCP, TLS and HTTP or WebSocket framing.
    """
    def __init__(self):
        self.attempts = self.drops = self.spikes = self.offline = 0
        self.online = False
        self.errors = []

    async def pipe(self, reader, writer):
        loop = asyncio.get_running_loop()
        with socket.socket(type=socket.SOCK_DGRAM) as tx, socket.socket(type=socket.SOCK_DGRAM) as rx:
            for sock in (tx, rx):
                sock.setblocking(False)
                sock.bind((HOST, 0))
            tx.connect(rx.getsockname())
            rx.connect(tx.getsockname())
            while chunk := await reader.read(1200):
                while True:
                    await loop.sock_sendall(tx, chunk)
                    received = await loop.sock_recv(rx, 1200)
                    assert received == chunk
                    seq = self.attempts
                    self.attempts += 1
                    if seq % 10 not in (0, 3, 6):
                        break
                    self.drops += 1
                    await asyncio.sleep(0.001)
                if seq in (1501, 8001):
                    self.spikes += 1
                    await asyncio.sleep(2)
                writer.write(received)
                await writer.drain()

    def connect(self, upstream):
        async def relay(reader, writer):
            if not self.online:
                self.offline += 1
                writer.close()
                return
            tasks = []
            peer = None
            try:
                remote, peer = await asyncio.open_connection(HOST, upstream)
                tasks = [asyncio.create_task(self.pipe(reader, peer)), asyncio.create_task(self.pipe(remote, writer))]
                await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
            except ConnectionError:
                pass
            finally:
                for task in tasks:
                    task.cancel()
                for result in await asyncio.gather(*tasks, return_exceptions=True):
                    if isinstance(result, BaseException) and not isinstance(result, (asyncio.CancelledError, ConnectionError)):
                        self.errors.append(str(result))
                writer.close()
                if peer:
                    peer.close()
        return relay


class Peer:
    def __init__(self):
        self.ledger, self.docs, self.blobs = {}, {}, {}
        golden = Path(__file__).resolve().parents[1] / "protocol-fixtures/golden/document-queries.json"
        self.compact = json.loads(golden.read_text())["compact"]
        self.lookup_pages = 0
        self.commits = set()
        self.receipts = set()
        self.interruptions = {"edit-0", "reorder-149", "create-comment-274", "pair-128"}
        self.upload_interruptions = 0
        self.duplicates = self.puts = self.selections = 0
        self.errors = []

    def apply(self, tx):
        tid = tx["_id"]
        if tid in self.commits:
            self.duplicates += 1
            raise ValueError("duplicate transaction " + tid)
        self.commits.add(tid)
        grouped = tx["_class"] == "core:class:TxApplyIf"
        if grouped:
            assert not tx["match"] and not tx["notMatch"] and len(tx["txes"]) == 2
        for edit in tx["txes"] if grouped else [tx]:
            key = edit["objectId"]
            assert edit["_id"] not in self.ledger
            self.ledger[edit["_id"]] = edit
            if edit["_class"] == "core:class:TxCreateDoc":
                assert key not in self.docs
                doc = self.docs[key] = dict(edit["attributes"], _id=key, _class=edit["objectClass"],
                                             space=edit["objectSpace"], createdOn=edit["modifiedOn"],
                                             createdBy=edit["modifiedBy"])
                if "collection" in edit:
                    assert edit["attachedTo"] in self.docs
                    for field in ("attachedTo", "attachedToClass", "collection"):
                        doc[field] = edit[field]
                if doc["_class"] == "drive:class:FileVersion":
                    assert doc["file"] in self.blobs
            else:
                assert edit["_class"] == "core:class:TxUpdateDoc"
                doc = self.docs[key]
                ops = edit["operations"]
                if "$inc" in ops:
                    doc["estimation"] += ops["$inc"]["estimation"]
                else:
                    assert doc["rank"] != ops["rank"]
                    doc.update(ops)
            doc.update(modifiedOn=edit["modifiedOn"], modifiedBy=edit["modifiedBy"])
        return [{"success": True}, {}] if grouped else {}

    async def rpc(self, ws):
        try:
            assert ws.request.path.startswith("/transactor/workspace-token?sessionId=")
            async for raw in ws:
                if raw == "ping":
                    await ws.send("pong")
                    continue
                request = json.loads(raw)
                method, params = request["method"], request["params"]
                if method == "hello":
                    result = "hello"
                elif method == "getAccount":
                    assert params == []
                    result = {"uuid": "actor", "role": "USER", "primarySocialId": "actor"}
                elif method == "findAll" and params == self.compact["request"]:
                    self.lookup_pages += 1
                    page = self.compact["response"]
                    # The last part carries the dictionary used by both chunks.
                    for index in range(2):
                        part = dict(page, value=page["value"][index * 2:index * 2 + 2])
                        if index == 0:
                            del part["lookupMap"]
                        await ws.send(json.dumps(dict(id=request["id"], result=part,
                            chunk={"index": index, "final": index == 1}, binary=False, useCompression=False)))
                    continue
                elif method == "findAll":
                    kind, query, options = params
                    assert options == {"limit": 1}
                    key = query["_id"]
                    if kind == "core:class:Tx":
                        row = self.ledger.get(key)
                        if row:
                            self.receipts.add(key)
                        result = {"value": [{k: v for k, v in row.items() if k != "_id"}] if row else []}
                    else:
                        row = self.docs[key]
                        assert row["_class"] == kind
                        result = [{k: v for k, v in row.items() if k != "_id"}]
                else:
                    assert method == "tx" and len(params) == 1
                    tx, = params
                    result = self.apply(tx)
                    if tx["_id"] in self.interruptions:
                        self.interruptions.remove(tx["_id"])
                        # A valid frame header followed by only part of the JSON body.
                        ws.transport.write(b'\x81\x20{"id":')
                        ws.transport.close()
                        return
                await ws.send(json.dumps(dict(id=request["id"], result=result,
                                              binary=False, useCompression=False)))
        except ConnectionClosed:
            pass
        except Exception as error:
            self.errors.append(repr(error))
            raise

    async def http(self, reader, writer):
        try:
            while line := await reader.readline():
                method, path, _ = line.decode().split()
                headers = {}
                while (line := await reader.readline()) != b"\r\n":
                    key, value = line.decode().split(":", 1)
                    headers[key.lower()] = value.strip()
                length = int(headers.get("content-length", "0"))
                assert 0 <= length <= 8192
                body = await reader.readexactly(length)
                if method == "GET":
                    assert path == "/front/config.json"
                    result = {"ACCOUNTS_URL": "accounts", "HULYLAKE_URL": "lake"}
                elif method == "POST":
                    assert path == "/front/accounts" and headers["authorization"] == "Bearer account"
                    assert json.loads(body) == {"method": "selectWorkspace", "params": {
                        "workspaceUrl": "team", "kind": "external", "externalRegions": []}}
                    self.selections += 1
                    result = {"result": {"workspace": "team", "endpoint": self.endpoint, "token": "workspace-token"}}
                else:
                    assert method == "PUT" and path.startswith("/front/lake/api/team/")
                    assert headers["authorization"] == "Bearer workspace-token"
                    assert headers["content-type"] == "application/octet-stream"
                    self.puts += 1
                    if self.puts == 4:
                        self.upload_interruptions += 1
                        return
                    key = path.rsplit("/", 1)[-1]
                    assert self.blobs.setdefault(key, body) == body
                    if self.puts == 70:
                        self.upload_interruptions += 1
                        return
                    result = {}
                payload = json.dumps(result).encode()
                writer.write(f"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {len(payload)}\r\n\r\n".encode() + payload)
                await writer.drain()
        except (ConnectionError, asyncio.IncompleteReadError):
            pass
        except Exception as error:
            self.errors.append(repr(error))
            raise
        finally:
            writer.close()

    def validate(self, relay):
        rows = json.loads(Path("snapshot.json").read_text())
        assert not self.errors and not relay.errors, (self.errors, relay.errors)
        assert self.lookup_pages == 1, self.lookup_pages
        assert not self.interruptions and self.upload_interruptions == 2
        assert self.receipts == {"edit-0", "reorder-149", "create-comment-274", "create-file-128"}, self.receipts
        assert self.duplicates == 0 and len(self.commits) == COUNT * 5
        assert len(self.ledger) == COUNT * 6 and len(self.blobs) == COUNT and self.puts == COUNT + 2
        assert len(rows) == len(self.docs) == COUNT * 4
        assert {row["_id"]: row for row in rows} == self.docs
        for n in range(COUNT):
            issue = self.docs[f"issue-{n}"]
            assert issue["status"] == "active" and issue["estimation"] == 1
            assert self.docs[f"comment-{n}"]["attachedTo"] == issue["_id"]
            version = self.docs[self.docs[f"file-{n}"]["file"]]
            assert version["attachedTo"] == f"file-{n}"
            assert self.blobs[version["file"]] == f"attachment-{n:04}\n".encode() * 128
        assert relay.offline >= 2 and relay.spikes == 2 and relay.drops * 10 >= relay.attempts * 3


async def main():
    if not __debug__:
        raise RuntimeError("run with Python assertions enabled")
    tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    tls.load_cert_chain("leaf.pem", "leaf.key")
    relay, peer = Relay(), Peer()
    async with contextlib.AsyncExitStack() as stack:
        rpc = await stack.enter_async_context(serve(peer.rpc, HOST, 0, ssl=tls, ping_interval=None))
        http = await stack.enter_async_context(await asyncio.start_server(peer.http, HOST, 0, ssl=tls))
        gateway = await stack.enter_async_context(await asyncio.start_server(relay.connect(port(rpc)), HOST, 0))
        peer.endpoint = f"wss://{HOST}:{port(gateway)}/transactor"
        front = await stack.enter_async_context(await asyncio.start_server(relay.connect(port(http)), HOST, 0))
        durations = {}
        for phase in ("stage", "replay"):
            start = time.monotonic()
            relay.online = phase == "replay"
            driver = await asyncio.create_subprocess_exec(sys.argv[1], str(port(front)), phase,
                env=dict(os.environ, NO_PROXY=HOST, no_proxy=HOST))
            try:
                status = await asyncio.wait_for(driver.wait(), timeout=240)
            except BaseException:
                if driver.returncode is None:
                    driver.kill()
                    await driver.wait()
                raise
            assert status == 0, (phase, status, peer.errors, relay.errors)
            durations[phase] = round(time.monotonic() - start, 3)
        peer.validate(relay)
        peak = resource.getrusage(resource.RUSAGE_CHILDREN).ru_maxrss
        assert 0 < peak < LIMIT_KIB, peak
        print(json.dumps(dict(operations=len(peer.commits), duplicates=peer.duplicates,
            documents=len(peer.docs), files=len(peer.blobs), lost=0, packet_attempts=relay.attempts,
            dropped=relay.drops, spikes_ms=[2000]*relay.spikes, broken_replies=len(peer.receipts),
            upload_retries=peer.upload_interruptions, selections=peer.selections, driver_peak_kib=peak,
            compact_pages=peer.lookup_pages, seconds=durations)))


if __name__ == "__main__":
    asyncio.run(main())
