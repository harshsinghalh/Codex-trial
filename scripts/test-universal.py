# SPDX-License-Identifier: EPL-2.0
import unittest

from universal import check_path, check_bytes


class Universal(unittest.TestCase):
    def test_names(self):
        for name in [
            "data/Huly-Connect.txt",
            "keys/Huly-release.p12",
            "a/.env.dev",
            "a/server.key",
            "local/ca.crt",
            "data/Huly-Android-Keys/readme",
            "base/credentials.json",
        ]:
            with self.subTest(name=name), self.assertRaises(ValueError):
                check_path(name)
        check_path("self-host/nginx.conf.in")

    def test_private_data(self):
        private = b"private-" + b"fixture"
        for data in [
            b"-----BEGIN " + b"PRIVATE KEY-----",
            b"Huly-Android-1\nhttps://local.invalid/\nsha256/abc",
            b"prefix" + private + b"suffix",
        ]:
            with self.assertRaises(ValueError):
                check_bytes(data, [private])

    def test_no_built_in_origin(self):
        for value in [
            b"https://owner.workers.dev",
            b"wss://owner.example.org",
            b"https://10.9.0.1/config.json",
            b"https://owner.trycloudflare.com/",
        ]:
            with self.assertRaises(ValueError):
                check_bytes(value, [], app_source=True)
        check_bytes(b"https://service.invalid", [], app_source=True)


if __name__ == "__main__":
    unittest.main()
