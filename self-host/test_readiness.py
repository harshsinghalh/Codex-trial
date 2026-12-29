# SPDX-License-Identifier: EPL-2.0
"""Check post-deployment readiness on a local TLS origin without any live account."""

import http.server
import json
from pathlib import Path
import ssl
import tempfile
import threading
import unittest
from unittest.mock import patch

import host


class ReadinessHandler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.server.requests.append(
            (self.path, self.headers.get("Authorization"), self.headers.get("Cookie"))
        )
        code, body = self.server.responses.get(self.path, (404, None))
        raw = json.dumps(body).encode()
        self.send_response(code)
        if code == 302:
            self.send_header("Location", "/unexpected")
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def log_message(self, *args):
        pass


class Readiness(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        self.address = "127.0.0.1"
        host.tls(self.root, self.address)
        srv = http.server.ThreadingHTTPServer((self.address, 0), ReadinessHandler)
        self.addCleanup(srv.server_close)
        tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        tls.load_cert_chain(self.root / "server.crt", self.root / "server.key")
        srv.socket = tls.wrap_socket(srv.socket, server_side=True)
        base = f"{self.address}:{srv.server_port}"
        self.config = {
            "VERSION": "0.7.426",
            "ACCOUNTS_URL": f"https://{base}/_accounts",
            "COLLABORATOR_URL": f"wss://{base}/_collaborator",
        }
        srv.requests = []
        srv.responses = {"/config.json": (200, self.config), "/_accounts/providers": (200, [])}
        self.server = srv
        port = patch.object(host, "PORT", srv.server_port)
        port.start()
        self.addCleanup(port.stop)
        threading.Thread(target=srv.serve_forever, kwargs={"poll_interval": 0.02}, daemon=True).start()
        self.addCleanup(srv.shutdown)

    def test_rejects_stale_certificate_before_request(self):
        host.renew(self.root, self.address)
        with self.assertRaisesRegex(ValueError, "different certificate"):
            host.check_front(self.root, self.address)
        self.assertEqual(self.server.requests, [])

    def test_wrong_host_must_be_rejected(self):
        with self.assertRaisesRegex(ValueError, "foreign Host"):
            host.check_routing(self.root, self.address)
        self.server.responses["/config.json"] = (421, None)
        host.check_routing(self.root, self.address)
        self.assertEqual(self.server.requests, [("/config.json", None, None)] * 2)

    def test_no_credentials_or_external_requests(self):
        for providers in ([], [{"name": "example"}]):
            self.server.requests.clear()
            self.server.responses["/_accounts/providers"] = (200, providers)
            host.check_front(self.root, self.address)
            self.assertEqual(
                self.server.requests,
                [("/config.json", None, None), ("/_accounts/providers", None, None)],
            )

    def test_invalid_config_stops_before_account_request(self):
        for change in (
            {"VERSION": "0.6.0"},
            {"ACCOUNTS_URL": "https://other.invalid"},
            {"COLLABORATOR_URL": "ws://wrong.invalid"},
        ):
            self.server.requests.clear()
            self.server.responses["/config.json"] = (200, self.config | change)
            with self.assertRaises(ValueError):
                host.check_front(self.root, self.address)
            self.assertEqual(self.server.requests, [("/config.json", None, None)])

    def test_partial_start_and_redirects_fail_closed(self):
        for reply in ((503, []), (302, []), (200, {}), (200, [False]), (200, ["x" * 65536])):
            self.server.requests.clear()
            self.server.responses["/_accounts/providers"] = reply
            with self.assertRaises(ValueError):
                host.check_front(self.root, self.address)
            self.assertEqual(len(self.server.requests), 2)


if __name__ == "__main__":
    unittest.main()
