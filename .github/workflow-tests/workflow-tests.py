#!/usr/bin/env python3
import argparse
import json
import os
import shutil
import subprocess
import sys
import tempfile
import time
from dataclasses import dataclass
from pathlib import Path, PurePosixPath

ROOT = Path(__file__).resolve().parents[2]
TABLE = Path(__file__).with_name("tests.json")
CONCERNS_EVERY_TEST = [".github/workflow-tests", ".github/workflows/workflow-tests.yml"]
NAMED_LIKE_A_TEST = [
    ":(glob).github/**/test*.sh",
    ":(glob).github/**/test*.py",
    ":(glob).github/**/*[-_]test.sh",
    ":(glob).github/**/*[-_]test.py",
    ":(glob).github/**/*.test.mjs",
]


@dataclass(frozen=True)
class WorkflowTest:
    job: str
    script: str
    reads: tuple[str, ...]
    runs: tuple[str, ...]

    @property
    def files(self):
        return [str(PurePosixPath(self.script).parent), *self.reads]


def read_table():
    table = json.loads(TABLE.read_text())
    tests = [
        WorkflowTest(job, test["script"], tuple(test.get("reads", [])), tuple(test.get("runs", [])))
        for job, tests_of_job in table["jobs"].items()
        for test in tests_of_job
    ]
    return tests, table["startedByHand"]


def git_paths(*arguments):
    listed = subprocess.run(["git", "-C", ROOT, *arguments], check=True, stdout=subprocess.PIPE, text=True).stdout
    return [path for path in listed.split("\0") if path]


def files_in_checkout(*options_and_paths):
    return git_paths("ls-files", "-z", "--cached", "--others", "--exclude-standard", *options_and_paths)


def refuse_unknown_tests(tests, started_by_hand):
    known = [*started_by_hand, *(path for test in tests for path in (test.script, *test.runs))]
    unknown = sorted(set(files_in_checkout("--", *NAMED_LIKE_A_TEST)) - set(files_in_checkout("--", *known)))
    if unknown:
        for path in unknown:
            print(
                f"::error file={path}::{path} is not in {TABLE.relative_to(ROOT)}, so no run would include it.",
                file=sys.stderr,
            )
        sys.exit(1)


def changed_since(base, paths):
    return bool(git_paths("diff", "-z", "--name-only", "--no-renames", base, "HEAD", "--", *paths))


def pick(tests, base):
    if base is None or changed_since(base, CONCERNS_EVERY_TEST):
        return tests
    return [test for test in tests if changed_since(base, test.files)]


def print_jobs(tests):
    jobs = {}
    for test in tests:
        jobs.setdefault(test.job, []).append(test.script)
    print(json.dumps([{"name": name, "scripts": " ".join(scripts)} for name, scripts in jobs.items()]))


def copy_files_of(test, target):
    for path in files_in_checkout("--error-unmatch", "--", *test.files):
        source = ROOT / path
        if os.path.lexists(source):
            (target / path).parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(source, target / path, follow_symlinks=False)


def passes(test):
    print(f"== {test.script}", flush=True)
    with tempfile.TemporaryDirectory() as folder:
        checkout = Path(folder).resolve()
        copy_files_of(test, checkout)
        started = time.monotonic()
        status = subprocess.run([checkout / test.script], cwd=checkout).returncode
    print(f"== {test.script} ended with {status} after {time.monotonic() - started:.0f} s", flush=True)
    return status == 0


def run(tests):
    failed = [test.script for test in tests if not passes(test)]
    for script in failed:
        print(f"::error file={script}::{script} failed.")
    sys.exit(1 if failed else 0)


def main():
    parser = argparse.ArgumentParser(description="Picks and runs the tests of the workflows and their scripts.")
    commands = parser.add_subparsers(dest="command", required=True)
    picking = commands.add_parser("pick", help="print the jobs to run, as JSON")
    picking.add_argument("--changed-since", metavar="COMMIT", help="leave out the tests that HEAD does not affect")
    running = commands.add_parser("run", help="run tests, each in a copy of only the files it lists")
    running.add_argument("scripts", nargs="+", metavar="script")
    arguments = parser.parse_args()

    tests, started_by_hand = read_table()
    if arguments.command == "pick":
        refuse_unknown_tests(tests, started_by_hand)
        print_jobs(pick(tests, arguments.changed_since))
        return
    by_script = {test.script: test for test in tests}
    if unlisted := [script for script in arguments.scripts if script not in by_script]:
        parser.error(f"not in {TABLE.relative_to(ROOT)}: {' '.join(unlisted)}")
    run([by_script[script] for script in arguments.scripts])


main()
