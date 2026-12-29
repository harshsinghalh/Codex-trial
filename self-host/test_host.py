# SPDX-License-Identifier: EPL-2.0
"""Docker Compose model, TLS, and isolation tests. Never runs a deployment."""

import base64
import hashlib
import json
import os
from pathlib import Path
import ssl
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import host


class PrivateHost(unittest.TestCase):
    def setUp(self):
        self.scratch = tempfile.TemporaryDirectory()
        self.addCleanup(self.scratch.cleanup)
        self.root = Path(self.scratch.name) / "isolated"
        self.address = "192.168.240.17"
        self.phone = "192.168.240.29"

    def create(self):
        host.setup(self.root, self.address, self.phone)

    def test_bad_addresses(self):
        for bad in [
            "0.0.0.0",
            "8.8.8.8",
            "169.254.1.1",
            "127.0.0.1",
            "172.32.0.1",
            "::1",
            "10.0.0.1:8080",
            "10.0.0.1; allow all",
            "10.0.0.1\n",
        ]:
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                host.lan(bad)
        with self.assertRaises(ValueError):
            host.setup(self.root, self.address, self.address)
        self.assertFalse(self.root.exists())

    def test_no_mounting_or_overwriting_checkout(self):
        (self.root.parent / ".git").mkdir()
        with self.assertRaises(ValueError):
            self.create()
        (self.root.parent / ".git").rmdir()
        self.root.symlink_to(self.root.parent)
        with self.assertRaises(ValueError):
            self.create()
        self.root.unlink()
        self.create()
        before = (self.root / ".env").read_bytes()
        with self.assertRaises(ValueError):
            self.create()
        self.assertEqual(before, (self.root / ".env").read_bytes())

    def test_connection_file_and_identity(self):
        self.create()
        text = (self.root / host.PAIR).read_text()
        prefix, url, pin, root = text.splitlines()
        self.assertEqual(prefix, "Huly-Android-1")
        self.assertEqual(url, f"https://{self.address}:8443/")
        self.assertEqual(
            base64.b64decode(root, validate=True),
            ssl.PEM_cert_to_DER_cert((self.root / "ca.crt").read_text()),
        )
        public = host.shell(["openssl", "pkey", "-in", "server.key", "-pubout", "-outform", "DER"], self.root)
        self.assertEqual(pin, "sha256/" + base64.b64encode(hashlib.sha256(public).digest()).decode())
        with self.assertRaises(subprocess.CalledProcessError):
            host.shell(
                ["openssl", "verify", "-CAfile", "ca.crt", "-verify_ip", self.phone, "server.crt"], self.root
            )
        other = self.root.parent / "other"
        host.setup(other, self.address, self.phone)
        self.assertNotEqual(text, (other / host.PAIR).read_text())
        for row in (self.root / ".env").read_text().splitlines():
            name, value = row.split("=", 1)
            if name in {"SECRET", "CR_USER_PASSWORD", "REDPANDA_ADMIN_PWD", "BLOB_KEY"}:
                self.assertNotIn(value, text)
                self.assertNotIn(value, (other / ".env").read_text())

    def test_model(self):
        self.create()
        with patch.dict(
            os.environ,
            LAN_IP="0.0.0.0",
            COMPOSE_FILE="bad",
            HOST_ADDRESS="other.invalid",
            VOLUME_FILES_PATH="/unexpected",
            SECRET="override",
        ):
            self.assertEqual(host.validate(self.root), self.address)
            model = json.loads(host.run(self.root, "config", "--format", "json", capture=True))
        services = model["services"]
        self.assertEqual(len(services), 14)
        self.assertNotEqual(services["front"]["environment"]["SERVER_SECRET"], "override")
        self.assertEqual(services["minio"]["volumes"][0]["type"], "volume")
        for name, service in services.items():
            self.assertEqual(service["restart"], "unless-stopped")
            self.assertRegex(service["image"], r"@sha256:[0-9a-f]{64}$")
            if name != "nginx":
                self.assertFalse(service.get("ports"))
        config = (self.root / "nginx.conf").read_text()
        self.assertIn(f"allow {self.phone};", config)
        self.assertIn("deny all;", config)
        self.assertNotIn("allow all;", config)
        self.assertIn("access_log off;", config)
        self.assertNotIn("ca.key", json.dumps(model))

    def test_renew_and_replace_device(self):
        self.create()
        old = (self.root / "server.crt").read_bytes()
        profile = (self.root / host.PAIR).read_bytes()
        host.renew(self.root, self.address)
        self.assertNotEqual(old, (self.root / "server.crt").read_bytes())
        self.assertEqual(profile, (self.root / host.PAIR).read_bytes())
        with self.assertRaises(ValueError):
            host.replace_phone(self.root, self.address, "0.0.0.0")
        host.replace_phone(self.root, self.address, "10.9.8.7")
        self.assertNotIn(self.phone, (self.root / "nginx.conf").read_text())
        self.assertEqual(host.validate(self.root), self.address)

    def test_reject_altered_identity_and_open_proxy(self):
        self.create()
        profile = self.root / host.PAIR
        previous = profile.read_bytes()
        profile.write_text(profile.read_text().replace("sha256/", "sha256/AA"))
        with self.assertRaises(ValueError):
            host.validate(self.root)
        profile.write_bytes(previous)
        conf = self.root / "nginx.conf"
        conf.write_text(conf.read_text().replace("deny all;", "allow all;"))
        with self.assertRaises(ValueError):
            host.validate(self.root)

    def test_reject_world_readable_deployment(self):
        self.create()
        (self.root / "server.key").chmod(0o644)
        with self.assertRaises(ValueError):
            host.validate(self.root)


if __name__ == "__main__":
    unittest.main()
