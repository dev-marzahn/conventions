import re
import sys
from collections.abc import Iterator
from dataclasses import dataclass, field
from datetime import datetime, timezone
from enum import Enum
from pathlib import Path
from xml.etree import ElementTree
from xml.etree.ElementTree import Element

SUMMARY_BYTES = 1_000_000
NAME_CHARACTERS = 300

EXCEPTION_ATTRIBUTE = re.compile(r"[\w$.]+")
EXCEPTION_IN_TRACE = re.compile(r"(?:[a-z_]\w*\.)+[A-Z][\w$]*|\w*(?:Error|Exception)")
CLASS_SEGMENT = r"(?!\d)[\w$]+"
METHOD = r"(?![\d-])[\w$-]+"
TEST_OF_ENDED_PROCESS = re.compile(
    rf"\bCheck (?P<test>{CLASS_SEGMENT}(?:\.{CLASS_SEGMENT})*#{METHOD}(?:\[\d+\])?)(?:\[[^\]\n]*\])?\.txt\b"
)

NO_REPORT = "No test report of this run was found, so nothing shows that the tests ran."
REPORT_WITHOUT_TESTS = "A test report holds no test, so nothing shows that the tests ran."
NO_TEST_RAN = "No test ran: the test reports hold none, or only skipped ones."
UNREADABLE_REPORT = "A test report could not be read, so nothing shows that its tests ran."
FAILED_TEST_IN_PASSED_RUN = "The test command passed, but its reports hold a failed test."


class TestsRequired(Enum):
    NOWHERE = "none"
    IN_ANY_REPORT = "any-report"
    IN_EVERY_REPORT = "every-report"


@dataclass
class Outcomes:
    passed: int = 0
    failed: list[str] = field(default_factory=list)
    skipped: list[str] = field(default_factory=list)
    unreadable: list[str] = field(default_factory=list)
    without_tests: list[str] = field(default_factory=list)
    read: int = 0
    from_earlier_runs: int = 0

    @property
    def no_report_found(self) -> bool:
        return not self.read and not self.unreadable

    @property
    def no_test_ran(self) -> bool:
        return not self.passed and not self.failed


def as_code(text: str) -> str:
    plain = " ".join("".join(char if char.isprintable() else " " for char in text).split())
    if len(plain) > NAME_CHARACTERS:
        plain = plain[:NAME_CHARACTERS] + "…"
    longest_backticks = max(map(len, re.findall("`+", plain)), default=0)
    fence = "`" * (longest_backticks + 1)
    return f"{fence} {plain} {fence}"


def test_name(test: Element) -> str:
    parts = [test.get("classname"), test.get("name")]
    return as_code("#".join(part for part in parts if part) or "unnamed test")


def exception_type(failure: Element) -> str | None:
    attribute = failure.get("type", "")
    if EXCEPTION_ATTRIBUTE.fullmatch(attribute):
        return attribute
    before_colon = (failure.text or "").strip().partition("\n")[0].partition(":")[0].strip()
    return before_colon if EXCEPTION_IN_TRACE.fullmatch(before_colon) else None


def source_line(test: Element, failure: Element) -> str | None:
    owners = "|".join(re.escape(owner) for owner in (test.get("classname"), test.get("file")) if owner)
    if not owners:
        return None
    jvm_frame = rf"at (?:\S*/)?(?:{owners})(?:\$[^.(]+)?\..*\((?P<jvm>[\w$-]+\.\w+:\d+)\)$"
    script_frame = rf"(?:at|❯) (?:.*[\s/(])?(?P<file>{owners}):(?P<line>\d+)"
    frame = re.search(rf"^[ \t]*(?:{jvm_frame}|{script_frame})", failure.text or "", re.MULTILINE)
    if not frame:
        return None
    return frame["jvm"] or f"{Path(frame['file']).name}:{frame['line']}"


def describe_failure(test: Element, failure: Element) -> str:
    details = [as_code(detail) for detail in (exception_type(failure), source_line(test, failure)) if detail]
    return ": ".join([test_name(test), " at ".join(details)]) if details else test_name(test)


def ran_on_a_device(root: Element) -> bool:
    return root.find(".//property[@name='device']") is not None


def test_of_ended_process(failure: Element) -> str | None:
    named = TEST_OF_ENDED_PROCESS.search(failure.text or "")
    return as_code(named["test"]) if named else None


def started_at(report: Path, root: Element) -> float:
    timestamps = [suite.get("timestamp") for suite in root.iter("testsuite")]
    try:
        starts = [datetime.fromisoformat(stamp.replace("Z", "+00:00")) for stamp in timestamps if stamp]
    except ValueError:
        starts = []
    if not starts:
        return report.stat().st_mtime
    return max((start if start.tzinfo else start.replace(tzinfo=timezone.utc)).timestamp() for start in starts)


def parse(report: Path) -> Element:
    root = ElementTree.parse(report).getroot()
    if root.tag not in ("testsuites", "testsuite"):
        raise ValueError(f"{report} is not a JUnit report")
    return root


def read_reports(reports: list[Path], run_start: float) -> Outcomes:
    outcomes = Outcomes()
    for report in reports:
        try:
            root = parse(report)
        except (ElementTree.ParseError, OSError, LookupError, ValueError):
            outcomes.unreadable.append(as_code(str(report)))
            continue
        if started_at(report, root) < run_start:
            outcomes.from_earlier_runs += 1
            continue
        outcomes.read += 1
        tests = list(root.iter("testcase"))
        if not tests:
            outcomes.without_tests.append(as_code(str(report)))
        on_device = ran_on_a_device(root)
        for test in tests:
            failure = next((child for child in test if child.tag in ("failure", "error")), None)
            if failure is not None:
                ended = test_of_ended_process(failure) if on_device else None
                outcomes.failed.append(ended or describe_failure(test, failure))
            elif test.find("skipped") is not None:
                outcomes.skipped.append(test_name(test))
            else:
                outcomes.passed += 1
    return outcomes


def files_matching(glob: str) -> set[Path]:
    pattern = Path(glob)
    matches = Path(pattern.anchor).glob(str(pattern.relative_to(pattern.anchor)))
    return {match for match in matches if match.is_file()}


def find_reports(globs: list[str]) -> tuple[list[Path], list[str]]:
    reports: set[Path] = set()
    unusable_globs = []
    for glob in globs:
        try:
            reports |= files_matching(glob)
        except (ValueError, IndexError):
            unusable_globs.append(as_code(glob))
    return sorted(reports), unusable_globs


def list_within_limit(sections: dict[str, list[str]]) -> Iterator[str]:
    room = SUMMARY_BYTES
    for heading, entries in sections.items():
        if not entries:
            continue
        yield f"### {heading} ({len(entries)})\n"
        shown = 0
        for entry in entries:
            line = f"- {entry}"
            room -= len(line.encode()) + 1
            if room < 0:
                break
            yield line
            shown += 1
        if shown < len(entries):
            yield f"\n{len(entries) - shown} more left out: the summary is at GitHub's size limit."
        yield ""


def gaps_in_proof(tests_required: TestsRequired, command_outcome: str, outcomes: Outcomes) -> Iterator[str]:
    if tests_required is TestsRequired.NOWHERE:
        return
    if outcomes.no_report_found:
        yield NO_REPORT
    if tests_required is TestsRequired.IN_EVERY_REPORT and outcomes.without_tests:
        yield REPORT_WITHOUT_TESTS
    if tests_required is TestsRequired.IN_ANY_REPORT and outcomes.read and outcomes.no_test_ran:
        yield NO_TEST_RAN
    if outcomes.unreadable:
        yield UNREADABLE_REPORT
    if outcomes.failed and command_outcome == "success":
        yield FAILED_TEST_IN_PASSED_RUN


def remarks_on_earlier_runs(outcomes: Outcomes) -> Iterator[str]:
    if outcomes.from_earlier_runs:
        yield f"Reports left out because an earlier run wrote them: {outcomes.from_earlier_runs}."


def remarks_without_gaps(outcomes: Outcomes) -> Iterator[str]:
    if outcomes.read and not outcomes.failed and not outcomes.skipped:
        yield f"The reports name no failed or skipped test. Reports read: {outcomes.read}."
    if outcomes.no_report_found:
        yield "No test report of this run was found."


def summarize(
    title: str, command_outcome: str, gaps: list[str], sections: dict[str, list[str]], remarks: list[str]
) -> Iterator[str]:
    yield f"## {title}\n"
    if command_outcome == "failure":
        yield "The test command failed or could not start. The job's log says why.\n"
    for gap in gaps:
        yield f"{gap}\n"
    yield from list_within_limit(sections)
    for remark in remarks:
        yield f"{remark}\n"


def main() -> None:
    title, command_outcome, globs, run_start, require_tests, errors = sys.argv[1:]
    tests_required = TestsRequired(require_tests)
    reports, unusable_globs = find_reports([line.strip() for line in globs.splitlines() if line.strip()])
    outcomes = read_reports(reports, float(run_start))
    gaps = list(gaps_in_proof(tests_required, command_outcome, outcomes))
    sections = {
        "Report globs that could not be used": unusable_globs,
        "Reports that could not be read": outcomes.unreadable,
        "Reports without a test": outcomes.without_tests if tests_required is TestsRequired.IN_EVERY_REPORT else [],
        "Failed tests": outcomes.failed,
        "Skipped tests": outcomes.skipped,
    }
    remarks = [*remarks_on_earlier_runs(outcomes), *([] if gaps else remarks_without_gaps(outcomes))]
    print("\n".join(summarize(title, command_outcome, gaps, sections, remarks)))
    Path(errors).write_text("".join(f"::error::{gap}\n" for gap in gaps), encoding="utf-8")


main()
