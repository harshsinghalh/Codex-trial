# SPDX-License-Identifier: EPL-2.0
"""Verify the private Compose runtime policy using local, synthetic process listings."""

import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import host


class Runtime(unittest.TestCase):
    def setUp(self):
        self.address = "192.168.240.17"
        self.model = {"name": "test", "services": {"nginx": {}, "db": {"healthcheck": {"test": ["CMD", "ok"]}}}}
        self.port = dict(URL=self.address, PublishedPort=8443, TargetPort=8443, Protocol="tcp")
        self.proxy = dict(Project="test", Service="nginx", State="running", Health="", Publishers=[self.port])
        self.db = dict(Project="test", Service="db", State="running", Health="healthy", Publishers=None)
        self.rows = [self.proxy, self.db]

    def check(self, *rows):
        host.check_services(self.model, rows, self.address)

    def test_array_and_stream(self):
        for raw in (json.dumps(self.rows), "\n".join(map(json.dumps, self.rows))):
            self.check(*host.service_rows(raw.encode()))
        for raw in ("", "null", "[]", "{}\nnull"):
            with self.assertRaises(ValueError):
                host.service_rows(raw)

    def test_internal_unpublished(self):
        self.check(self.proxy, self.db | {"Publishers": [dict(PublishedPort=0, URL="", TargetPort=5432)]})

    def test_services(self):
        for rows in ([self.proxy], [self.db], [*self.rows, self.db], [self.proxy, self.db | {"Service": "extra"}]):
            with self.assertRaises(ValueError):
                self.check(*rows)

    def test_health(self):
        for change in (dict(State="restarting"), dict(Project="other"), dict(Health=""),
                       dict(Health="starting"), dict(Health="unhealthy")):
            with self.assertRaises(ValueError):
                self.check(self.proxy, self.db | change)

    def test_port_scope(self):
        for change in (dict(URL="0.0.0.0"), dict(URL="::"), dict(Protocol="udp"),
                       dict(PublishedPort=443), dict(TargetPort=80)):
            with self.assertRaises(ValueError):
                self.check(self.proxy | {"Publishers": [self.port | change]}, self.db)

    def test_incomplete_or_extra_ports(self):
        with self.assertRaises(ValueError):
            self.check(self.proxy, self.db | {"Publishers": [self.port]})
        with self.assertRaises(ValueError):
            self.check(self.proxy | {"Publishers": []}, self.db)
        del self.db["Publishers"]
        with self.assertRaises(ValueError):
            self.check(*self.rows)

    def test_real_compose_config(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch) / "private"
            host.setup(root, self.address, "192.168.240.29")
            model = host.run(root, "config", "--format", "json", capture=True)
            config = json.loads(model)
            listing = [
                dict(Project=config["name"], Service=name, State="running",
                     Health="healthy" if service.get("healthcheck") else "",
                     Publishers=[self.port] if name == "nginx" else None)
                for name, service in config["services"].items()
            ]
            with patch.object(host, "run", side_effect=[model, json.dumps(listing).encode()]) as call:
                host.check_runtime(root, self.address)
            call.assert_called_with(root, "ps", "--all", "--format", "json", capture=True)


if __name__ == "__main__":
    unittest.main()
