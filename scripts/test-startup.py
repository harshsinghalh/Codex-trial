#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Exercise the report and device guards with local inputs. No device is touched."""
from pathlib import Path
import tempfile
import unittest
import xml.etree.ElementTree as ET
from unittest.mock import patch

from verify_startup import TEST, changed, dedicated_device, measure, snapshot, verify_rules, verify_target


def report():
    build = {"fingerprint": "device-id", "version": {"sdk": 34}}
    row = {"className": TEST, "name": "coldServerEntry",
           "metrics": {"timeToInitialDisplayMs": {"runs": [410.2] * 10}}}
    return {"context": {"build": build}, "benchmarks": [row]}


class ColdStartGate(unittest.TestCase):
    def test_limit_applies_to_every_run(self):
        data = report()
        samples = data["benchmarks"][0]["metrics"]["timeToInitialDisplayMs"]["runs"]
        samples[-1] = 449.999
        self.assertEqual(measure(data, "device-id", 34), samples)
        for bad in (450, 499.2, 0, -1, None, "400", True, float("nan"), float("inf")):
            samples[-1] = bad
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                measure(data, "device-id", 34)
        samples.pop()
        with self.assertRaises(ValueError):
            measure(data, "device-id", 34)

    def test_wrong_device_and_unrelated_or_duplicate_results_fail(self):
        data = report()
        for fingerprint, sdk in (("other", 34), ("device-id", 35)):
            with self.assertRaises(ValueError):
                measure(data, fingerprint, sdk)
        data["benchmarks"] *= 2
        with self.assertRaises(ValueError):
            measure(data, "device-id", 34)
        data["benchmarks"][0]["name"] = "warmStart"
        with self.assertRaises(ValueError):
            measure(data, "device-id", 34)

    def test_reports_must_change(self):
        self.assertEqual(changed({"old": 1}, {"old": 1}), [])
        self.assertEqual(changed({"old": 1}, {"old": 2}), ["old"])
        self.assertEqual(changed({"old": 1}, {"old": 1, "new": 3}), ["new"])

    def test_train_both_profiles_and_reject_runner_rules(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            baseline = folder / "baseline-prof.txt"
            startup = folder / "startup-prof.txt"
            baseline.write_text("Lio/huly/android/MainActivity;\n")
            for invalid in ("", "Landroidx/core/Service;", "Lio/huly/android/MainActivityOther;"):
                startup.write_text(invalid)
                with self.assertRaises(ValueError):
                    verify_rules(folder, {})
            startup.write_text("HSPLio/huly/android/MainActivity;->onCreate()V\n")
            verify_rules(folder, {})
            with self.assertRaisesRegex(ValueError, "stale"):
                verify_rules(folder, snapshot(folder, "*-prof.txt"))
            baseline.write_text(baseline.read_text() + "Lio/huly/android/performance/LaunchTest;\n")
            with self.assertRaisesRegex(ValueError, "runner"):
                verify_rules(folder, {})

    def test_generated_target_is_profileable_and_isolated(self):
        manifest = """<manifest xmlns:android="http://schemas.android.com/apk/res/android"
            package="io.huly.android.benchmark">
            <application android:debuggable="false">
              <profileable android:shell="true"/>
              <activity><intent-filter><data android:scheme="io.huly.android.benchmark"/></intent-filter></activity>
            </application>
        </manifest>"""
        verify_target(ET.fromstring(manifest))
        for bad in (
            manifest.replace('package="io.huly.android.benchmark"', 'package="io.huly.android"'),
            manifest.replace('android:debuggable="false"', 'android:debuggable="true"'),
            manifest.replace('android:shell="true"', 'android:shell="false"'),
            manifest.replace('android:scheme="io.huly.android.benchmark"', 'android:scheme="io.huly.android"'),
        ):
            with self.assertRaises(ValueError):
                verify_target(ET.fromstring(bad))

    @patch("verify_startup.subprocess.check_output")
    def test_emulator_multiple_targets_and_occupied_device_fail(self, command):
        with self.assertRaises(ValueError):
            dedicated_device("emulator-5554")
        command.assert_not_called()
        devices = "List of devices attached\nphone\tdevice\n"
        command.return_value = devices + "second\tdevice\n"
        with self.assertRaises(RuntimeError):
            dedicated_device("phone")
        command.side_effect = [devices, "1"]
        with self.assertRaises(ValueError):
            dedicated_device("phone")
        properties = [devices, "", "0", "34", "device-id"]
        for package in ("io.huly.android.performance", "io.huly.android.benchmark"):
            command.side_effect = [*properties, "package:android\npackage:" + package]
            with self.assertRaisesRegex(RuntimeError, "refusing"):
                dedicated_device("phone")
        command.side_effect = [*properties, "package:android\npackage:io.huly.android"]
        self.assertEqual(dedicated_device("phone"), ("device-id", 34))


if __name__ == "__main__":
    unittest.main()
