#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Deterministic CycloneDX component inventories, with declared license evidence."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import tomllib
from urllib.parse import quote

ROOT = Path(__file__).resolve().parents[1]
DEST = ROOT / "target/inventory"
ANDROID = ROOT / "android/app/build/inventory"
TARGETS = ["aarch64-linux-android", "armv7-linux-androideabi", "x86_64-linux-android"]
EPL = "EPL-2.0"


def entry(name, version, ref, licenses, digest=None, kind="library"):
    item = {"type": kind, "name": name, "version": version, "bom-ref": ref}
    if ref.startswith("pkg:"):
        item["purl"] = ref
    if digest:
        if not re.fullmatch("[0-9a-f]{64}", digest):
            raise ValueError(f"Bad SHA-256 for {ref}")
        item["hashes"] = [{"alg": "SHA-256", "content": digest}]
    if licenses:
        item["licenses"] = [{"license": {"name": license_name}} for license_name in sorted(set(licenses))]
    return item


def cargo(folder, package, targets):
    def run(*args):
        return subprocess.check_output(["cargo", *args], cwd=folder, text=True)
    source = json.loads(run("metadata", "--format-version", "1", "--locked"))
    lock = tomllib.loads((folder / "Cargo.lock").read_text())
    hashes = {(p["name"], p["version"]): p["checksum"] for p in lock["package"] if p.get("checksum")}
    selected = set()
    for target in targets:
        records = run("tree", "--locked", "--prefix", "none", "--edges", "normal",
                      "--target", target, "-p", package, "--format", "{p}")
        for line in records.splitlines():
            name, version, *_ = line.split()
            selected.add((name, version.removeprefix("v")))
    result = {}
    for module in source["packages"]:
        name, version = module["name"], module["version"]
        key = name, version
        if key not in selected:
            continue
        if key in result:
            raise ValueError(f"Ambiguous source for {name} {version}")
        license_name = module.get("license")
        if module["source"] is None:
            if license_name != EPL:
                raise ValueError(f"{name} missing {EPL} declaration")
            ref, digest = f"local:{name}@{version}", None
        else:
            if not module["source"].startswith("registry+"):
                raise ValueError(f"Unreviewed source for {name}")
            ref, digest = f"pkg:cargo/{quote(name)}@{quote(version)}", hashes[key]
        result[key] = entry(name, version, ref, [license_name] if license_name else [], digest)
    if result.keys() != selected:
        raise ValueError(f"Incomplete Cargo inventory {selected - result.keys()}")
    return list(result.values())


def verifier_license(version, expected):
    # The AAR comes from the locked Rust crate, via scripts/build-native.sh.
    metadata = json.loads(subprocess.check_output(
        ["cargo", "metadata", "--format-version", "1", "--locked"], cwd=ROOT))
    module, = (p for p in metadata["packages"] if p["name"] == "rustls-platform-verifier-android"
               and p["version"] == version)
    folder = Path(module["manifest_path"]).parent / "maven/rustls/rustls-platform-verifier" / version
    aar = folder / f"rustls-platform-verifier-{version}.aar"
    if hashlib.sha256(aar.read_bytes()).hexdigest() != expected:
        raise ValueError("The Rust verifier AAR differs from its Cargo package")
    return [module["license"]], f"cargo:{module['name']}@{version}"


def android(flavor):
    data = json.loads((ANDROID / (flavor + ".json")).read_text())
    result = []
    # Multiple dependency paths can resolve to identical files and metadata.
    seen = set()
    for artifact in data["artifacts"]:
        evidence = json.dumps(artifact, sort_keys=True)
        if evidence in seen:
            continue
        seen.add(evidence)
        name, version, group = (artifact[k] for k in ("name", "version", "group"))
        if flavor == "foss" and group in {"com.google.firebase", "com.google.android.gms"}:
            raise ValueError("FOSS contains a Play dependency")
        ref = f"pkg:maven/{quote(group)}/{quote(name)}@{quote(version)}"
        licenses = artifact["licenses"]
        source = artifact["source"]
        if group == "rustls" and name == "rustls-platform-verifier":
            licenses, source = verifier_license(version, artifact["hash"])
        item = entry(name, version, ref, licenses, artifact["hash"])
        item["group"] = group
        item["properties"] = [{"name": "huly:artifact", "value": artifact["artifact"]}]
        if source:
            item["properties"].append({"name": "huly:license-source", "value": source})
        result.append(item)
    for font in ("inter", "jetbrains_mono"):
        notice = ROOT / f"THIRD_PARTY/{font}_OFL.txt"
        if "Open Font License, Version 1.1" not in notice.read_text():
            raise ValueError(f"Missing OFL notice for {font}")
        path = ROOT / f"android/core/designsystem/src/main/res/font/{font}.ttf"
        sha = hashlib.sha256(path.read_bytes()).hexdigest()
        result.append(entry(path.name, sha[:12], f"font:{font}", ["OFL-1.1"], sha, "file"))
    return result, data["version"]


def emit(label, version, components):
    components.sort(key=lambda c: c["bom-ref"])
    refs = [c["bom-ref"] for c in components]
    if not refs or len(refs) != len(set(refs)):
        raise ValueError(f"Empty or ambiguous inventory for {label}")
    root = entry(label, version, "application:" + label, [EPL], kind="application")
    output = {"bomFormat": "CycloneDX", "specVersion": "1.6", "version": 1,
              "metadata": {"component": root}, "components": components}
    path = DEST / (label + ".cdx.json")
    path.write_text(json.dumps(output, sort_keys=True, indent=2, ensure_ascii=False) + "\n")
    missing = [item["bom-ref"] for item in components if not item.get("licenses")]
    print(f"{path.name} contains {len(components)} components, {len(missing)} without declarations")
    return missing


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--gateway-only", action="store_true")
    parser.add_argument("--require-declarations", action="store_true")
    args = parser.parse_args()
    DEST.mkdir(parents=True, exist_ok=True)
    if not (ROOT / "LICENSE").read_text().startswith("Eclipse Public License - v 2.0"):
        raise ValueError("Missing repository EPL-2.0 license")
    folder = ROOT / "backend-mobile-gateway"
    name = "huly-mobile-gateway"
    modules = cargo(folder, name, ["x86_64-unknown-linux-gnu"])
    gateway, = (m for m in modules if m["name"] == name)
    modules.remove(gateway)
    missing = {name: emit(name, gateway["version"], modules)}
    if not args.gateway_only:
        native = cargo(ROOT, "huly-uniffi", TARGETS)
        for flavor in ("foss", "play"):
            artifacts, version = android(flavor)
            missing[flavor] = emit("huly-" + flavor, version, native + artifacts)
    (DEST / ("gateway-review.json" if args.gateway_only else "license-review.json")).write_text(
        json.dumps(missing, indent=2, sort_keys=True) + "\n")
    if args.require_declarations and any(missing.values()):
        raise SystemExit("Missing third-party license declarations. See target/inventory.")


if __name__ == "__main__":
    main()
