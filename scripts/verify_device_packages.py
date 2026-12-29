#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Verify the six debug packages without installing them or using a device."""
import os
from pathlib import Path
import re
import subprocess
import zipfile

from device_checks import APP, RUNNER, SUITES, UI, packages
from notification_payload import (
    ACCESSIBILITY_CLASSES, ACCESSIBILITY_PACKAGES, DEVICE_CLASSES,
    GATEWAY_PROBE, SCREENSHOT_TOOL, defined_classes,
)


def signer(report):
    certs = re.findall(r"^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-fA-F]{64})$", report, re.M)
    if len(certs) != 1:
        raise ValueError("expected a single verified debug signer")
    return certs[0].lower()


def target_manifest(manifest, package):
    nodes = re.split(r"^\s*E: instrumentation\b", manifest, flags=re.M)
    if len(nodes) != 2:
        raise ValueError("expected one instrumentation entry")
    entry = re.split(r"^\s*E: ", nodes[-1], maxsplit=1, flags=re.M)[0]
    for attr, expected in (("name", RUNNER), ("targetPackage", package)):
        values = re.findall(rf'^\s*A: android:{attr}(?:\(0x[0-9a-fA-F]+\))?="([^"]*)"', entry, re.M)
        if values != [expected]:
            raise ValueError(f"unexpected instrumentation {attr} {values}")


def check_classes(archive, cases, bridge, *, performance=False):
    required = {case.split("#", 1)[0].replace(".", "/").encode() for case in cases}
    if bridge:
        required.add(GATEWAY_PROBE)
    ui = bool(cases & UI)
    if ui:
        required.update(ACCESSIBILITY_CLASSES)
    found = set()
    for path in archive.namelist():
        if not re.fullmatch(r"classes[0-9]*\.dex", path):
            continue
        for name in defined_classes(archive.read(path)):
            if not performance and name.startswith((b"io/huly/android/performance/", b"androidx/benchmark/")):
                raise ValueError("benchmark code outside performance test APK")
            if name.startswith(SCREENSHOT_TOOL):
                raise ValueError("host screenshot library in device package")
            owner = name.split(b"$", 1)[0]
            if owner in DEVICE_CLASSES and owner not in required:
                raise ValueError(f"instrumentation class outside its suite {name!r}")
            if not ui and name.startswith(ACCESSIBILITY_PACKAGES):
                raise ValueError("accessibility test library outside UI instrumentation")
            if not bridge and owner == GATEWAY_PROBE:
                raise ValueError("gateway test probe outside bridge tests")
            if name in required:
                if name in found:
                    raise ValueError(f"duplicate test class {name!r}")
                found.add(name)
    if required != found:
        raise ValueError(f"missing test classes {sorted(required - found)}")


def verify():
    tools = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0"
    for name, (test_id, _, cases) in SUITES.items():
        certs = set()
        for identity, apk in packages(name):
            certs.add(signer(subprocess.check_output(
                [tools / "apksigner", "verify", "--print-certs", apk], text=True
            )))
            info = subprocess.check_output([tools / "aapt", "dump", "badging", apk], text=True)
            if not info.startswith(f"package: name='{identity}' "):
                raise ValueError(f"unexpected application ID for {apk.name}")
            test = identity == test_id
            if test:
                manifest = subprocess.check_output(
                    [tools / "aapt", "dump", "xmltree", apk, "AndroidManifest.xml"], text=True
                )
                target_manifest(manifest, APP if test_id == APP + ".test" else test_id)
            with zipfile.ZipFile(apk) as archive:
                if archive.testzip() is not None:
                    raise ValueError(f"damaged archive {apk.name}")
                check_classes(archive, cases if test else set(), name == "bridge")
            print(f"{apk.name} verified", flush=True)
        if len(certs) != 1:
            raise ValueError(f"{name} app and instrumentation APK signers differ")


if __name__ == "__main__":
    verify()
