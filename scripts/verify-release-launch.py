#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Check the signed optimized client on an isolated English-language Android emulator."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "io.huly.android"
ACTIVITY = PACKAGE + "/.MainActivity"


def require(ok, reason):
    if not ok:
        raise RuntimeError(reason)


def verify(apk, serial):
    require(re.fullmatch(r"emulator-\d+", serial), "Specify a dedicated local emulator.")
    tools = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0"
    subprocess.run([tools / "apksigner", "verify", apk], check=True)
    info = subprocess.check_output([tools / "aapt", "dump", "badging", apk], text=True)
    require(info.startswith(f"package: name='{PACKAGE}' ") and "application-debuggable" not in info
            and "testOnly" not in info, "Expected a signed release APK.")

    def adb(*args):
        return subprocess.check_output(["adb", "-s", serial, *args], timeout=120, text=True).strip()

    def shell(*args):
        return adb("shell", *args)

    def screen():
        for _ in range(3):
            data = adb("exec-out", "uiautomator", "dump", "--compressed", "/dev/tty")
            start, end = data.find("<hierarchy"), data.find("</hierarchy>")
            if 0 <= start < end:
                break
            time.sleep(1)
        require(0 <= start < end, "No UI tree. Check the screen lock and locale.")
        root = ET.fromstring(data[start:end + len("</hierarchy>")])
        return [n for n in root.iter("node") if n.get("package") == PACKAGE]

    def find(nodes, text):
        found = [n for n in nodes if n.get("text") == text]
        require(len(found) == 1, "Missing or duplicate UI label " + text)
        return found[0]

    def submit_button(nodes):
        label = find(nodes, "Check server")
        # Compose can expose an enabled label nested inside a disabled clickable region.
        targets = [n for n in nodes if n.get("clickable") == "true" and label in n.iter("node")]
        require(len(targets) == 1, "Expected one actionable region for Check server.")
        return targets[0]

    def tap(node):
        x, y, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
        require(x < right and y < bottom, "Control is off screen. Use a tall portrait device.")
        shell("input", "tap", str((x + right) // 2), str((y + bottom) // 2))

    require(shell("getprop", "ro.kernel.qemu") == "1", "Expected an emulator.")
    paths = shell("pm", "path", PACKAGE).splitlines()
    require(len(paths) == 1 and paths[0].startswith("package:/"), "Install one universal APK first.")
    remote = paths[0].removeprefix("package:")
    require(re.fullmatch(r"/data/app/[a-zA-Z0-9_+./=~-]+/base.apk", remote), "Unexpected APK path.")
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    require(shell("sha256sum", remote).split()[0] == digest, "Different APK installed.")
    print("Installed APK matched", digest, flush=True)
    launch = shell("am", "start", "-W", "-S", "-n", ACTIVITY)
    print(launch, flush=True)
    # Collect independent form diagnostics after a timeout. A timeout still fails the check.
    launched = "Status: ok" in launch
    time.sleep(2 if launched else 12)
    nodes = screen()
    find(nodes, "Connect to your server")
    find(nodes, "Certificate and service settings")
    fields = [n for n in nodes if n.get("class") == "android.widget.EditText"]
    require(len(fields) == 1 and fields[0].get("text", "") in ("", "Huly server URL"),
            "The server address was not empty. Use a fresh emulator.")
    submit = submit_button(nodes)
    require(submit.get("enabled") == "false", "Check server must start disabled.")
    windows = shell("dumpsys", "window", "windows")
    blocks = re.split(r"(?m)^\s*Window #\d+ ", windows)
    active = [b for b in blocks if PACKAGE + "/" in b.split("\n", 1)[0]]
    require(any("SECURE" in b or any(int(v, 16) & 0x2000 for v in re.findall(r"\bfl=#([0-9a-fA-F]+)", b))
                for b in active), "Missing secure window flag.")
    print("Blank server form and secure window passed", flush=True)
    tap(fields[0])
    time.sleep(1)
    shell("input", "text", "http")
    time.sleep(1)
    shell("input", "text", ":")
    shell("input", "keyevent", "KEYCODE_SLASH", "KEYCODE_SLASH")
    shell("input", "text", "example.invalid")
    time.sleep(2)
    if "mInputShown=true" in shell("dumpsys", "input_method"):
        shell("input", "keyevent", "KEYCODE_BACK")
        time.sleep(1)
    entered = screen()
    require(find(entered, "http://example.invalid").get("class") == "android.widget.EditText",
            "Emulator did not enter the full cleartext test address.")
    submit = submit_button(entered)
    require(submit.get("enabled") == "true", "Address input was not accepted.")
    tap(submit)
    time.sleep(1)
    result = screen()
    find(result, "Check the HTTPS address, QR image and service settings.")
    require(all(n.get("text") != "Password" for n in result), "Unexpected password prompt.")
    print("Cleartext address rejected before sign-in", flush=True)
    require(launched, "Activity launch did not complete successfully.")


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("apk", type=Path)
    cli.add_argument("--serial", required=True)
    args = cli.parse_args()
    verify(args.apk, args.serial)
