#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Train both distributions and enforce cold TTID on a dedicated physical device."""
import argparse
import json
import math
import os
from pathlib import Path
import re
import statistics
import subprocess
import xml.etree.ElementTree as ET
import zipfile

from verify_device_packages import check_classes, signer, target_manifest

ANDROID = Path(__file__).resolve().parents[1] / "android"
OUTPUT = ANDROID / "baselineprofile/build/outputs"
TARGET = "io.huly.android.benchmark"
RUNNER = "io.huly.android.performance"
TEST = RUNNER + ".LaunchTest"
LIMIT_MS = 450
ITERATIONS = 10


def measure(data, fingerprint, sdk):
    build = data["context"]["build"]
    if build["fingerprint"] != fingerprint or build["version"]["sdk"] != sdk:
        raise ValueError("benchmark report belongs to a different device or OS")
    matches = [r for r in data["benchmarks"]
               if r["className"] == TEST and r["name"] == "coldServerEntry"]
    if len(matches) != 1:
        raise ValueError("expected one cold startup result")
    samples = matches[0]["metrics"]["timeToInitialDisplayMs"]["runs"]
    if not isinstance(samples, list) or len(samples) != ITERATIONS:
        raise ValueError(f"expected {ITERATIONS} individual TTID samples")
    if any(type(v) not in (float, int) or not math.isfinite(v) or v <= 0 for v in samples):
        raise ValueError("invalid TTID value")
    if max(samples) >= LIMIT_MS:
        raise ValueError(f"cold TTID reached {max(samples)} ms, limit is strictly below {LIMIT_MS} ms")
    return samples


def snapshot(directory, pattern):
    return {p: p.stat().st_mtime_ns for p in directory.rglob(pattern) if p.is_file()}


def changed(before, after):
    return [p for p, timestamp in after.items() if before.get(p) != timestamp]


def verify_rules(folder, before):
    for name in ("startup-prof.txt", "baseline-prof.txt"):
        path = folder / name
        if not path.is_file() or path.stat().st_mtime_ns == before.get(path):
            raise ValueError(f"missing or stale profile {path}")
        rules = path.read_text(encoding="utf-8").splitlines()
        if not any(re.match(r"^[HSP]*Lio/huly/android/MainActivity;(?:$|->)", r) for r in rules):
            raise ValueError(f"missing application entry point in {path}")
        if any("Lio/huly/android/performance/" in r for r in rules):
            raise ValueError(f"benchmark runner in production rules {path}")


def dedicated_device(serial):
    if not re.fullmatch(r"[a-zA-Z0-9_.:-]+", serial) or serial.startswith(("-", "emulator-")):
        raise ValueError("specify a physical Android serial")
    # Gradle's connected task can address every device. Reject an ambiguous transport.
    rows = subprocess.check_output(["adb", "devices"], text=True).splitlines()
    if [line.split() for line in rows[1:] if line.strip()] != [[serial, "device"]]:
        raise RuntimeError("connect only the dedicated benchmark device")

    def shell(*args):
        return subprocess.check_output(["adb", "-s", serial, "shell", *args], text=True).strip()

    if any(shell("getprop", prop) == "1" for prop in ("ro.kernel.qemu", "ro.boot.qemu")):
        raise ValueError("emulators cannot certify startup")
    sdk = int(shell("getprop", "ro.build.version.sdk"))
    fingerprint = shell("getprop", "ro.build.fingerprint")
    if sdk < 34 or not fingerprint:
        raise ValueError("requires a physical Android 14+ device with a readable build fingerprint")
    packages = set(shell("pm", "list", "packages").splitlines())
    reserved = {f"package:{p}" for p in (TARGET, RUNNER, RUNNER + ".test")}
    if "package:android" not in packages or reserved.intersection(packages):
        raise RuntimeError("cannot establish a clean benchmark device, refusing to replace packages")
    return fingerprint, sdk


def verify_target(root):
    attr = "{http://schemas.android.com/apk/res/android}"
    app = root.find("application")
    if root.get("package") != TARGET or app is None:
        raise ValueError("training must be isolated from installed release and debug apps")
    if app.get(attr + "debuggable", "false") != "false":
        raise ValueError("debuggable benchmark target")
    profileable = app.find("profileable")
    if profileable is None or profileable.get(attr + "shell") != "true":
        raise ValueError("benchmark target is not profileable")
    schemes = {tag.get(attr + "scheme") for tag in app.iter("data")}
    if TARGET not in schemes or "io.huly.android" in schemes:
        raise ValueError("training app must own an isolated sign-in redirect")


def build_runners():
    variants = [(f, t) for f in ("foss", "play") for t in ("nonMinifiedRelease", "benchmarkRelease")]
    tasks = []
    for flavor, kind in variants:
        variant = flavor.title() + kind[0].upper() + kind[1:]
        tasks.extend([f":baselineprofile:assemble{variant}", f":app:process{variant}MainManifest"])
    subprocess.run(["./gradlew", "--console=plain", *tasks], cwd=ANDROID, check=True)
    tools = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0"
    for flavor, kind in variants:
        variant = flavor + kind[0].upper() + kind[1:]
        folder = ANDROID / "app/build/intermediates/merged_manifest" / variant
        manifest, = folder.glob("*/AndroidManifest.xml")
        verify_target(ET.parse(manifest).getroot())
        apk = (ANDROID / "baselineprofile/build/outputs/apk" / flavor / kind /
               f"baselineprofile-{flavor}-{kind}.apk")
        signer(subprocess.check_output([tools / "apksigner", "verify", "--print-certs", apk], text=True))
        tree = subprocess.check_output(
            [tools / "aapt", "dump", "xmltree", apk, "AndroidManifest.xml"], text=True
        )
        target_manifest(tree, RUNNER)
        if f'A: package="{RUNNER}"' not in tree:
            raise ValueError(f"wrong runner identity in {apk.name}")
        with zipfile.ZipFile(apk) as archive:
            if archive.testzip() is not None or len(set(archive.namelist())) != len(archive.namelist()):
                raise ValueError(f"invalid benchmark archive {apk.name}")
            check_classes(archive, {TEST, RUNNER + ".LaunchProfiles"}, False, performance=True)
        print(apk.name, "runner and isolated profileable target verified")


def run(serial):
    fingerprint, sdk = dedicated_device(serial)
    build_runners()

    def gradle(task):
        if dedicated_device(serial) != (fingerprint, sdk):
            raise RuntimeError("test device changed during run")
        subprocess.run(["./gradlew", "--console=plain", "--rerun-tasks", task], cwd=ANDROID, check=True)

    for flavor in ("foss", "play"):
        folder = ANDROID / f"app/src/{flavor}Release/generated/baselineProfiles"
        before = snapshot(folder, "*-prof.txt")
        gradle(f":app:generate{flavor.title()}ReleaseBaselineProfile")
        verify_rules(folder, before)
        reports = snapshot(OUTPUT, "*benchmarkData.json")
        gradle(f":baselineprofile:connected{flavor.title()}BenchmarkReleaseAndroidTest")
        files = changed(reports, snapshot(OUTPUT, "*benchmarkData.json"))
        if len(files) != 1:
            raise RuntimeError(f"expected one new {flavor} benchmark report, found {files}")
        samples = measure(json.loads(files[0].read_text()), fingerprint, sdk)
        print(f"{flavor} cold TTID in ms, median {statistics.median(samples):.3f}, "
              f"maximum {max(samples):.3f}, report {files[0]}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--build-only", action="store_true")
    mode.add_argument("--serial")
    args = parser.parse_args()
    if args.build_only:
        build_runners()
    else:
        run(args.serial)
