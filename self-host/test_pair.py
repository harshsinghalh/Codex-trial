# SPDX-License-Identifier: EPL-2.0
"""Exercise the compiled Kotlin parser against the private host's TLS file format."""

import http.server
import os
from pathlib import Path
import ssl
import subprocess
import tempfile
import threading

import host


class Discovery(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.server.requests.append((self.path, self.headers.get("Authorization")))
        data = b'{"VERSION":"0.7.426","ACCOUNTS_URL":"_accounts"}'
        self.send_response(200)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, *args):
        pass


def check():
    repo = host.SOURCE.parent
    target = Path(os.getenv("CARGO_TARGET_DIR", repo / "target")).resolve()
    jars = [repo / "target/android/host/check.jar", os.environ["JNA_JAR"]]
    jars.append(Path(os.environ["ANDROID_HOME"]) / "platforms/android-36/android.jar")
    for module in ("feature/auth", "core/media"):
        jars.append(repo / "android" / module / "build/tmp/kotlin-classes/debug")
    with tempfile.TemporaryDirectory() as temp, http.server.HTTPServer(("127.0.0.1", 0), Discovery) as server:
        folder = Path(temp)
        host.tls(folder, "127.0.0.1")
        profile = folder / host.PAIR
        profile.write_text(profile.read_text().replace(":8443/", f":{server.server_port}/"))
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.load_cert_chain(folder / "server.crt", folder / "server.key")
        server.socket = ctx.wrap_socket(server.socket, server_side=True)
        server.requests = []
        worker = threading.Thread(target=server.serve_forever, daemon=True)
        worker.start()
        try:
            subprocess.run(
                [
                    "java",
                    f"-Djna.library.path={target / 'debug'}",
                    "-cp",
                    os.pathsep.join(map(str, jars)),
                    host.SOURCE / "CheckPair.java",
                    profile,
                ],
                check=True,
                timeout=75,
            )
            if server.requests != [("/config.json", None)]:
                raise AssertionError("Expected exactly one anonymous discovery request.")
        finally:
            server.shutdown()
            worker.join()


if __name__ == "__main__":
    check()
