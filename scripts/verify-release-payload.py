#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Audit the R8 mapping, ABI coverage, native ELF segments and packaged ART profiles."""

import argparse
import hashlib
from pathlib import Path
import os
import shutil
import subprocess
import tempfile
import zipfile

from notification_payload import check_providers, test_only
from native_provenance import verify_native_inputs

OUTPUT = Path(__file__).resolve().parents[1] / "android/app/build/outputs"
ABI = {"arm64-v8a", "armeabi-v7a", "x86_64"}
KEEP = {
    "com.sun.jna.Native",
    "io.huly.android.core.enginebridge.AndroidTrust",
    "io.huly.android.nativebridge.Engine",
    "io.huly.android.nativebridge.OfficeCall",
    "io.huly.android.nativebridge.OfficeAdmission",
    "io.huly.android.nativebridge.OfficeLobby",
    "livekit.org.webrtc.PeerConnectionFactory",
    "io.livekit.ffi.UniffiRustCallStatus",
}


def readelf():
    for name in ("llvm-readelf", "readelf"):
        if tool := shutil.which(name):
            return tool
    ndk = os.environ.get("ANDROID_NDK_HOME")
    if ndk:
        for binary in Path(ndk).glob("toolchains/llvm/prebuilt/*/bin/llvm-readelf"):
            if binary.is_file():
                return str(binary)
    raise RuntimeError("Install readelf or provide ANDROID_NDK_HOME")


def mapping(flavor):
    directory = OUTPUT / "mapping" / (flavor + "Release")
    missing = set(KEEP)
    with (directory / "mapping.txt").open(encoding="utf-8") as report:
        for line in report:
            if not line.startswith((" ", "#")):
                original, _, runtime = line.strip().partition(" -> ")
                if test_only(original.replace(".", "/").encode()):
                    raise ValueError(f"{flavor} R8 retained test-only code {original}")
                if runtime == original + ":":
                    missing.discard(original)
    if missing:
        raise ValueError(f"{flavor} missing required runtime names {sorted(missing)}")
    with (directory / "usage.txt").open(encoding="utf-8") as report:
        if not any(line.strip() == "com.sun.jna.Native$AWT" for line in report):
            raise ValueError(f"{flavor} retained the desktop-only adapter")


def native(binary, name, inspector):
    output = subprocess.check_output([inspector, "-lW", binary], text=True)
    loads = [int(line.split()[-1], 0) for line in output.splitlines() if line.strip().startswith("LOAD")]
    minimum = 4096 if name.split("/")[1] == "armeabi-v7a" else 16384
    if not loads or min(loads) < minimum:
        raise ValueError(f"{name} invalid ELF LOAD alignment {loads}")
    print(name, min(loads))


def compare_bundle(flavor, apk, bundle):
    profiles = "BUNDLE-METADATA/com.android.tools.build.profiles/"
    if apk.testzip() is not None or len(set(apk.namelist())) != len(apk.namelist()):
        raise ValueError(f"{flavor} corrupt APK or duplicate paths")
    names = {}
    for name in apk.namelist():
        if name.startswith("lib/") and name.endswith(".so"):
            names["base/" + name] = name
        if "/" not in name and name.endswith(".dex"):
            names["base/dex/" + name] = name
        if name.startswith("assets/dexopt/baseline."):
            names[profiles + name.split("/")[-1]] = name
    if "base/dex/classes.dex" not in names:
        raise ValueError(f"{flavor} missing main DEX")
    with zipfile.ZipFile(bundle) as aab:
        if aab.testzip() is not None or len(set(aab.namelist())) != len(aab.namelist()):
            raise ValueError(f"{flavor} corrupt bundle or duplicate paths")
        actual = {name for name in aab.namelist() if name.startswith(profiles + "baseline.")
                  or name.endswith(".so") or name.endswith(".dex")}
        if actual != names.keys():
            raise ValueError(f"{flavor} APK/AAB payload mismatch {sorted(actual ^ names.keys())}")
        for target, source in names.items():
            if aab.read(target) != apk.read(source):
                raise ValueError(f"{flavor} APK/AAB payload differs at {source}")
    print(bundle.name, bundle.stat().st_size, hashlib.sha256(bundle.read_bytes()).hexdigest(),
          len(names), "matching payloads")


def audit(flavor, inspector, bundles):
    mapping(flavor)
    path = OUTPUT / "apk" / flavor / "release" / f"app-{flavor}-release-unsigned.apk"
    with zipfile.ZipFile(path) as apk, tempfile.TemporaryDirectory() as tmp:
        check_providers(flavor, apk)
        verify_native_inputs(flavor, apk, ABI)
        sizes = [apk.getinfo("assets/dexopt/baseline." + ext).file_size for ext in ("prof", "profm")]
        if min(sizes) == 0:
            raise ValueError(f"{flavor} empty ART profile")
        print(flavor, path.stat().st_size, "bytes, ART profile and metadata", *sizes)
        libs = {name for name in apk.namelist() if name.startswith("lib/") and name.endswith(".so")}
        if {name.split("/")[1] for name in libs} != ABI:
            raise ValueError(f"{flavor} unexpected packaged architectures")
        for abi in ABI:
            for lib in ("libhuly_uniffi.so", "libjnidispatch.so", "liblivekit_ffi.so", "liblkjingle_peerconnection_so.so"):
                if f"lib/{abi}/{lib}" not in libs:
                    raise ValueError(f"{flavor} missing {abi}/{lib}")
        binary = Path(tmp) / "payload.so"
        for name in sorted(libs):
            with apk.open(name) as source, binary.open("wb") as target:
                shutil.copyfileobj(source, target)
            native(binary, name, inspector)
        if bundles:
            bundle = OUTPUT / "bundle" / (flavor + "Release") / f"app-{flavor}-release.aab"
            compare_bundle(flavor, apk, bundle)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--bundles", action="store_true", help="Compare the APK and AAB payloads for both variants")
    args = parser.parse_args()
    for variant in ("foss", "play"):
        audit(variant, readelf(), args.bundles)
