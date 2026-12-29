#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Package the locally checked FOSS release and an offline first-release signing tool."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import zipfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
OUT = ROOT / "android/app/build/outputs"
LIB = "apksig-8.11.1.jar"
LIB_SHA = "c070ed1394629d74641aa0906f60b2ffa1ee77e6366a1f93437f59717b1aeb89"


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def build(destination):
    tools = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0"
    cache = Path(os.getenv("GRADLE_USER_HOME", Path.home() / ".gradle"))
    jar, = (cache / "caches/modules-2/files-2.1/com.android.tools.build/apksig/8.11.1").glob("*/" + LIB)
    if sha256(jar) != LIB_SHA:
        raise ValueError("Android apksig artifact changed. Review the dependency first.")
    apk = OUT / "apk/foss/release/app-foss-release-unsigned.apk"
    metadata = json.loads((apk.parent / "output-metadata.json").read_text())
    item, = metadata["elements"]
    if (metadata["applicationId"] != "io.huly.android" or metadata["variantName"] != "fossRelease"
            or item["outputFile"] != apk.name or item["filters"] or item["type"] != "SINGLE"):
        raise ValueError("Expected the single universal production FOSS APK")
    subprocess.run([tools / "zipalign", "-c", "-P", "16", "4", apk], check=True)
    manifest = subprocess.check_output([tools / "aapt", "dump", "xmltree", apk, "AndroidManifest.xml"], text=True)
    if "android:host(" in manifest or "android:autoVerify(" in manifest:
        raise ValueError("The universal kit cannot contain operator-specific app links")
    for prop in ("debuggable", "testOnly", "allowBackup", "usesCleartextTraffic"):
        if re.search(rf"A: android:{prop}\(.*?\)=.*?0xffffffff", manifest):
            raise ValueError(f"Unexpected {prop} in release manifest")
    badging = subprocess.check_output([tools / "aapt", "dump", "badging", apk], text=True)
    if not badging.startswith("package: name='io.huly.android' ") or "sdkVersion:'26'" not in badging:
        raise ValueError("Unexpected app or minimum SDK")
    if "targetSdkVersion:'36'" not in badging or "launchable-activity: name='io.huly.android.MainActivity'" not in badging:
        raise ValueError("Unexpected target SDK or entry point")
    with zipfile.ZipFile(apk) as archive:
        if archive.testzip() or len(set(archive.namelist())) != len(archive.namelist()):
            raise ValueError("APK failed archive validation")
        for abi in ["arm64-v8a", "armeabi-v7a", "x86_64"]:
            name = abi + "/libhuly_uniffi.so"
            if archive.read("lib/" + name) != (ROOT / "target/android/jniLibs" / name).read_bytes():
                raise ValueError(f"Native payload mismatch for {abi}")
    if destination.exists():
        raise FileExistsError("Use a new destination to avoid replacing a build")
    with tempfile.TemporaryDirectory(dir=destination.parent) as temp:
        stage = Path(temp)
        kit = stage / "kit"
        prod = kit / "production"
        prod.mkdir(parents=True)
        binary = prod / "Huly-Android-unsigned.apk"
        shutil.copyfile(apk, binary)
        digest = sha256(binary)
        shutil.copyfile(jar, prod / LIB)
        with zipfile.ZipFile(jar) as library:
            (prod / "apksig-LICENSE.txt").write_bytes(library.read("LICENSE"))
        pins = stage / "BuildPins.java"
        pins.write_text('final class BuildPins {\n'
                        f'    static final String APK = "{digest}";\n'
                        f'    static final String APKSIG = "{LIB_SHA}";\n'
                        '}\n', encoding="ascii")
        classes = stage / "classes"
        classes.mkdir()
        subprocess.run(["javac", "--release", "17", "-Xlint:all", "-Werror", "-encoding", "UTF-8",
                        "-cp", jar, "-d", classes, HERE / "SignHuly.java", pins], check=True)
        manifest = ("Manifest-Version: 1.0\r\nMain-Class: SignHuly\r\n"
                    f"Class-Path: production/{LIB}\r\n\r\n")
        with zipfile.ZipFile(kit / "Sign-Huly.jar", "x") as target:
            target.writestr(zipfile.ZipInfo("META-INF/MANIFEST.MF"), manifest)
            for entry in sorted(classes.glob("*.class")):
                target.writestr(zipfile.ZipInfo(entry.name), entry.read_bytes())
        for path in (ROOT / "verification/components/huly-foss.cdx.json",
                     ROOT / "verification/native/foss.json",
                     OUT / "native-debug-symbols/fossRelease/native-debug-symbols.zip",
                     OUT / "mapping/fossRelease/mapping.txt"):
            shutil.copyfile(path, prod / path.name)
        files = sorted(p for p in kit.rglob("*") if p.is_file())
        (prod / "SHA256SUMS.txt").write_text("".join(
            f"{sha256(file)}  {file.relative_to(kit).as_posix()}\n" for file in files), encoding="ascii")
        print(f"Huly FOSS {item['versionName']} ({item['versionCode']}) APK {digest}")
        kit.rename(destination)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    build(parser.parse_args().output.resolve())
