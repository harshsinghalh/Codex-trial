# SPDX-License-Identifier: EPL-2.0
"""Exercise the compiled Android bridge against three loopback HTTPS storage APIs."""
import base64
import http.server
import json
import os
from pathlib import Path
import re
import shutil
import socket
import ssl
import subprocess
import tempfile
import threading
import urllib.parse
import uuid

import host

PNG = base64.b64decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
)


class Media(http.server.BaseHTTPRequestHandler):
    def answer(self, value, code=200):
        binary = isinstance(value, bytes)
        payload = value if binary else json.dumps(value).encode()
        self.send_response(code)
        self.send_header("Content-Type", "image/png" if binary else "application/json")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def do_GET(self):
        srv = self.server
        if self.path == "/config.json":
            assert not self.headers.get("Authorization")
            self.answer({"ACCOUNTS_URL": "account", "VERSION": "0.7.426", srv.backend: srv.service})
            return
        assert self.headers["Authorization"] == "Bearer fixture-workspace"
        assert urllib.parse.urlsplit(self.path).path == srv.download + srv.key
        srv.downloaded += 1
        self.answer(PNG)

    def do_POST(self):
        srv = self.server
        body = self.rfile.read(int(self.headers["Content-Length"]))
        if self.path == "/account":
            assert self.headers["Authorization"] == "Bearer fixture-account"
            assert json.loads(body)["method"] == "selectWorkspace"
            self.answer({"result": {"workspace": "chosen", "endpoint": srv.endpoint, "token": "fixture-workspace"}})
            return
        assert self.path == srv.upload and srv.backend != "HULYLAKE_URL"
        assert self.headers["Content-Type"].startswith("multipart/form-data;")
        name = re.search(rb'name="file"; filename="([a-f0-9-]+)"', body)[1].decode()
        assert b"Content-Type: image/png\r\n\r\n" + PNG + b"\r\n--" in body
        self.receive(name)

    def do_PUT(self):
        assert self.server.backend == "HULYLAKE_URL" and self.path.startswith(self.server.upload)
        assert self.headers["Content-Type"] == "image/png"
        assert self.rfile.read(int(self.headers["Content-Length"])) == PNG
        self.receive(self.path.split("/")[-1])

    def receive(self, key):
        assert self.headers["Authorization"] == "Bearer fixture-workspace"
        assert str(uuid.UUID(key)) == key
        assert self.server.key in (None, key)
        self.server.key = key
        self.server.attempts += 1
        self.answer({}, 503 if self.server.attempts == 1 else 200)

    def log_message(self, *args):
        pass


def run(command, backend, service, upload, download):
    with tempfile.TemporaryDirectory() as temp, socket.socket() as ws, \
            http.server.ThreadingHTTPServer(("127.0.0.1", 0), Media) as srv:
        folder = Path(temp)
        host.tls(folder, "127.0.0.1")
        (folder / "input.png").write_bytes(PNG)
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.load_cert_chain(folder / "server.crt", folder / "server.key")
        srv.socket = ctx.wrap_socket(srv.socket, server_side=True)
        ws.bind(("127.0.0.1", 0))
        srv.endpoint = f"wss://127.0.0.1:{ws.getsockname()[1]}/ws"
        srv.backend, srv.service = backend, service
        srv.upload, srv.download = upload, download
        srv.key, srv.attempts, srv.downloaded = None, 0, 0
        thread = threading.Thread(target=srv.serve_forever, daemon=True)
        thread.start()
        try:
            print(backend, flush=True)
            subprocess.run([*command, temp, f"https://127.0.0.1:{srv.server_port}/"], check=True, timeout=60)
            assert (srv.attempts, srv.downloaded) == (2, 1)
        finally:
            srv.shutdown()
            thread.join()


def check():
    repo = host.SOURCE.parent
    target = Path(os.getenv("CARGO_TARGET_DIR", repo / "target")).resolve()
    gradle = Path(os.getenv("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1"
    kotlin = Path(shutil.which("kotlinc")).resolve().parents[1]
    bridge = repo / "android/core/engine-bridge/build/tmp/kotlin-classes"
    variant = os.getenv("HULY_MEDIA_VARIANT", "debug")
    assert variant in ("debug", "release")
    jars = [repo / "target/android/host/check.jar", os.environ["JNA_JAR"],
            kotlin / "lib/kotlinx-coroutines-core-jvm.jar", bridge / variant]
    if "JSON_JAR" in os.environ:
        jars.append(os.environ["JSON_JAR"])
    else:
        jars.append(next(gradle.glob("org.json/json/20250517/*/json-20250517.jar")))
    jars.append(next(gradle.glob("org.jetbrains.kotlinx/kotlinx-collections-immutable-jvm/0.4.0/*/*.jar")))
    cp = os.pathsep.join(map(str, jars))
    with tempfile.TemporaryDirectory() as temp:
        subprocess.run(["kotlinc", "-Werror", "-jvm-target", "17", "-cp", cp,
                        host.SOURCE / "CheckMedia.kt", "-d", temp], check=True)
        command = ["java", f"-Djna.library.path={target / 'debug'}", "-cp", cp + os.pathsep + temp, "CheckMediaKt"]
        run(command, "UPLOAD_URL", "files", "/files/chosen", "/files/chosen/")
        run(command, "DATALAKE_URL", "objects", "/objects/upload/form-data/chosen", "/objects/blob/chosen/")
        run(command, "HULYLAKE_URL", "objects", "/objects/api/chosen/", "/objects/api/chosen/")


if __name__ == "__main__":
    check()
