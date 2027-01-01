import os
import re
import shutil
import subprocess
import tempfile
import unittest
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from xml.sax.saxutils import quoteattr

HERE = Path(__file__).resolve().parent
ACTION = HERE.parent
RUN_START = datetime(2026, 12, 23, 20, 0, tzinfo=timezone.utc).timestamp()
GITHUB_SUMMARY_LIMIT = 1024 * 1024
COMMAND_FAILED = "The test command failed or could not start. The job's log says why."
NO_REPORT = "No test report of this run was found."
NO_FAILED_TEST = "The reports name no failed or skipped test. Reports read: 1."
NO_REPORT_PROVES_TESTS = "No test report of this run was found, so nothing shows that the tests ran."
REPORT_WITHOUT_TESTS = "A test report holds no test, so nothing shows that the tests ran."
NO_TEST_RAN = "No test ran: the test reports hold none, or only skipped ones."
UNREADABLE_REPORT = "A test report could not be read, so nothing shows that its tests ran."
FAILED_TEST_IN_PASSED_RUN = "The test command passed, but its reports hold a failed test."
STOPPED_COMMANDS = r"::stop-commands::(?P<token>[\w-]{36})\n(?P<printed>.*)::(?P=token)::\n"


@dataclass
class Report:
    exit_status: int
    summary: str
    commands: list[str]


def device_report(message: str) -> str:
    return (
        '<testsuites><testsuite><properties><property name="device" value="test(AVD) - 8.0.0"/></properties>'
        f'<testcase classname="dev.sample.Shown" name="before"><failure>{message}</failure></testcase>'
        "</testsuite></testsuites>"
    )


class TestReport(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.repository = Path(directory.name)

    def place(self, report: str, path: str, origin: str = "recorded"):
        target = self.repository / path
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy(HERE / origin / report, target)

    def write(self, path: str, content: str):
        (self.repository / path).write_text(content, encoding="utf-8")

    def report(self, reports: str, run_start: str, outcome: str, require_tests: str) -> Report:
        with tempfile.TemporaryDirectory() as directory:
            summary = Path(directory, "summary.md")
            result = subprocess.run(
                [ACTION / "report.sh", "Heavy tests", outcome, reports, run_start, require_tests],
                env=os.environ | {"GITHUB_STEP_SUMMARY": str(summary)},
                cwd=self.repository, capture_output=True, encoding="utf-8", timeout=30,
            )
            self.assertEqual(result.stderr, "")
            self.assertNotIn("secret", result.stdout.lower())
            stopped = re.fullmatch(STOPPED_COMMANDS + r"(?P<commands>.*)", result.stdout, re.DOTALL)
            self.assertIsNotNone(stopped, result.stdout)
            return Report(result.returncode, summary.read_text(encoding="utf-8"), stopped["commands"].splitlines())

    def summary(self, reports: str = "**/*.xml", run_start: float = RUN_START, outcome: str = "success") -> str:
        report = self.report(reports, str(run_start), outcome, require_tests="none")
        self.assertEqual((report.exit_status, report.commands), (0, []))
        return report.summary

    def assert_required_tests_fail(
        self, *reasons: str, run_start: float = RUN_START, outcome: str = "success", require_tests: str = "every-report"
    ) -> str:
        report = self.report("**/*.xml", str(run_start), outcome, require_tests)
        self.assertEqual((report.exit_status, report.commands), (1, [f"::error::{reason}" for reason in reasons]))
        for reason in reasons:
            self.assertIn(f"\n{reason}\n", report.summary)
        self.assertNotIn("The reports name no failed or skipped test.", report.summary)
        return report.summary

    def assert_required_tests_pass(self, outcome: str = "success", require_tests: str = "every-report") -> str:
        report = self.report("**/*.xml", str(RUN_START), outcome, require_tests)
        self.assertEqual((report.exit_status, report.commands), (0, []))
        return report.summary

    def assert_summary_matches(self, expected: str):
        self.assertEqual(self.summary().strip(), (HERE / "expected" / expected).read_text(encoding="utf-8").strip())

    def test_gradle_reports_of_every_module(self):
        self.place("gradle.xml", "app/build/test-results/test/TEST-dev.sample.TotalTest.xml")
        self.place("gradle-nested.xml", "core/cart/build/test-results/test/TEST-dev.sample.TotalTest$WithDiscount.xml")
        self.assert_summary_matches("gradle.md")

    def test_device_report_without_exception_attributes(self):
        report = "app/build/outputs/androidTest-results/connected/debug/TEST-test(AVD) - 8.0.0.xml"
        self.place("device.xml", report, origin="handwritten")
        self.assert_summary_matches("device.md")

    def test_vitest_report(self):
        self.place("vitest.xml", "junit.xml")
        self.assert_summary_matches("vitest.md")

    def test_bun_report_with_nested_suites(self):
        self.place("bun.xml", "junit.xml")
        self.assert_summary_matches("bun.md")

    def test_playwright_report(self):
        self.place("playwright.xml", "junit.xml")
        self.assert_summary_matches("playwright.md")

    def test_failure_without_class_type_or_trace_shows_its_name(self):
        self.write("junit.xml", '<testsuite><testcase name="starts"><failure message="secret"/></testcase></testsuite>')
        self.assertIn("\n- ` starts `\n", self.summary())

    def test_name_with_markup_stays_plain_text_on_one_line(self):
        name = quoteattr("a `b` ``c``\n- <img src=x> [link](https://x.test) @someone", {"\n": "&#10;"})
        self.write("junit.xml", f"<testsuite><testcase name={name}><skipped/></testcase></testsuite>")
        self.assertIn("\n- ``` a `b` ``c`` - <img src=x> [link](https://x.test) @someone ```\n", self.summary())

    def test_unreadable_reports_are_named_and_hide_no_other(self):
        self.write("a.xml", "<testsuite><testcase")
        self.write("b.xml", "")
        self.write("c.xml", "<coverage/>")
        self.place("vitest.xml", "d.xml")
        summary = self.summary()
        self.assertIn("Reports that could not be read (3)\n\n- ` a.xml `\n- ` b.xml `\n- ` c.xml `\n", summary)
        self.assertIn("### Failed tests", summary)

    def test_an_unusable_glob_is_named_and_hides_no_report(self):
        self.place("vitest.xml", "junit.xml")
        summary = self.summary(".\njunit.xml")
        self.assertIn("Report globs that could not be used (1)\n\n- ` . `\n", summary)
        self.assertIn("### Failed tests", summary)

    def test_no_report_is_said(self):
        summary = self.summary()
        self.assertIn(NO_REPORT, summary)
        self.assertNotIn(COMMAND_FAILED, summary)

    def test_failed_command_without_a_report_is_said(self):
        summary = self.summary(outcome="failure")
        self.assertIn(COMMAND_FAILED, summary)
        self.assertIn(NO_REPORT, summary)

    def test_reports_without_failed_or_skipped_tests(self):
        self.write("junit.xml", '<testsuite><testcase name="works"/></testsuite>')
        summary = self.summary()
        self.assertIn(NO_FAILED_TEST, summary)
        self.assertNotIn(COMMAND_FAILED, summary)

    def test_failed_command_is_said_when_no_report_names_a_failed_test(self):
        self.write("junit.xml", '<testsuite><testcase name="works"/></testsuite>')
        summary = self.summary(outcome="failure")
        self.assertIn(COMMAND_FAILED, summary)
        self.assertIn(NO_FAILED_TEST, summary)

    def test_failure_with_many_blank_lines_is_read_in_time(self):
        blank_lines = "\n" * 200_000
        failure = f"<failure>secret{blank_lines}no frame</failure>"
        self.write("junit.xml", f'<testsuite><testcase classname="a.B" name="c">{failure}</testcase></testsuite>')
        self.assertIn("\n- ` a.B#c `\n", self.summary())

    def test_reports_of_an_earlier_run_are_left_out(self):
        self.place("gradle.xml", "restored-from-a-cache.xml")
        self.write("without-a-timestamp.xml", '<testsuite><testcase name="old"><skipped/></testcase></testsuite>')
        os.utime(self.repository / "without-a-timestamp.xml", (RUN_START, RUN_START))
        summary = self.summary(run_start=RUN_START + 3600)
        self.assertIn("Reports left out because an earlier run wrote them: 2.", summary)
        self.assertIn(NO_REPORT, summary)
        self.assertNotIn("\n- ", summary)

    def test_globs_are_read_one_per_line_and_overlap_once(self):
        self.place("vitest.xml", "unit/junit.xml")
        self.place("bun.xml", "bunt/junit.xml")
        self.place("playwright.xml", "e2e/junit.xml")
        summary = self.summary(f"unit/*.xml\n\n./unit/junit.xml\n{self.repository}/bunt/*.xml\n")
        self.assertIn("Failed tests (4)", summary)
        self.assertNotIn("e2e/", summary)

    def test_thousands_of_failures_stay_under_the_limit(self):
        tests = "".join(
            f'<testcase classname="Größe" name="{index} {"ü" * 280}"><failure type="E"/></testcase>'
            for index in range(5000)
        )
        self.write("junit.xml", f'<testsuite>{tests}<testcase name="later"><skipped/></testcase></testsuite>')
        summary = self.summary()
        self.assertLess(len(summary.encode()), GITHUB_SUMMARY_LIMIT)
        listed = summary.count("\n- ")
        self.assertGreater(listed, 1000)
        self.assertIn("Failed tests (5000)", summary)
        self.assertIn(f"\n{5000 - listed} more left out: the summary is at GitHub's size limit.", summary)
        self.assertIn("Skipped tests (1)\n\n\n1 more left out", summary)

    def test_required_tests_fail_without_a_report(self):
        self.assert_required_tests_fail(NO_REPORT_PROVES_TESTS)

    def test_required_tests_fail_when_every_report_is_an_earlier_runs(self):
        self.place("vitest.xml", "junit.xml")
        self.assert_required_tests_fail(NO_REPORT_PROVES_TESTS, run_start=RUN_START + 3600)

    def test_required_tests_fail_on_a_report_without_tests_beside_one_with_tests(self):
        self.place("device-without-tests.xml", "app/TEST-a.xml", origin="handwritten")
        self.write("junit.xml", '<testsuite><testcase name="works"/></testsuite>')
        summary = self.assert_required_tests_fail(REPORT_WITHOUT_TESTS)
        self.assertIn("### Reports without a test (1)\n\n- ` app/TEST-a.xml `\n", summary)

    def test_a_report_without_tests_reads_as_before_when_tests_are_not_required(self):
        self.place("device-without-tests.xml", "junit.xml", origin="handwritten")
        self.assertEqual(self.summary(), f"## Heavy tests\n\n{NO_FAILED_TEST}\n\n")

    def test_required_tests_fail_on_an_unreadable_report_beside_a_readable_one(self):
        self.write("a.xml", "<testsuite><testcase")
        self.write("b.xml", '<testsuite><testcase name="works"/></testsuite>')
        self.assert_required_tests_fail(UNREADABLE_REPORT)

    def test_required_tests_fail_on_a_run_cut_off_between_tests_though_its_command_passed(self):
        self.place("device-cut-off.xml", "junit.xml", origin="handwritten")
        summary = self.assert_required_tests_fail(FAILED_TEST_IN_PASSED_RUN)
        self.assertIn("### Failed tests (1)\n\n- ` android-test#testRunFailed `\n", summary)

    def test_required_tests_add_no_error_to_a_failed_command_that_reports_its_failed_test(self):
        self.place("device.xml", "junit.xml", origin="handwritten")
        self.assertIn("### Failed tests (2)", self.assert_required_tests_pass(outcome="failure"))

    def test_required_tests_fail_for_every_reason_at_once(self):
        self.write("a.xml", "<testsuites/>")
        self.write("b.xml", "")
        self.place("device.xml", "c.xml", origin="handwritten")
        self.assert_required_tests_fail(REPORT_WITHOUT_TESTS, UNREADABLE_REPORT, FAILED_TEST_IN_PASSED_RUN)

    def test_required_tests_pass_with_passed_and_skipped_tests(self):
        self.write("junit.xml", '<testsuite><testcase name="a"/><testcase name="b"><skipped/></testcase></testsuite>')
        self.assert_required_tests_pass()

    def test_required_tests_pass_when_every_test_is_skipped(self):
        self.write("junit.xml", '<testsuite><testcase name="a"><skipped/></testcase></testsuite>')
        self.assert_required_tests_pass()

    def test_a_test_required_in_any_report_may_be_missing_in_another(self):
        self.write("a.xml", "<testsuite/>")
        self.write("b.xml", '<testsuite><testcase name="works"/></testsuite>')
        self.assertNotIn("Reports without a test", self.assert_required_tests_pass(require_tests="any-report"))

    def test_a_test_required_in_any_report_fails_when_none_ran(self):
        self.write("a.xml", "<testsuite/>")
        self.assert_required_tests_fail(NO_TEST_RAN, require_tests="any-report")
        self.write("b.xml", '<testsuite><testcase name="a"><skipped/></testcase></testsuite>')
        self.assert_required_tests_fail(NO_TEST_RAN, require_tests="any-report")

    def test_a_test_required_in_any_report_fails_without_a_report(self):
        self.assert_required_tests_fail(NO_REPORT_PROVES_TESTS, require_tests="any-report")

    def test_required_tests_fail_when_the_report_script_breaks(self):
        report = self.report("**/*.xml", "", "success", require_tests="every-report")
        self.assertEqual((report.exit_status, report.commands), (1, []))

    def test_a_test_whose_process_ended_before_it_started_is_named_by_its_own_name(self):
        self.place("device-process-ended.xml", "junit.xml", origin="handwritten")
        self.assert_summary_matches("device-process-ended.md")

    def test_a_process_ended_between_tests_is_listed_as_the_test_it_was_to_run(self):
        self.place("device-process-ended-between-tests.xml", "junit.xml", origin="handwritten")
        summary = self.assert_required_tests_fail(FAILED_TEST_IN_PASSED_RUN)
        self.assertIn("### Failed tests (1)\n\n- ` dev.sample.CheckoutDeviceTest#paysTheTotal `\n", summary)
        self.assertNotIn("testRunFailed", summary)

    def test_a_message_without_a_class_and_method_changes_no_name(self):
        for message in ("Check testCollection.txt", "Check .txt", "Check a.B#.txt", "Check #c.txt", "Check the a.B#c.txt",
                        "Check a.B#secret words.txt", "a.B#c.txt", "Check a.B#c", "Check order#2026-12-25.txt",
                        "Check invoice#4711.txt", "Check 12#34.txt", "Check 1a.B#c.txt", "Check a.1B#c.txt",
                        "Check a.B#1c.txt", "Check a.B#-c.txt", "Check a.B#4711[1].txt"):
            with self.subTest(message):
                self.write("junit.xml", device_report(message))
                self.assertIn("\n- ` dev.sample.Shown#before `\n", self.summary())

    def test_only_the_index_of_a_parameterized_test_is_printed_from_its_brackets(self):
        for method, listed in (("c[12]", "c[12]"), ("c[the secret words of a user]", "c"), ("c[1: secret]", "c"),
                               ("c[secret]", "c"), ("c[]", "c")):
            with self.subTest(method):
                self.write("junit.xml", device_report(f"Check a.B#{method}.txt for details"))
                self.assertIn(f"### Failed tests (1)\n\n- ` a.B#{listed} `\n", self.summary())

    def test_only_a_device_report_names_the_test_of_an_ended_process(self):
        failure = "<failure>Check a.B#c.txt</failure>"
        self.write("junit.xml", f'<testsuite><testcase classname="d.E" name="f">{failure}</testcase></testsuite>')
        self.assertIn("\n- ` d.E#f `\n", self.summary())


class ToSummaryAndLog(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.summary = Path(directory.name, "summary.md")
        self.summary.write_text("## An earlier step\n", encoding="utf-8")

    def log_of(self, script: str, exit_status: int = 0) -> str:
        result = subprocess.run(
            [ACTION / "to-summary-and-log.sh", "bash", "-c", script],
            env=os.environ | {"GITHUB_STEP_SUMMARY": str(self.summary)},
            capture_output=True, encoding="utf-8", timeout=30,
        )
        self.assertEqual((result.returncode, result.stderr), (exit_status, ""))
        return result.stdout

    def printed_while_commands_are_stopped(self, log: str) -> str:
        stopped = re.fullmatch(STOPPED_COMMANDS, log, re.DOTALL)
        self.assertIsNotNone(stopped, log)
        return stopped["printed"]

    def test_the_log_shows_what_is_added_to_the_summary_and_runs_no_command_in_it(self):
        report = "## Heavy tests\n::error::planted\n- ` ##[error]planted `\n"
        log = self.log_of(f"printf %s '{report}'")
        self.assertEqual(self.printed_while_commands_are_stopped(log), report)
        self.assertEqual(self.summary.read_text(encoding="utf-8"), f"## An earlier step\n{report}")

    def test_a_report_cannot_know_the_token_that_resumes_commands(self):
        self.assertNotEqual(self.log_of("true"), self.log_of("true"))

    def test_a_failing_report_keeps_what_it_wrote_and_its_error_runs_no_command(self):
        log = self.log_of("echo '## Heavy tests'; echo '::error::planted' >&2; exit 3", exit_status=3)
        printed = self.printed_while_commands_are_stopped(log)
        self.assertCountEqual(printed.splitlines(), ["## Heavy tests", "::error::planted"])
        self.assertEqual(self.summary.read_text(encoding="utf-8"), "## An earlier step\n## Heavy tests\n")


unittest.main()
