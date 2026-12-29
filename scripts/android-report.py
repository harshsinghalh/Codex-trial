#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Check complete test results, compiler output, APK signatures, alignment and payloads."""
from pathlib import Path
import csv
import hashlib
import json
import os
import re
import subprocess
import xml.etree.ElementTree as xml
import zipfile

from notification_payload import check_providers

root = Path(__file__).resolve().parents[1]
android = root / "android"
native = root / "target/android"
tools = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0"
modules = [p.parent for group in ("core", "feature") for p in (android / group).glob("*/build.gradle")]
classes = functions = tests = restartable = 0
for module in modules:
    if (module / "src/test").is_dir():
        suites = list((module / "build/test-results/testDebugUnitTest").glob("TEST-*.xml"))
        assert suites, f"Missing tests in {module}"
        for path in suites:
            suite = xml.parse(path).getroot()
            assert all(int(suite.get(key)) == 0 for key in ("skipped", "errors", "failures")), path
            tests += int(suite.get("tests"))
    if module.name in {"work", "security", "engine-bridge"}:
        continue
    for kind in ("classes", "composables"):
        report = module / f"build/compose/reports/{module.name}_debug-{kind}.txt"
        lines = report.read_text().splitlines()
        failures = [line for line in lines if re.search(r"\bunstable\b", line)]
        assert not failures, (module, failures)
        if kind == "classes":
            classes += sum("stable class " in line for line in lines)
        else:
            count = sum("fun " in line for line in lines)
            with report.with_suffix(".csv").open(encoding="utf-8", newline="") as source:
                metrics = csv.DictReader(source)
                assert {"package", "restartable", "skippable"} <= set(metrics.fieldnames or []), report
                rows = list(metrics)
            assert len(rows) == count, (report, len(rows), count)
            # Value-returning helpers have no restart group. Check every restartable UI function.
            for row in rows:
                assert row["restartable"] in ("0", "1") and row["skippable"] in ("0", "1"), row
                if row["restartable"] == "1":
                    assert row["skippable"] == "1", (report, row["package"])
                    restartable += 1
            functions += count
assert classes and functions and restartable and tests >= 20
print(f"All {restartable} restartable functions skippable, {functions - restartable} non-restartable helpers")
print(f"Unit tests {tests}, stable classes {classes}, composables {functions}, unstable entries 0")
contracts = json.loads((root / "protocol-fixtures/golden/contracts.json").read_text())
known = {kind for domain in contracts["model"] for kind in domain["ids"]}
kinds = re.findall(r'"(\w+:(?:class|mixin):\w+)"', (android / "app/src/main/kotlin/io/huly/android/Domain.kt").read_text())
assert len(kinds) >= 17 and not set(kinds) - known
print("All", len(kinds), "browser destinations use indexed types")
for flavor in ("foss", "play"):
    reports = android / "app/build/compose/reports"
    for kind in ("classes", "composables"):
        text = (reports / f"app_{flavor}Debug-{kind}.txt").read_text()
        assert "unstable class " not in text and (kind == "classes" or "unstable " not in text), text[:500]
    apk = android / f"app/build/outputs/apk/{flavor}/debug/app-{flavor}-debug.apk"
    subprocess.run([tools / "apksigner", "verify", apk], check=True)
    subprocess.run([tools / "zipalign", "-c", "-P", "16", "4", apk], check=True)
    info = subprocess.check_output([tools / "aapt", "dump", "badging", apk], text=True)
    assert "launchable-activity: name='io.huly.android.MainActivity'" in info, info[:500]
    assert "targetSdkVersion:'36'" in info
    with zipfile.ZipFile(apk) as archive:
        assert archive.testzip() is None
        check_providers(flavor, archive)
        for arch in ("arm64-v8a", "armeabi-v7a", "x86_64"):
            name = f"lib/{arch}/libhuly_uniffi.so"
            assert archive.read(name) == (native / "jniLibs" / arch / "libhuly_uniffi.so").read_bytes()
            for library in ("libjnidispatch.so", "liblivekit_ffi.so", "liblkjingle_peerconnection_so.so"):
                assert archive.getinfo(f"lib/{arch}/{library}").file_size > 0
        assert all(f"res/font/{font}.ttf" in archive.namelist() for font in ("inter", "jetbrains_mono"))
    print(apk.name, apk.stat().st_size, hashlib.sha256(apk.read_bytes()).hexdigest())
