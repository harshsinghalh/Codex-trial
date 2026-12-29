# SPDX-License-Identifier: EPL-2.0
"""Exercise the real nginx directives with loopback listeners and an isolated upstream."""

import http.client
import http.server
import json
import os
from pathlib import Path
import re
import socket
import ssl
import subprocess
import tempfile
import threading
import time
import unittest

import host


class Echo(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        data = json.dumps(
            [
                self.path,
                self.headers["Host"],
                self.headers["X-Forwarded-Proto"],
                self.headers["X-Forwarded-For"],
                self.headers.get("Upgrade"),
            ]
        ).encode()
        self.send_response(200)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, *args):
        pass


class PrivateProxy(unittest.TestCase):
    def setUp(self):
        self.scratch = tempfile.TemporaryDirectory()
        self.addCleanup(self.scratch.cleanup)
        self.server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Echo)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(self.server.shutdown)
        self.ip = "192.168.210.9"
        self.host = self.ip + ":8443"
        root = Path(self.scratch.name) / "test"
        host.setup(root, self.ip, "192.168.210.51")
        self.ctx = ssl.create_default_context(cafile=str(root / "ca.crt"))
        template = (root / "nginx.conf").read_text()
        with socket.socket() as reserve:
            reserve.bind(("127.0.0.1", 0))
            self.port = reserve.getsockname()[1]
        site = (
            template.replace("listen 8443 ssl", f"listen 127.0.0.1:{self.port} ssl")
            .replace("/etc/nginx/tls/", str(root) + "/")
            .replace("allow 192.168.210.51;", "allow 127.0.0.1;")
        )
        site = re.sub(
            r"proxy_pass http://[a-z]+:[0-9]+", f"proxy_pass http://127.0.0.1:{self.server.server_port}", site
        )
        (root / "proxy.conf").write_text(
            "daemon off; pid test.pid; error_log stderr; events {} http {\n"
            "access_log off; client_body_temp_path body; proxy_temp_path proxy; fastcgi_temp_path fastcgi; "
            "uwsgi_temp_path uwsgi; scgi_temp_path scgi;\n" + site + "}\n"
        )
        proc = subprocess.Popen(
            [os.getenv("NGINX_BIN", "nginx"), "-e", "stderr", "-p", str(root), "-c", str(root / "proxy.conf")]
        )
        self.addCleanup(proc.wait, 5)
        self.addCleanup(proc.terminate)
        for _ in range(100):
            if (root / "test.pid").exists() and proc.poll() is None:
                return
            time.sleep(0.03)
        self.fail("nginx did not start")

    def get(self, path, origin="127.0.0.1", authority=None):
        with socket.create_connection(("127.0.0.1", self.port), 5, source_address=(origin, 0)) as sock:
            with self.ctx.wrap_socket(sock, server_hostname=self.ip) as tls:
                request = (
                    f"GET {path} HTTP/1.1\r\nHost: {authority or self.host}\r\n"
                    "X-Forwarded-For: 127.0.0.1\r\nUpgrade: websocket\r\nConnection: close\r\n\r\n"
                )
                tls.sendall(request.encode())
                reply = http.client.HTTPResponse(tls)
                reply.begin()
                data = reply.read()
                return reply.status, json.loads(data) if reply.status == 200 else None

    def test_private_http_and_websocket_routing(self):
        for source, target in [
            ("/config.json", "/config.json"),
            ("/_accounts", "/"),
            ("/_accounts/test", "/test"),
            ("/_accounts/providers", "/providers"),
            ("/_transactor/room", "/room"),
            ("/_collaborator/docs", "/docs"),
        ]:
            status, seen = self.get(source)
            self.assertEqual(status, 200)
            self.assertEqual(seen[:4], [target, self.host, "https", "127.0.0.1"])
            if "room" in target or "docs" in target:
                self.assertEqual(seen[-1], "websocket")
        self.assertEqual(self.get("/config.json", origin="127.0.0.2")[0], 403)
        self.assertEqual(self.get("/config.json", authority="other.invalid")[0], 421)


if __name__ == "__main__":
    unittest.main()
