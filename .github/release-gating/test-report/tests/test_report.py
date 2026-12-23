import os
import re
import shutil
import subprocess
import sys
import tempfile
import unittest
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

    def summary(self, reports: str = "**/*.xml", run_start: float = RUN_START, outcome: str = "success") -> str:
        result = subprocess.run(
            [sys.executable, "-I", "-X", "utf8", ACTION / "report.py", "Heavy tests", outcome, reports, str(run_start)],
            cwd=self.repository, capture_output=True, encoding="utf-8", timeout=30,
        )
        self.assertEqual((result.returncode, result.stderr), (0, ""))
        self.assertNotIn("secret", result.stdout.lower())
        return result.stdout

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
        stopped = re.fullmatch(r"::stop-commands::(?P<token>[\w-]{36})\n(?P<printed>.*)::(?P=token)::\n", log, re.DOTALL)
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
