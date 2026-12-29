#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
import unittest
from unittest.mock import patch
from subprocess import CompletedProcess, TimeoutExpired

from device_checks import APP, SUITES, discover_tests, run, stage_result, timeout_context, verify

CASE = "example.PlatformTest#testOpen"
OTHER = "example.PlatformTest#testClose"


def event(case, code, count=1):
    cls, test = case.split("#")
    return (
        f"INSTRUMENTATION_STATUS: class={cls}\n"
        f"INSTRUMENTATION_STATUS: numtests={count}\n"
        f"INSTRUMENTATION_STATUS: test={test}\n"
        f"INSTRUMENTATION_STATUS_CODE: {code}\n"
    )


def report(cases):
    events = "".join(event(case, code, len(cases)) for case in cases for code in (1, 0))
    tests = "test" if len(cases) == 1 else "tests"
    return events + f"INSTRUMENTATION_RESULT: stream=\nOK ({len(cases)} {tests})\n\nINSTRUMENTATION_CODE: -1\n"


class CompiledTests(unittest.TestCase):
    runner = b"  VISIBILITY_RUNTIME Lorg/junit/runner/RunWith; value=Landroidx/test/ext/junit/runners/AndroidJUnit4;\n"
    test = b"  VISIBILITY_RUNTIME Lorg/junit/Test;\n"
    name = b"  Class descriptor  : 'Lexample/PlatformTest;'\n"
    method = b"Annotations on method #3 'testOpen'\n"
    one = [runner, method, test, b"\n", b"Class #1    -\n", name]

    def test_all_compiled_methods_produce_whole_classes(self):
        two = self.one[:-1] + [b"Annotations on method #4 'testClose'\n", self.test, self.name]
        second = self.one[:-1] + [b"  Class descriptor  : 'Lexample/AnotherTest;'\n"]
        self.assertEqual(discover_tests(two, {CASE, OTHER}), "example.PlatformTest")
        self.assertEqual(discover_tests(two + second, {CASE, OTHER, "example.AnotherTest#testOpen"}),
                         "example.AnotherTest,example.PlatformTest")

    def test_missing_extra_duplicate_truncated_or_unsupported_tests_fail(self):
        for invalid in (
            [], self.one[:-1], self.one + self.one, self.one + [self.method, self.test],
            [self.method, self.test, self.test, self.name], [self.test, self.name],
            self.one + [self.runner, b"  Class descriptor  : 'Lexample/Other;'\n"],
            self.one + [b"  Superclass        : 'Ljunit/framework/TestCase;'\n"],
            self.one[:-1] + [b"Annotations on method #4 'unexpected'\n", self.test, self.name],
        ):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                discover_tests(invalid, {CASE})
        with self.assertRaises(ValueError):
            discover_tests(self.one, {CASE, OTHER})

    def test_discovery_mismatch_stops_before_installation(self):
        with patch("device_checks.emulator") as device, patch(
            "device_checks.host_classes", side_effect=["First", ValueError("unknown class")]
        ), patch("builtins.print"), self.assertRaisesRegex(ValueError, "unknown class"):
            run("emulator-5554", host_discovery=True)
        device.return_value.assert_not_called()

    def test_all_suites_run_with_identical_verification_and_budget(self):
        commands = []

        def classes(apk, expected):
            return ",".join(sorted({case.split("#")[0] for case in expected}))

        def adb(*args, **options):
            if "instrument" not in args:
                return "Success"
            name = list(SUITES)[len(commands)]
            package, _, cases = SUITES[name]
            self.assertEqual(args[5:8], ("-e", "class", classes(None, cases)))
            self.assertTrue(args[-1].startswith(package + "/"))
            self.assertEqual(options["timeout"], 600)
            commands.append(name)
            return report(cases)

        with patch("device_checks.emulator", return_value=adb), patch(
            "device_checks.host_classes", side_effect=classes
        ), patch("builtins.print"):
            run("emulator-5554", host_discovery=True)
        self.assertEqual(commands, list(SUITES))


class Results(unittest.TestCase):
    def test_success(self):
        for cases in ({CASE}, {CASE, OTHER}):
            verify(report(cases), cases)

    def test_older_device_packages_cannot_pass_editor_coverage(self):
        for module, required in (
            ("bridge", "io.huly.android.core.enginebridge.DeviceEditorTest#commandIsAtomicAfterReopen"),
            ("pdf", "io.huly.android.feature.documents.DeviceEditingTest#slashHeadingAndSelectionSurviveEncryptedReopen"),
        ):
            with self.subTest(module=module):
                cases = SUITES[module][-1]
                self.assertIn(required, cases)
                self.assertGreater(len(cases), 1)
                with self.assertRaises(ValueError):
                    verify(report(cases - {required}), cases)
                verify(report(cases), cases)

    def test_skip_assumption_error_and_failure(self):
        for code in (-4, -3, -2, -1):
            with self.subTest(code=code), self.assertRaises(ValueError):
                verify(report([CASE]).replace(event(CASE, 0), event(CASE, code)), {CASE})

    def test_crash_missing_summary_and_truncation(self):
        original = report([CASE])
        for invalid in (
            original.replace("OK (1 test)", ""),
            original.replace("INSTRUMENTATION_CODE: -1", ""),
            original.replace("stream=", "shortMsg=Process crashed."),
            original.replace("CODE: -1", "CODE: 0"),
            original + "INSTRUMENTATION_FAILED: missing runner\n",
            original.replace(event(CASE, 1), ""),
            original.replace(event(CASE, 0), ""),
        ):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                verify(invalid, {CASE})

    def test_duplicate_wrong_identity_or_count(self):
        for cases in ([OTHER, OTHER], [CASE], [CASE, "example.New#test"]):
            with self.subTest(cases=cases), self.assertRaises(ValueError):
                verify(report(cases), {CASE, OTHER})

    def test_only_one_success_summary_inside_final_result(self):
        original = report([CASE])
        result = "INSTRUMENTATION_RESULT: stream=\n"
        summary = "OK (1 test)\n"
        without = original.replace(summary, "")
        for invalid in (
            original.replace(result, ""),
            original.replace(result, result * 2),
            result + original.replace(result, ""),
            summary + without,
            without + summary,
            original.replace(summary, summary * 2),
            original.replace(summary, summary + "FAILURES!!!\n"),
            original.replace(summary, summary + "OK (2 tests)\n"),
            original.replace(summary, summary + "INSTRUMENTATION_STATUS: stream=.\n"),
        ):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                verify(invalid, {CASE})

    def test_timeout_diagnostics_only_include_known_identities_and_codes(self):
        for partial in (None, b"", event(OTHER, 1), event(CASE, "untrusted"), b"\xffpartial"):
            self.assertEqual(timeout_context(partial, {CASE}), "no named test event received")
        partial = event(OTHER, 0, 2) + event(CASE, 1, 2) + "INSTRUMENTATION_STATUS: payload=private\n"
        self.assertEqual(timeout_context(partial.encode(), {CASE, OTHER}), f"last event {CASE} (status 1)")
        self.assertEqual(timeout_context(report([CASE]), {CASE}), f"last event {CASE} (status 0)")

    def test_timeout_even_with_complete_stdout_is_a_failure_and_cleans_up(self):
        runs = []
        removed = []

        def adb(args, **kw):
            output = "1"
            if "packages" in args:
                output = "package:android"
            elif "uninstall" in args:
                removed.append(args[-1])
                output = "Success"
            elif "install" in args:
                output = "Success"
            elif "instrument" in args:
                suite = list(SUITES)[len(runs)]
                runs.append(suite)
                self.assertEqual(kw["timeout"], 600)
                output = report(SUITES[suite][-1])
                if suite == "bridge":
                    raise TimeoutExpired(args, 600, output=output.encode())
            return CompletedProcess(args, 0, output, "")

        with patch("device_checks.subprocess.run", side_effect=adb), patch(
            "device_checks.Path.is_file", return_value=True
        ), patch("builtins.print") as log, self.assertRaisesRegex(RuntimeError, "failed.*bridge"):
            run("emulator-5554")
        self.assertTrue(any("bridge failed: timed out after 600s, last event" in str(c) for c in log.call_args_list))
        self.assertEqual(runs, list(SUITES))
        self.assertEqual(len(removed), 6)

    def test_gateway_progress_requires_a_passing_case_and_one_result(self):
        progress = "INSTRUMENTATION_STATUS: payload=e30\nINSTRUMENTATION_STATUS_CODE: 2\n"
        regular = report([CASE])
        valid = regular.replace(event(CASE, 0), progress + event(CASE, 0))
        self.assertEqual(stage_result(valid, CASE), {})
        for invalid in (
            regular,
            progress + regular,
            regular + progress,
            valid.replace(progress, progress * 2),
            valid.replace(event(CASE, 0), event(CASE, -2)),
            valid.replace("payload=e30", "payload=YmFk"),
        ):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                stage_result(invalid, CASE)

    def test_refuse_physical_or_occupied_device(self):
        with patch("device_checks.subprocess.run") as command:
            with self.assertRaises(ValueError):
                run("physical")
            command.assert_not_called()
            command.side_effect = lambda args, **kw: CompletedProcess(
                args, 0, f"package:android\npackage:{APP}\n" if "packages" in args else "1\n", ""
            )
            with patch("device_checks.Path.is_file", return_value=True), self.assertRaisesRegex(
                RuntimeError, "refusing to replace"
            ):
                run("emulator-5554")
            self.assertFalse(any("install" in entry.args[0] for entry in command.call_args_list))

    def test_suite_failure_still_cleans_packages_and_runs_remaining_suites(self):
        running = []
        installed = []
        results = iter(report(suite[-1]) if name != "pdf" else "" for name, suite in SUITES.items())

        def adb(args, **kw):
            output = "1"
            if "packages" in args:
                output = "package:android"
            elif "install" in args:
                self.assertIn("--no-streaming", args)
                self.assertIn("-t", args)
                self.assertNotIn("-r", args)
                self.assertEqual(kw["timeout"], 300)
                installed.append(args[-1])
                output = "Success"
            elif "uninstall" in args:
                installed.pop()
                output = "Success"
            elif "instrument" in args:
                running.append(args[-1])
                output = next(results)
            return CompletedProcess(args, 0, output, "")

        with patch("device_checks.subprocess.run", side_effect=adb), patch(
            "device_checks.Path.is_file", return_value=True
        ), patch("builtins.print"), self.assertRaisesRegex(RuntimeError, "failed.*pdf"):
            run("emulator-5554")
        self.assertEqual(len(running), 4)
        self.assertEqual(installed, [])


if __name__ == "__main__":
    unittest.main()
