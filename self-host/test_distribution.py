#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Validate real universal APKs against an isolated installation, including negative controls."""

import argparse
import base64
from pathlib import Path
import secrets
import shutil
import sys
import tempfile
import zipfile

import host

sys.path.insert(0, str(host.SOURCE.parent / "scripts"))
import universal  # noqa: E402


def verify(packages):
    with tempfile.TemporaryDirectory() as temporary:
        root = Path(temporary) / "local"
        network = f"10.{secrets.randbelow(254) + 1}.{secrets.randbelow(254) + 1}"
        host.setup(root, network + ".121", network + ".122")
        forbidden = universal.private_values(root)
        universal.source(forbidden)
        for package in packages:
            universal.apk(package, forbidden)
        _, address, pin, ca = (root / host.PAIR).read_text().splitlines()
        env = dict(row.split("=", 1) for row in (root / ".env").read_text().splitlines())
        controls = [
            address.encode("utf-16-le"),
            env["SECRET"].encode(),
            base64.b64decode(pin[7:], validate=True),
            base64.b64decode(ca, validate=True),
        ]
        # Load a separate copy for each control. Never write to the actual build or its signing input.
        target = root / "check.apk"
        for sample in controls:
            shutil.copyfile(packages[0], target)
            with zipfile.ZipFile(target, "a") as archive:
                archive.writestr("assets/check.bin", sample)
            try:
                universal.apk(target, forbidden)
            except ValueError as exc:
                if "Private deployment content detected" not in str(exc):
                    raise
            else:
                raise AssertionError("Deployment content was not rejected")
        print("Rejected all four modified APKs. Original release inputs untouched.")


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("packages", nargs="+", type=Path)
    verify(cli.parse_args().packages)
