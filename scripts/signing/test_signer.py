#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Run the interactive signer under an isolated home with a disposable identity."""
import argparse
from pathlib import Path
import hashlib
import os
import re
import secrets
import shutil
import subprocess
import tempfile
import zipfile

import pexpect


def check(condition, message):
    if not condition:
        raise ValueError(message)


def run(source, smoke_copy=None):
    tools = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0"
    with tempfile.TemporaryDirectory(prefix="Huly signing test ") as scratch:
        home = Path(scratch)
        kit = home / "release folder"
        prod = kit / "production"
        prod.mkdir(parents=True)
        for rel in ["Sign-Huly.jar", "production/Huly-Android-unsigned.apk", "production/apksig-8.11.1.jar"]:
            shutil.copyfile(source / rel, kit / rel)
        target = kit / "Huly-Android.apk"
        binary = prod / "Huly-Android-unsigned.apk"
        folder = home / "Huly-Android-Keys"
        key = folder / "Huly-release.p12"
        pin = folder / "certificate.sha256"
        password = secrets.token_urlsafe(26)

        def invoke(expected, *responses, contains):
            child = pexpect.spawn("java", ["-Duser.home=" + str(home), "-jar", str(kit / "Sign-Huly.jar")],
                                  cwd=str(home), timeout=120, encoding="utf-8", echo=False)
            try:
                for prompt, response in responses:
                    status = child.expect_exact([prompt, pexpect.EOF])
                    check(status == 0, f"Stopped before {prompt}. " + child.before.replace(password, "***"))
                    child.sendline(response)
                child.expect(pexpect.EOF)
                text = child.before
                child.close()
                check(child.exitstatus == expected and contains in text, "Unexpected result. " + text.replace(password, "***"))
                check(not list(kit.glob(".sign-*")), "Signing work files left behind")
                print("PASS", contains, flush=True)
            finally:
                if child.isalive():
                    child.close(force=True)

        create = ("Type CREATE to continue: ", "CREATE")
        first = ("printable ASCII characters): ", password)
        repeat = ("Repeat the new password: ", password)
        unlock = ("Release key password: ", password)
        invoke(2, (create[0], "CANCEL"), contains="Signing cancelled")
        invoke(1, create, (first[0], "short"), contains="Choose at least 12 characters")
        invoke(1, create, first, (repeat[0], "wrong"), contains="passwords differ")
        check(not folder.exists(), "Unexpected key output")
        library = prod / "apksig-8.11.1.jar"
        with library.open("ab") as data:
            data.write(b"corrupt")
        invoke(1, contains="Android signing library mismatch")
        check(not folder.exists(), "Changed signer dependency allowed key generation")
        shutil.copyfile(source / "production" / library.name, library)
        with binary.open("ab") as data:
            data.write(b"corrupt")
        invoke(1, contains="APK mismatch")
        check(not folder.exists(), "Damaged input prompted key generation")
        shutil.copyfile(source / "production" / binary.name, binary)
        invoke(0, create, first, repeat, contains="Signed APK verified")
        key_hash = hashlib.sha256(key.read_bytes()).digest()
        check(key.stat().st_mode & 0o077 == 0, "Unexpected keystore permissions")
        check(folder.stat().st_mode & 0o077 == 0, "Unexpected directory permissions")
        cert = pin.read_text().strip()
        check(bool(re.fullmatch("[a-f0-9]{64}", cert)), "Missing certificate fingerprint")

        def verify():
            result = subprocess.check_output([tools / "apksigner", "verify", "--verbose", "--print-certs", target], text=True)
            check(result.count("certificate SHA-256 digest:") == 1 and f"certificate SHA-256 digest: {cert}" in result,
                  "Independent signer digest differs")
            for scheme in (2, 3):
                check(f"Verified using v{scheme} scheme (APK Signature Scheme v{scheme}): true" in result,
                      "Missing required APK signature")
            subprocess.run([tools / "zipalign", "-c", "-P", "16", "4", target], check=True)
            with zipfile.ZipFile(binary) as plain, zipfile.ZipFile(target) as signed:
                check(sorted(plain.namelist()) == sorted(signed.namelist()), "ZIP entry set changed")
                for name in plain.namelist():
                    check(plain.read(name) == signed.read(name), f"Content changed at {name}")
            print("PASS external v2/v3 identity, alignment and all signed payload bytes", flush=True)

        verify()
        if smoke_copy:
            with target.open("rb") as reader, smoke_copy.open("xb") as writer:
                shutil.copyfileobj(reader, writer)
        signed_hash = hashlib.sha256(target.read_bytes()).digest()
        invoke(1, contains="already exists")
        check(hashlib.sha256(target.read_bytes()).digest() == signed_hash, "Existing signed output changed")
        target.unlink()
        invoke(1, (unlock[0], "incorrect"), contains="Signing stopped")
        pin.write_text("0" * 64)
        invoke(1, unlock, contains="fingerprint mismatch")
        pin.unlink()
        invoke(1, contains="Incomplete key folder")
        check(not target.exists(), "An invalid attempt produced output")
        pin.write_text(cert + "\n")
        invoke(0, unlock, contains="Signed APK verified")
        verify()
        check(hashlib.sha256(key.read_bytes()).digest() == key_hash, "Identity replaced during reuse")
    print("PASS key reuse and disposable home cleanup", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("kit", type=Path)
    parser.add_argument("--smoke-copy", type=Path, help="retain one test-only APK for an isolated emulator")
    args = parser.parse_args()
    run(args.kit.resolve(), args.smoke_copy)
