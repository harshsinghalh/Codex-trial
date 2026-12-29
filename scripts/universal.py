#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Refuse private deployment material in a universal APK or the Git tree being shipped."""

import argparse
import base64
import os
from pathlib import Path, PurePosixPath
import re
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[1]
KEY = re.compile(rb"-----BEGIN (?:[A-Z0-9]+ )*PRIVATE KEY-----")
PROFILE = re.compile(rb"Huly-Android-1\r?\nhttps://[^\r\n]+\r?\nsha256/")
TEMPORARY = re.compile(
    rb"(?:https?|wss)://[^/\s]+\.(?:workers\.dev|trycloudflare\.com|pages\.dev)(?:[/:\s]|$)", re.I
)
URL = re.compile(rb"""(?:https?|wss)://(?:[^/\\\s"@]+@)?([a-zA-Z0-9][.\-a-zA-Z0-9]*)""")
SENSITIVE = {
    "huly-connect.txt",
    "certificate.sha256",
    "server.crt",
    "ca.crt",
    "credentials.json",
    "google-services.json",
    "local.properties",
    "source.bundle",
    "nginx.conf",
    "key.properties",
}
SUFFIX = (".key", ".jks", ".keystore", ".p12", ".pfx", ".csr", ".srl", ".mobileconfig", ".sqlite", ".db")
ALLOWED = {b"schemas.android.com", b"www.w3.org", b"localhost", b"127.0.0.1", b"www.apache.org"}


def check_path(name):
    path = PurePosixPath(name.lower())
    if (
        path.name in SENSITIVE
        or path.name.startswith(".env")
        or path.name.endswith(SUFFIX)
        or {"huly-android-private", "huly-android-keys"} & set(path.parts)
    ):
        raise ValueError("Private filename detected. Inspect the package locally.")


def check_bytes(data, forbidden, *, app_source=False):
    if KEY.search(data) or PROFILE.search(data) or any(value in data for value in forbidden):
        raise ValueError("Private deployment content detected. Values withheld.")
    if app_source and TEMPORARY.search(data):
        raise ValueError("A hosted route was found in app source.")
    if app_source:
        for name in URL.findall(data):
            if not (name.lower() in ALLOWED or name.lower().endswith((b".invalid", b".example", b".test"))):
                raise ValueError("Review a literal endpoint in app source.")


def app_code(name):
    suffix = PurePosixPath(name).suffix
    if name.startswith("core-rust/crates/") and "/src/" in name:
        return suffix == ".rs"
    return (
        name.startswith("android/")
        and any(s in name for s in ("/src/main/", "/src/play/", "/src/foss/"))
        and suffix in {".kt", ".java", ".xml"}
    )


def private_values(directory):
    if not directory:
        return []
    env = dict(row.split("=", 1) for row in (directory / ".env").read_text().splitlines())
    values = [
        env[k]
        for k in ("LAN_IP", "SECRET", "CR_USER_PASSWORD", "REDPANDA_ADMIN_PWD", "BLOB_KEY", "BLOB_USER")
    ]
    version, address, pin, ca = (directory / "Huly-Connect.txt").read_text().splitlines()
    if version != "Huly-Android-1" or not pin.startswith("sha256/") or not ca:
        raise ValueError("Incomplete private connection file.")
    values.extend([address, pin, pin[7:], ca])
    values.extend(re.findall(r"allow ([0-9.]+);", (directory / "nginx.conf").read_text()))
    binary = [base64.b64decode(s, validate=True) for s in (pin[7:], ca)]
    if len(binary[0]) != 32 or any(not value for value in values):
        raise ValueError("Incomplete private settings.")
    return binary + [s.encode(codec) for s in set(values) for codec in ("utf-8", "utf-16-le")]


def source(forbidden):
    def git(*args):
        return subprocess.check_output(["git", *args], cwd=ROOT)

    items = git("ls-files", "-z").split(b"\0")
    for item in filter(None, items):
        name = os.fsdecode(item)
        check_path(name)
        path = ROOT / name
        if path.is_symlink() or path.suffix in {".apk", ".aab"}:
            raise ValueError("Unexpected link or binary distribution in source.")
        check_bytes(path.read_bytes(), forbidden, app_source=app_code(name))
    # A push includes earlier commits. Inspect every reachable blob and commit, including deleted files.
    rows = git("rev-list", "--objects", "HEAD").splitlines()
    for row in rows:
        path = row.partition(b" ")[2]
        if path:
            check_path(os.fsdecode(path))
    with subprocess.Popen(
        ["git", "cat-file", "--batch"], cwd=ROOT, stdin=subprocess.PIPE, stdout=subprocess.PIPE
    ) as reader:
        for row in rows:
            reader.stdin.write(row.split(b" ", 1)[0] + b"\n")
            reader.stdin.flush()
            _, kind, size = reader.stdout.readline().split()
            data = reader.stdout.read(int(size))
            if reader.stdout.read(1) != b"\n":
                raise ValueError("Incomplete Git history scan.")
            if kind in {b"blob", b"commit"}:
                name = os.fsdecode(row.partition(b" ")[2])
                check_bytes(data, forbidden, app_source=kind == b"blob" and app_code(name))
        reader.stdin.close()
        if reader.wait() != 0:
            raise ValueError("Failed Git history check.")
    print(
        "Universal source check passed for",
        len(items) - 1,
        "tracked files and",
        len(rows),
        "reachable objects",
    )


def apk(path, forbidden):
    tool = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0/aapt"
    manifest = subprocess.check_output([tool, "dump", "xmltree", path, "AndroidManifest.xml"])
    if b"android:host(" in manifest or b"android:autoVerify(" in manifest:
        raise ValueError("This is a site-specific build. Do not publish it as universal.")
    with zipfile.ZipFile(path) as z:
        check_bytes(z.comment, forbidden)
        if len(z.namelist()) != len(set(z.namelist())):
            raise ValueError("Duplicate APK entries.")
        for entry in z.infolist():
            check_path(entry.filename)
            check_bytes(entry.filename.encode() + entry.comment + entry.extra, forbidden)
            check_bytes(z.read(entry), forbidden)
        print("No pinned manifest host or private material found across", len(z.namelist()), "APK entries")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--private-dir", type=Path, help="Optional local deployment directory for exact matching"
    )
    parser.add_argument("apks", nargs="+", type=Path)
    args = parser.parse_args()
    needles = private_values(args.private_dir)
    source(needles)
    for package in args.apks:
        apk(package, needles)
