# SPDX-License-Identifier: EPL-2.0
"""Relate native APK payloads to local build output and the reviewed CycloneDX inputs."""

import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
NATIVE = ROOT / "target/android"


def sha(data):
    return hashlib.sha256(data).hexdigest()


def artifact(component, filename):
    group, name, version = (component[key] for key in ("group", "name", "version"))
    home = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle"))
    if (group, name) == ("rustls", "rustls-platform-verifier"):
        candidates = [NATIVE / "maven" / group / name / version / filename]
    else:
        folder = home / "caches/modules-2/files-2.1" / group / name / version
        candidates = folder.glob("*/" + filename)
    digest, = (entry["content"] for entry in component["hashes"] if entry["alg"] == "SHA-256")
    for path in candidates:
        with path.open("rb") as stream:
            if hashlib.file_digest(stream, "sha256").hexdigest() == digest:
                return path
    raise ValueError(f"no matching Gradle artifact for {component['bom-ref']} ({filename})")


def add(sources, path, origin, payload):
    if path in sources:
        raise ValueError(f"ambiguous native input for {path}")
    sources[path] = origin, payload


def inputs(flavor, abis):
    inventory = ROOT / "verification/components" / f"huly-{flavor}.cdx.json"
    sources = {}
    for component in json.loads(inventory.read_text())["components"]:
        ref = component["bom-ref"]
        if not ref.startswith("pkg:maven/"):
            continue
        filename, = (p["value"] for p in component["properties"] if p["name"] == "huly:artifact")
        if not filename.endswith(".aar"):
            continue
        with zipfile.ZipFile(artifact(component, filename)) as archive:
            for member in archive.infolist():
                path = member.filename
                if path.startswith("jni/") and path.endswith(".so") and path.split("/")[1] in abis:
                    add(sources, "lib/" + path[4:], ref, archive.read(member))
    for abi in abis:
        path = f"{abi}/libhuly_uniffi.so"
        add(sources, "lib/" + path, "local:huly-uniffi", (NATIVE / "jniLibs" / path).read_bytes())
    return sources


def stripped(data):
    tool, = Path(os.environ["ANDROID_NDK_HOME"]).glob("toolchains/llvm/prebuilt/*/bin/llvm-strip")
    with tempfile.TemporaryDirectory() as work:
        source = Path(work) / "input.so"
        source.write_bytes(data)
        subprocess.run([str(tool), "--strip-unneeded", str(source)], check=True)
        return source.read_bytes()


def match(apk, sources):
    members = [item for item in apk.infolist() if item.filename.endswith(".so")]
    names = {m.filename for m in members}
    if not names or len(members) != len(names) or names != sources.keys():
        raise ValueError(f"missing, extra or duplicate native payloads {sorted(names ^ sources.keys())}")
    result = []
    for name in sorted(names):
        origin, data = sources[name]
        binary = apk.read(name)
        action = "unchanged"
        if data != binary:
            if not origin.startswith("pkg:maven/") or stripped(data) != binary:
                raise ValueError(f"unexplained native payload for {name} from {origin}")
            action = "llvm-strip --strip-unneeded"
        result.append(dict(path=name, source=origin, transform=action,
                           input_sha256=sha(data), apk_sha256=sha(binary)))
    return result


def verify_native_inputs(flavor, apk, abis):
    report = match(apk, inputs(flavor, abis))
    destination = ROOT / "target/native-provenance"
    destination.mkdir(parents=True, exist_ok=True)
    (destination / f"{flavor}.json").write_text(json.dumps(report, indent=2, sort_keys=True) + "\n")
    print(flavor, len(report), "native payloads traced to reviewed dependencies and JNI output")
