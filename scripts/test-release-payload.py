#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Regression tests for the APK and bundle comparison. Does not require the Android SDK."""

from pathlib import Path
import runpy
from struct import pack_into
from io import BytesIO
import tempfile
import unittest
from unittest.mock import patch
import warnings
import zipfile

from native_provenance import add, artifact, match, sha
from device_checks import UI
from notification_payload import (
    ACCESSIBILITY_CLASSES, DEVICE_CLASSES, GATEWAY_PROBE, SCREENSHOT_TOOL, check_providers, defined_classes,
)
from verify_device_packages import RUNNER, check_classes, signer, target_manifest


class NativeProvenance(unittest.TestCase):
    lib = "lib/arm64-v8a/libexample.so"
    ref = "pkg:maven/test/example@1"

    def test_source_digest_and_stripped_output(self):
        with zipfile.ZipFile(BytesIO(), "w") as apk, patch("native_provenance.stripped", return_value=b"clean"):
            apk.writestr(self.lib, b"clean")
            item, = match(apk, {self.lib: (self.ref, b"original")})
            self.assertEqual(item["input_sha256"], sha(b"original"))
            self.assertEqual(item["apk_sha256"], sha(b"clean"))
            self.assertEqual(item["transform"], "llvm-strip --strip-unneeded")
            with self.assertRaisesRegex(ValueError, "unexplained"):
                match(apk, {self.lib: ("local:huly-uniffi", b"original")})

    def test_changed_and_missing_library(self):
        with zipfile.ZipFile(BytesIO(), "w") as apk, patch("native_provenance.stripped", return_value=b"clean"):
            apk.writestr(self.lib, b"modified")
            with self.assertRaisesRegex(ValueError, "unexplained"):
                match(apk, {self.lib: (self.ref, b"original")})
            with self.assertRaisesRegex(ValueError, "missing"):
                match(apk, {"lib/x86_64/libexample.so": (self.ref, b"modified")})

    def test_ambiguous_aar_and_duplicate_apk_entry(self):
        sources = {}
        add(sources, self.lib, self.ref, b"original")
        with self.assertRaisesRegex(ValueError, "ambiguous"):
            add(sources, self.lib, self.ref, b"original")
        with zipfile.ZipFile(BytesIO(), "w") as apk:
            apk.writestr(self.lib, b"original")
            with self.assertWarns(UserWarning):
                apk.writestr(self.lib, b"original")
            with self.assertRaisesRegex(ValueError, "duplicate"):
                match(apk, sources)

    def test_cache_file_must_match_inventory(self):
        with tempfile.TemporaryDirectory() as directory, patch.dict("os.environ", {"GRADLE_USER_HOME": directory}):
            path = Path(directory) / "caches/modules-2/files-2.1/test/example/1/digest/example.aar"
            path.parent.mkdir(parents=True)
            component = {"group": "test", "name": "example", "version": "1", "bom-ref": self.ref,
                         "hashes": [{"alg": "SHA-256", "content": sha(b"verified")}]}
            path.write_bytes(b"verified")
            self.assertEqual(artifact(component, path.name), path)
            path.write_bytes(b"wrong")
            with self.assertRaisesRegex(ValueError, "no matching"):
                artifact(component, path.name)


class BundleComparison(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        root = Path(directory.name)
        self.apk = root / "release.apk"
        self.bundle = root / "bundle/fossRelease/app-foss-release.aab"
        self.bundle.parent.mkdir(parents=True)
        compare = runpy.run_path(str(Path(__file__).with_name("verify-release-payload.py")))["compare_bundle"]
        self.compare = compare
        shared = "lib/arm64-v8a/libhuly_uniffi.so"
        profiles = "BUNDLE-METADATA/com.android.tools.build.profiles/"
        self.entries = {"base/dex/classes.dex": b"code", "base/" + shared: b"library",
                        profiles + "baseline.prof": b"profile", profiles + "baseline.profm": b"metadata"}
        with zipfile.ZipFile(self.apk, "w") as output:
            output.writestr("classes.dex", b"code")
            output.writestr(shared, b"library")
            output.writestr("assets/dexopt/baseline.prof", b"profile")
            output.writestr("assets/dexopt/baseline.profm", b"metadata")

    def check_pair(self):
        with zipfile.ZipFile(self.bundle, "w", compression=zipfile.ZIP_DEFLATED) as output:
            for name, data in self.entries.items():
                output.writestr(name, data)
        with zipfile.ZipFile(self.apk) as apk:
            self.compare("foss", apk, self.bundle)

    def test_matching_payloads_with_different_compression(self):
        self.check_pair()

    def test_altered_library(self):
        self.entries["base/lib/arm64-v8a/libhuly_uniffi.so"] = b"changed"
        with self.assertRaisesRegex(ValueError, "differs"):
            self.check_pair()

    def test_missing_profile(self):
        del self.entries["BUNDLE-METADATA/com.android.tools.build.profiles/baseline.prof"]
        with self.assertRaisesRegex(ValueError, "mismatch"):
            self.check_pair()

    def test_extra_dex(self):
        self.entries["base/dex/classes2.dex"] = b"more code"
        with self.assertRaisesRegex(ValueError, "mismatch"):
            self.check_pair()

    def test_duplicate_archive_paths(self):
        with warnings.catch_warnings():
            warnings.filterwarnings("ignore", message="Duplicate name:.*", category=UserWarning)
            with zipfile.ZipFile(self.apk, "a") as output:
                output.writestr("classes.dex", b"code")
        with self.assertRaisesRegex(ValueError, "duplicate"):
            self.check_pair()


class ProviderIsolation(unittest.TestCase):
    @staticmethod
    def dex(*names):
        # Include a referenced Firebase type with no definition in every case.
        extra = [b"com/google/firebase/OptionalReference"]
        types = [*names, *extra]
        strings = 112
        descriptors = strings + 4 * len(types)
        classes = descriptors + 4 * len(types)
        data = bytearray(classes + 32 * len(names))
        data[:8] = b"dex\n039\0"
        pack_into("<I", data, 40, 0x12345678)
        pack_into("<4I", data, 56, len(types), strings, len(types), descriptors)
        pack_into("<2I", data, 96, len(names), classes)
        for i, name in enumerate(types):
            pack_into("<I", data, strings + 4 * i, len(data))
            pack_into("<I", data, descriptors + 4 * i, i)
            if i < len(names):
                pack_into("<I", data, classes + 32 * i, i)
            data.extend(bytes([len(name) + 2]) + b"L" + name + b";\0")
        return bytes(data)

    def verify(self, flavor, *names):
        with zipfile.ZipFile(BytesIO(), "w") as archive:
            archive.writestr("classes.dex", self.dex(b"io/huly/android/core/work/InboxReplyReceiver"))
            archive.writestr("classes2.dex", self.dex(*names))
            check_providers(flavor, archive)

    def test_multidex_does_not_confuse_references_with_definitions(self):
        self.verify("foss", b"io/huly/android/DistributorInbox")
        self.verify("play", b"io/huly/android/PlayInbox")

    def test_rejects_cross_flavor_code(self):
        for package in (b"com/google/firebase/Message", b"com/google/android/gms/Client",
                        b"io/huly/android/PlayInbox"):
            with self.assertRaisesRegex(ValueError, "unexpected"):
                self.verify("foss", b"io/huly/android/DistributorInbox", package)
        with self.assertRaisesRegex(ValueError, "unexpected"):
            self.verify("play", b"io/huly/android/PlayInbox", b"org/unifiedpush/android/Client")

    def test_rejects_missing_service_and_truncated_dex(self):
        with self.assertRaisesRegex(ValueError, "missing"):
            self.verify("play")
        with self.assertRaises(ValueError):
            list(defined_classes(self.dex(b"abc")[:120]))


    def test_no_probe_or_screenshot_library_in_app(self):
        for name in (GATEWAY_PROBE, GATEWAY_PROBE + b"$Helper", SCREENSHOT_TOOL + b"Roborazzi"):
            with self.subTest(name=name), self.assertRaisesRegex(ValueError, "test-only"):
                self.verify("foss", b"io/huly/android/DistributorInbox", name)

    def test_accessibility_runtime_required_only_in_ui_suites(self):
        classes = {case.split("#", 1)[0].replace(".", "/").encode() for case in UI}
        for required in ACCESSIBILITY_CLASSES:
            with self.subTest(required=required), zipfile.ZipFile(BytesIO(), "w") as apk:
                apk.writestr("classes.dex", self.dex(*classes, *(ACCESSIBILITY_CLASSES - {required})))
                with self.assertRaisesRegex(ValueError, "missing"):
                    check_classes(apk, UI, False)
                apk.writestr("classes2.dex", self.dex(required))
                check_classes(apk, UI, False)
                apk.writestr("classes3.dex", self.dex(required))
                with self.assertRaisesRegex(ValueError, "duplicate"):
                    check_classes(apk, UI, False)

    def test_app_rejects_device_tests_and_accessibility_dependencies(self):
        for owner in ACCESSIBILITY_CLASSES | DEVICE_CLASSES | {b"io/huly/android/performance/LaunchTest",
                                                                b"androidx/benchmark/macro/StartupTimingMetric"}:
            for name in (owner, owner + b"$Nested"):
                with self.subTest(name=name):
                    with self.assertRaisesRegex(ValueError, "test-only"):
                        self.verify("play", b"io/huly/android/PlayInbox", name)
                    with zipfile.ZipFile(BytesIO(), "w") as apk:
                        apk.writestr("classes.dex", self.dex(name))
                        with self.assertRaisesRegex(ValueError, "outside"):
                            check_classes(apk, set(), False)

    def test_r8_mapping_catches_renamed_test_dependencies(self):
        audit = runpy.run_path(str(Path(__file__).with_name("verify-release-payload.py")))
        mapping = audit["mapping"]
        with tempfile.TemporaryDirectory() as temp, patch.dict(mapping.__globals__, {"OUTPUT": Path(temp)}):
            folder = Path(temp) / "mapping/playRelease"
            folder.mkdir(parents=True)
            for owner in {GATEWAY_PROBE} | ACCESSIBILITY_CLASSES | DEVICE_CLASSES:
                original = owner.decode().replace("/", ".")
                (folder / "mapping.txt").write_text(original + " -> a.b:\n")
                with self.subTest(original=original), self.assertRaisesRegex(ValueError, "test-only"):
                    mapping("play")

    def test_required_bridge_classes_across_dex_files(self):
        cases = {"example.DeviceTest#first", "example.DeviceTest#second"}
        with zipfile.ZipFile(BytesIO(), "w") as apk:
            apk.writestr("classes.dex", self.dex(b"example/DeviceTest"))
            with self.assertRaisesRegex(ValueError, "missing"):
                check_classes(apk, cases, True)
            apk.writestr("classes2.dex", self.dex(GATEWAY_PROBE))
            check_classes(apk, cases, True)
            with self.assertRaisesRegex(ValueError, "outside"):
                check_classes(apk, cases, False)
            apk.writestr("classes3.dex", self.dex(b"example/DeviceTest"))
            with self.assertRaisesRegex(ValueError, "duplicate"):
                check_classes(apk, cases, True)


class DevicePackageIdentity(unittest.TestCase):
    def test_requires_one_verified_signer(self):
        report = "Signer #1 certificate SHA-256 digest: " + "ab" * 32
        self.assertEqual(signer(report), "ab" * 32)
        for invalid in ("", report[:-1], report + "\n" + report.replace("#1", "#2")):
            with self.assertRaises(ValueError):
                signer(invalid)

    def test_runner_and_target_must_match_the_same_node(self):
        node = (f'E: instrumentation (line=3)\n  A: android:name(0x01010003)="{RUNNER}"\n'
                '  A: android:targetPackage(0x01010021)="example.app"\n')
        target_manifest(node, "example.app")
        for invalid in (node + node, node.replace(RUNNER, "other.Runner"), node.replace("example.app", "other"),
                        node.replace("  A: android:targetPackage", "E: application\n  A: android:targetPackage")):
            with self.assertRaises(ValueError):
                target_manifest(invalid, "example.app")


if __name__ == "__main__":
    unittest.main(buffer=True)
