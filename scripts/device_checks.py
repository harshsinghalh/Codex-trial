#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Run all four debug test packages on a clean, explicitly selected emulator."""

import argparse
import base64
import json
import os
import re
import subprocess
import sys
from contextlib import ExitStack, contextmanager
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1] / "android"
APP = "io.huly.android.debug"
RUNNER = "androidx.test.runner.AndroidJUnitRunner"
ENGINE = "io.huly.android.core.enginebridge"
DOCS = "io.huly.android.feature.documents"
UI = {
    "io.huly.android.FirstLaunchTest#secureLaunchAndInsecureAddressRecovery",
    "io.huly.android.MediaRuntimeTest#initializeRenderAndReleaseWithNoImplicitCapture",
}
SUITES = {
    "bridge": (
        ENGINE + ".test",
        "core/engine-bridge/build/outputs/apk/androidTest/debug/engine-bridge-debug-androidTest.apk",
        {
            ENGINE + ".DeviceEngineTest#nativeStorageSearchAndRank",
            ENGINE + ".DeviceEditorTest#commandIsAtomicAfterReopen",
            ENGINE + ".DeviceEngineTest#prefixIndexReopensAndRestoresRejectedTitle",
            ENGINE + ".DeviceEngineTest#workspaceDeliveryKeysSurviveReopenAndChangeOnRevocation",
            ENGINE + ".DeviceEngineTest#keystoreReopenIsolationAndRemoval",
            ENGINE + ".DeviceAccountsTest#cachedSwitchAndSignOutAreScopedByServer",
            ENGINE + ".DeviceWorkflowTest#retryTimeReportAcrossNativeReopenAndAcknowledgement",
            ENGINE + ".DeviceWorkflowTest#nativePdfOpensAndTemporaryFileIsRemoved",
        },
    ),
    "pdf": (
        DOCS + ".test",
        "feature/documents/build/outputs/apk/androidTest/debug/documents-debug-androidTest.apk",
        {DOCS + ".PlatformPdfTest#longDocumentOpensWithMultiplePages",
         DOCS + ".DeviceEditingTest#slashHeadingAndSelectionSurviveEncryptedReopen"},
    ),
    **{
        flavor: (
            APP + ".test",
            f"app/build/outputs/apk/androidTest/{flavor}/debug/app-{flavor}-debug-androidTest.apk",
            UI,
        )
        for flavor in ("foss", "play")
    },
}


def verify(output, expected):
    """Check raw 'am instrument -w -r' events, including the runner's final result."""
    passed = set()
    active = None
    fields = {}
    result = False
    summary = False
    ended = False
    count = len(expected)
    success = f"OK ({count} {'test' if count == 1 else 'tests'})"
    for line in output.splitlines():
        if line.startswith("OK (") or line.startswith("FAILURES!!!"):
            if not result or ended or summary or line != success:
                raise ValueError("unexpected JUnit summary")
            summary = True
            continue
        if not line.startswith("INSTRUMENTATION_"):
            continue
        if ended:
            raise ValueError("instrumentation continued after its final result")
        if result:
            if line != "INSTRUMENTATION_CODE: -1" or not summary:
                raise ValueError("invalid runner termination")
            ended = True
        elif line.startswith("INSTRUMENTATION_STATUS: "):
            name, _, value = line.removeprefix("INSTRUMENTATION_STATUS: ").partition("=")
            if name in ("class", "test", "numtests"):
                if name in fields:
                    raise ValueError(f"duplicate {name} in status")
                fields[name] = value
        elif line.startswith("INSTRUMENTATION_STATUS_CODE: "):
            status = line.removeprefix("INSTRUMENTATION_STATUS_CODE: ")
            case = fields.get("class", "") + "#" + fields.get("test", "")
            if case not in expected or fields.get("numtests") != str(len(expected)):
                raise ValueError(f"unexpected test or suite size for {case}")
            if status == "1" and active is None and case not in passed:
                active = case
            elif status == "0" and active == case:
                passed.add(case)
                active = None
            else:
                raise ValueError(f"unsuccessful or out-of-order status {status} for {case}")
            fields.clear()
        elif line.startswith("INSTRUMENTATION_RESULT: stream="):
            if fields or active or passed != expected:
                raise ValueError(f"incomplete result, missing {sorted(expected - passed)}")
            result = True
        else:
            raise ValueError(f"unexpected runner output {line!r}")
    if not ended:
        raise ValueError(f"incomplete result, missing {sorted(expected - passed)}")


def timeout_context(output, expected):
    """Describe the last recognized event without copying arbitrary device output."""
    if isinstance(output, bytes):
        output = output.decode("utf-8", errors="replace")
    fields = {}
    last = "no named test event received"
    for line in (output or "").splitlines():
        if line.startswith("INSTRUMENTATION_STATUS: "):
            name, _, value = line.removeprefix("INSTRUMENTATION_STATUS: ").partition("=")
            if name in ("class", "test"):
                fields[name] = value
        elif line.startswith("INSTRUMENTATION_STATUS_CODE: "):
            case = fields.get("class", "") + "#" + fields.get("test", "")
            code = line.removeprefix("INSTRUMENTATION_STATUS_CODE: ")
            if case in expected and code in {"1", "0", "-1", "-2", "-3", "-4"}:
                last = f"last event {case} (status {code})"
            fields.clear()
    return last


def stage_result(output, case):
    """Require exactly one test-only progress event within the successful case."""
    progress = re.compile(r"^INSTRUMENTATION_STATUS: payload=([A-Za-z0-9_-]+)\nINSTRUMENTATION_STATUS_CODE: 2$", re.M)
    records = list(progress.finditer(output))
    if len(records) != 1:
        raise ValueError("expected a single gateway probe result")
    record, = records
    if not (0 <= output.find("INSTRUMENTATION_STATUS_CODE: 1") < record.start()
            < output.find("INSTRUMENTATION_STATUS_CODE: 0")):
        raise ValueError("gateway probe did not run inside the test")
    verify(progress.sub("", output), {case})
    data = record[1]
    return json.loads(base64.b64decode(data + "=" * (-len(data) % 4), altchars=b"-_", validate=True))


def packages(name):
    package, path, _ = SUITES[name]
    if package == APP + ".test":
        yield APP, ROOT / f"app/build/outputs/apk/{name}/debug/app-{name}-debug.apk"
    yield package, ROOT / path


def discover_tests(lines, expected):
    """Read dexdump -a output, whose annotation block precedes the class descriptor."""
    found = set()
    owners = set()
    methods = []
    method = None
    owner = None
    runner = False
    for line in lines:
        if line.startswith(b"Annotations on "):
            match = re.fullmatch(rb"Annotations on method #\d+ '([^']+)'", line.rstrip())
            method = match[1].decode("ascii") if match and match[1].isascii() else None
        elif line.startswith(b"  VISIBILITY_RUNTIME Lorg/junit/Test;"):
            if not method or method in methods:
                raise ValueError("unmapped or duplicate JUnit annotation")
            methods.append(method)
        elif line.startswith(b"  VISIBILITY_RUNTIME Lorg/junit/runner/RunWith;"):
            runner = True
        elif line.startswith(b"  Class descriptor "):
            descriptor = re.fullmatch(rb"  Class descriptor +: 'L([^']+);'", line.rstrip())
            if not descriptor:
                raise ValueError("unrecognized DEX class descriptor")
            owner = descriptor[1].decode("utf-8", "replace").replace("/", ".")
            if methods or (runner and owner != "androidx.test.runner.suites.AndroidClasspathSuite"):
                if owner in owners or not methods:
                    raise ValueError(f"duplicate or unsupported runner class {owner}")
                owners.add(owner)
                found.update(owner + "#" + name for name in methods)
            method = None
            runner = False
            methods.clear()
        elif line.startswith(b"  Superclass ") and b"'Ljunit/framework/TestCase;'" in line:
            if owner != "junit.framework.TestSuite$1":
                raise ValueError(f"unsupported legacy JUnit class {owner}")
    if methods or runner or found != expected or not owners:
        raise ValueError(f"DEX and required tests disagree, missing {sorted(expected - found)}, "
                         f"extra {sorted(found - expected)}")
    return ",".join(sorted(owners))


def host_classes(apk, expected):
    tool = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0/dexdump"
    with subprocess.Popen([tool, "-a", apk], stdout=subprocess.PIPE) as proc:
        try:
            classes = discover_tests(proc.stdout, expected)
        finally:
            proc.stdout.close()
        if proc.wait():
            raise RuntimeError(f"DEX discovery failed for {apk.name}")
    return classes


def emulator(serial, suites):
    if not re.fullmatch(r"emulator-[0-9]+", serial):
        raise ValueError("a dedicated AVD serial is required")

    def adb(*args, timeout=60):
        proc = subprocess.run(
            ["adb", "-s", serial, *args], text=True, capture_output=True, timeout=timeout
        )
        if proc.returncode:
            raise RuntimeError(f"adb {args[0]} failed\n{proc.stdout}\n{proc.stderr}")
        return proc.stdout.strip()

    for key in ("ro.kernel.qemu", "sys.boot_completed"):
        if adb("shell", "getprop", key) != "1":
            raise RuntimeError(f"expected a booted emulator, check {key}")
    print("Android SDK", adb("shell", "getprop", "ro.build.version.sdk"),
          adb("shell", "getprop", "ro.product.cpu.abi"), flush=True)
    existing = set(adb("shell", "pm", "list", "packages", "-u").splitlines())
    if "package:android" not in existing:
        raise RuntimeError("could not read installed package list")
    for name in suites:
        for package, apk in packages(name):
            if "package:" + package in existing:
                raise RuntimeError(f"refusing to replace existing package {package}")
            if not apk.is_file():
                raise FileNotFoundError(apk)

    return adb


@contextmanager
def installed(adb, name):
    def remove(package):
        if adb("uninstall", package) != "Success":
            raise RuntimeError(f"could not uninstall {package}")

    with ExitStack() as cleanup:
        for identity, apk in packages(name):
            # A single streamed package-manager session can stall on software AVDs.
            # Keep the same wall-clock budget for pushing and installing the APK.
            print(f"Installing {apk.name}", flush=True)
            result = adb("install", "--no-streaming", "-t", str(apk), timeout=300)
            if "Success" not in result.splitlines():
                raise RuntimeError(f"install failed for {identity}: {result}")
            cleanup.callback(remove, identity)
            print(f"Installed {identity}", flush=True)
        yield


def run(serial, host_discovery=False):
    adb = emulator(serial, SUITES)
    selectors = {}
    if host_discovery:
        for name, (_, path, expected) in SUITES.items():
            classes = host_classes(ROOT / path, expected)
            selectors[name] = ["-e", "class", classes]
            print(f"Discovered {len(expected)} compiled {name} tests in {classes}", flush=True)
    failures = []
    for name, (package, _, expected) in SUITES.items():
        print(f"Running {name}", flush=True)
        with installed(adb, name):
            try:
                result = adb("shell", "am", "instrument", "-w", "-r",
                             *selectors.get(name, []), f"{package}/{RUNNER}", timeout=600)
                print(result, flush=True)
                verify(result, expected)
            except (ValueError, RuntimeError, subprocess.TimeoutExpired) as error:
                detail = str(error)
                if isinstance(error, subprocess.TimeoutExpired):
                    detail = f"timed out after {error.timeout}s, {timeout_context(error.stdout, expected)}"
                print(f"{name} failed: {detail}", file=sys.stderr, flush=True)
                failures.append(name)
    if failures:
        raise RuntimeError(f"device suites failed: {failures}")
    print(f"Verified {sum(len(tests) for _, _, tests in SUITES.values())} device test executions")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--host-discovery", action="store_true",
                        help="discover every compiled JUnit 4 test with the SDK dexdump tool before installation")
    args = parser.parse_args()
    run(args.serial, args.host_discovery)
