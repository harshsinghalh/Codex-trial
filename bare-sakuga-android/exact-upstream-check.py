#!/usr/bin/env python3
"""Reconstruct only the overlay inputs from pinned Chromium + Bare patches.
This is a source compatibility check, NOT a Chromium compilation.
"""
import pathlib
import re
import shutil
import subprocess
import sys
import tempfile
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "overlays"))
import apply as overlay
import source_backup

BARE_PIN = "a0765154d82db7a521e22774a4ad6c4143543582"
CHROMIUM_PIN = "52bdd21723d5db0c9ab11716d38feac74828cf84"

def run(*args, cwd=None):
    subprocess.run(args, cwd=cwd, check=True)

def main():
    targets = set(source_backup.target_paths()) - {overlay.DRAWABLE, overlay.DRAWABLE_NIGHT}
    with tempfile.TemporaryDirectory(prefix="bare-exact-source-") as temporary:
        work = pathlib.Path(temporary)
        bare = work / "bare"
        src = work / "chromium"
        src.mkdir()
        run("git", "clone", "--depth", "1", "--branch", "v2.0.10",
            "https://github.com/BareBrowser/bare-browser.git", str(bare))
        assert subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=bare,
            text=True).strip() == BARE_PIN, "Bare tag mismatch"
        patches = []
        for patch in sorted((bare / "patches").glob("*.patch")):
            text = patch.read_text(encoding="utf-8", errors="surrogateescape")
            sections = re.split(r"(?=^diff --git )", text, flags=re.M)
            relevant = []
            for section in sections:
                first = section.splitlines()[0] if section else ""
                m = re.fullmatch(r"diff --git a/(\S+) b/(\S+)", first)
                if m and targets.intersection(m.groups()):
                    if m.group(1) != m.group(2):
                        raise RuntimeError("Review renamed source target: " + first)
                    relevant.append(section)
            if relevant:
                patches.append((patch.name, relevant))
        first_change = {}
        for name, sections in patches:
            for section in sections:
                target = section.splitlines()[0].split(" b/", 1)[1]
                first_change.setdefault(target, section)
        for target in sorted(targets):
            first = first_change.get(target, "")
            if re.search(r"^new file mode ", first, re.M):
                continue
            url = "https://raw.githubusercontent.com/chromium/chromium/" + CHROMIUM_PIN + "/" + target
            dest = src / target
            dest.parent.mkdir(parents=True, exist_ok=True)
            with urllib.request.urlopen(url, timeout=45) as response:
                dest.write_bytes(response.read())
        for name, sections in patches:
            diff = work / name
            diff.write_text("".join(sections), encoding="utf-8", errors="surrogateescape")
            run("git", "apply", "--check", "--whitespace=nowarn", str(diff), cwd=src)
            run("git", "apply", "--whitespace=nowarn", str(diff), cwd=src)
        missing = [name for name in sorted(targets) if not (src / name).is_file()]
        assert not missing, missing
        for variant in ("glass", "pure"):
            edition = work / variant
            shutil.copytree(src, edition)
            planned = overlay.planned_changes(edition, variant)
            assert len(planned) == 19, len(planned)
            for path, content in planned.items():
                if path.relative_to(edition).as_posix() == overlay.MANIFEST:
                    # Chromium's AndroidManifest.xml is a Jinja template, not compiled XML.
                    # Ensure only the exact application-label token changed.
                    base_manifest = (src / overlay.MANIFEST).read_text(encoding="utf-8")
                    old_label = 'android:label="{% block application_label %}@string/bare_launcher_label{% endblock %}"'
                    label = "Bare Glass" if variant == "glass" else "Bare Sakuga"
                    new_label = 'android:label="{% block application_label %}' + label + '{% endblock %}"'
                    assert base_manifest.count(old_label) == 1
                    assert content == base_manifest.replace(old_label, new_label), "Manifest changed outside launcher label"
                elif path.suffix == ".xml":
                    ET.fromstring(content)
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(content, encoding="utf-8")
            assert planned == overlay.planned_changes(edition, variant), "Non-idempotent overlay"
            print(f"{variant}: 19 exact-source changes validated; both day/night plates present")
        print(f"Verified {len(targets)} upstream inputs across {len(patches)} relevant Bare patches.")
        print("No APK compiled; Android runtime validation remains separate.")

if __name__ == "__main__":
    main()
