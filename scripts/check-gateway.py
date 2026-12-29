#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Drive the release executable and generated Kotlin interface through a disposable Kafka topic."""
import argparse
import base64
import hashlib
import hmac
import http.client
import http.server
import json
import os
from pathlib import Path
import queue
import secrets
import subprocess
import tempfile
import threading
import time
import uuid

from device_checks import ENGINE, RUNNER, SUITES, emulator, installed, stage_result, verify

FRONT = "https://front.invalid/base/"
ACCOUNT, SPACE = str(uuid.uuid4()), str(uuid.uuid4())
TOPIC = "huly-integration-" + uuid.uuid4().hex
BROKER = os.environ["GATEWAY_TEST_BROKER"]
SECRET = secrets.token_hex(32).encode()
BUILD = Path(os.getenv("CARGO_TARGET_DIR", "target")).resolve()
HOST = Path("target/android/host").resolve()
MESSAGES = queue.Queue()


def token():
    def encode(data):
        return base64.urlsafe_b64encode(data).rstrip(b"=")
    claims = {"account": ACCOUNT, "workspace": SPACE, "exp": int(time.time()) + 120}
    body = encode(b'{"alg":"HS256","typ":"JWT"}') + b"." + encode(json.dumps(claims).encode())
    return (body + b"." + encode(hmac.digest(SECRET, body, hashlib.sha256))).decode()


class Relay(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        assert self.path == "/push/device"
        assert self.headers["Content-Type"] == "application/octet-stream"
        assert "Authorization" not in self.headers
        MESSAGES.put((self.headers.get_all("TTL"), self.rfile.read(int(self.headers["Content-Length"]))))
        self.send_response(201)
        self.end_headers()


def rpk(*args, data=None):
    subprocess.run(["rpk", "topic", *args, "-X", "brokers=" + BROKER],
                   check=True, input=data, timeout=30)


def call(port, method, path, body=None):
    client = http.client.HTTPConnection("127.0.0.1", port, timeout=6)
    try:
        client.request(method, path, json.dumps(body) if body else None,
                       {"Authorization": "Bearer " + token(), "Content-Type": "application/json"})
        response = client.getresponse()
        content = response.read()
        assert response.status in (200, 204), (response.status, path)
        return json.loads(content) if content else None
    finally:
        client.close()


def deliver(keys, prefix, port):
    request = dict(provider="unifiedpush", endpoint=prefix + "device", publicKey=keys["publicKey"])
    receipt = call(port, "POST", "/v1/devices/register", request)
    assert receipt["id"] == keys["device"]
    params = {"title": "Confidential", "message": "Private update"}
    event = {"_class": "core:class:TxCreateDoc", "objectId": "note.1",
             "objectClass": "notification:class:MentionInboxNotification",
             "attributes": {"user": ACCOUNT, "isViewed": False, "intlParams": params}}
    before = int(time.time())
    rpk("produce", TOPIC, "-H", "workspace:" + SPACE, "-k", "partition",
        data=(json.dumps(event) + "\n").encode())
    headers, wire = MESSAGES.get(timeout=45)
    assert headers and len(headers) == 1 and headers[0].isascii() and headers[0].isdecimal()
    ttl = int(headers[0])
    expires = receipt["expiresAt"]
    assert 0 < ttl <= 120 and expires - int(time.time()) <= ttl <= expires - before
    print(f"UnifiedPush TTL {ttl}s respected the registration deadline", flush=True)
    assert len(wire) <= 4096 and set(json.loads(wire)) == {"device", "frame", "v"}
    for value in (SPACE, ACCOUNT, FRONT, *params.values()):
        assert value.encode() not in wire
    expected = dict(id="note.1", title=params["title"], body=params["message"],
                    link=FRONT + "workbench/" + SPACE + "/inbox/note.1")
    return receipt["id"], wire, expected


def android(serial, prefix, port):
    adb = emulator(serial, ["bridge"])
    package, _, cases = SUITES["bridge"]

    def stage(name, *extras):
        case = f"{ENGINE}.DeviceEngineTest#workspaceDeliveryKeysSurviveReopenAndChangeOnRevocation"
        args = ["-e", "class", case, "-e", "gatewayStage", name,
                "-e", "account", ACCOUNT, "-e", "workspace", SPACE, *extras]
        output = adb("shell", "am", "instrument", "-w", "-r", *args, f"{package}/{RUNNER}", timeout=180)
        try:
            result = stage_result(output, case)
        except ValueError as error:
            raise RuntimeError(f"gateway instrumentation {name} failed: {output}") from error
        print(f"Android {name} test passed", flush=True)
        return result

    with installed(adb, "bridge"):
        result = adb("shell", "am", "instrument", "-w", "-r", f"{package}/{RUNNER}", timeout=600)
        print(result, flush=True)
        verify(result, cases)
        keys = stage("register")
        device, wire, expected = deliver(keys, prefix, port)
        frame = base64.urlsafe_b64encode(wire).rstrip(b"=").decode()
        received = stage("receive", "-e", "frame", frame)
        assert received == expected
        call(port, "DELETE", "/v1/devices/" + device)
        print("Redpanda, gateway, local relay, Android Keystore, SQLCipher reopen, JNI decryption and revoke passed")


def exercise(directory, prefix, port):
    jars = os.pathsep.join([str(HOST / "push.jar"), str(HOST / "check.jar"), os.environ["JNA_JAR"]])
    with subprocess.Popen(["java", "-Djna.library.path=" + str(BUILD / "debug"), "-cp", jars,
                           "PushReceiverKt", str(directory), FRONT, ACCOUNT, SPACE],
                          text=True, stdin=subprocess.PIPE, stdout=subprocess.PIPE) as jvm:
        try:
            keys = json.loads(jvm.stdout.readline())
            device, wire, expected = deliver(keys, prefix, port)
            output, _ = jvm.communicate(input=keys["device"] + "\n" + wire.decode() + "\n", timeout=20)
            assert jvm.returncode == 0
            assert json.loads(output) == expected
            call(port, "DELETE", "/v1/devices/" + device)
            print("Redpanda, release gateway, local UnifiedPush relay, reopened Kotlin/SQLCipher engine and revoke passed")
        finally:
            if jvm.poll() is None:
                jvm.kill()


def run(directory, port, prefix, serial):
    key, secret = directory / "key", directory / "secret"
    key.write_bytes(secrets.token_bytes(32))
    secret.write_bytes(SECRET)
    env = {k: os.environ[k] for k in ("PATH", "LD_LIBRARY_PATH") if k in os.environ}
    env.update(HULY_SECRET_FILE=str(secret), GATEWAY_KEY_FILE=str(key), GATEWAY_BIND=f"127.0.0.1:{port}",
               GATEWAY_DATABASE=str(directory / "gateway"), HULY_FRONT_URL=FRONT,
               HULY_TRANSACTOR_URL="wss://127.0.0.1:1/", UNIFIEDPUSH_PREFIX=prefix,
               KAFKA_TOPIC=TOPIC, KAFKA_GROUP=TOPIC, KAFKA_BROKERS=BROKER)
    with subprocess.Popen([BUILD / "release/huly-mobile-gateway"], env=env) as gateway:
        try:
            for _ in range(100):
                assert gateway.poll() is None
                try:
                    call(port, "GET", "/healthz")
                    break
                except ConnectionRefusedError:
                    time.sleep(.1)
            else:
                raise TimeoutError("Gateway startup")
            if serial is None:
                exercise(directory, prefix, port)
            else:
                android(serial, prefix, port)
        finally:
            gateway.terminate()
            try:
                gateway.wait(10)
            except subprocess.TimeoutExpired:
                gateway.kill()


if __name__ == "__main__":
    if not __debug__:
        raise RuntimeError("run without Python optimization so assertions are enabled")
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", help="use a clean Android emulator instead of the host JVM")
    args = parser.parse_args()
    if args.serial is None:
        subprocess.run(["kotlinc", "-Werror", "-jvm-target", "17", "-classpath", HOST / "check.jar",
                        "scripts/PushReceiver.kt", "-d", HOST / "push.jar"], check=True)
    with tempfile.TemporaryDirectory() as tmp, http.server.HTTPServer(("127.0.0.1", 0), Relay) as server:
        with http.server.HTTPServer(("127.0.0.1", 0), Relay) as reserve:
            api_port = reserve.server_port
        threading.Thread(target=server.serve_forever, daemon=True).start()
        rpk("create", TOPIC, "-p", "1", "-r", "1")
        try:
            run(Path(tmp), api_port, f"http://127.0.0.1:{server.server_port}/push/", args.serial)
        finally:
            server.shutdown()
            rpk("delete", TOPIC)
