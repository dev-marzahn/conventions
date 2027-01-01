import os
import re
import runpy
import sys
import tempfile
from pathlib import Path
from types import SimpleNamespace

import yaml

ROOT = Path(__file__).resolve().parents[2]
CALL = re.compile(r"dev-marzahn/conventions/\.github/workflows/((?:(?:kotlin-)?android-apk|npm-publish)\.yml)@")
YAML_BLOCK = re.compile(r"^( *)```yaml\n(.*?)^\1```$", re.MULTILINE | re.DOTALL)
EXPRESSION = re.compile(r"\$\{\{ (.*?) \}\}")
TRIGGERS_OF_A_LONE_JOB = {"workflow_dispatch": ""}
COMMIT = "0123456789abcdef0123456789abcdef01234567"
VALUES_IN_CALLER = {
    "github.ref_name": "1.2.3",
    "needs.version.outputs.version": "1.2.3+5.abcdef0",
    "needs.check.outputs.version": "1.2.3",
    "needs.check.outputs.commit": COMMIT,
    "needs.package.outputs.version": "1.2.3",
}

run_steps = SimpleNamespace(**runpy.run_path(str(ROOT / ".github/command-setup/tests/run-steps.py")))


def environment_of(workflow_name, given, event):
    workflow = yaml.safe_load((ROOT / ".github/workflows" / workflow_name).read_text())
    inputs = run_steps.inputs_of(workflow[True]["workflow_call"], given)
    [job] = [job for job in workflow["jobs"].values() if "environment" in job]
    with tempfile.TemporaryDirectory() as temp:
        os.environ |= {
            "GITHUB_EVENT_NAME": event,
            "GITHUB_REPOSITORY": "o/app",
            "GITHUB_SHA": COMMIT,
            "RUNNER_TEMP": temp,
        }
        runner = run_steps.Runner(Path(temp, "runner/repo"), {})
        needs = {
            needed: runner.run_job(needed, workflow["jobs"][needed], {"inputs": inputs, "needs": {}})
            for needed in run_steps.as_list(job.get("needs", []))
        }
    if any(need["result"] != "success" for need in needs.values()):
        sys.exit(f"{workflow_name} fails before the job that uses the environment")
    return runner.fill(job["environment"], {"inputs": inputs, "needs": needs})


def fill_in(value):
    return EXPRESSION.sub(lambda found: VALUES_IN_CALLER[found[1]], value)


def kind_of(channel, triggers):
    if channel != "release":
        return channel
    return "pushed tag" if "push" in triggers else "promotion"


def calls_in(example):
    triggers = example.get("on", TRIGGERS_OF_A_LONE_JOB)
    for job in example["jobs"].values():
        if call := CALL.match(job.get("uses", "")):
            given = {name: fill_in(value) for name, value in job["with"].items()}
            environment = environment_of(call[1], given, next(iter(triggers)))
            yield f"{call[1]}, {kind_of(given['channel'], triggers)}: {environment}"


def examples_in(path):
    text = path.read_text()
    blocks = [body for _, body in YAML_BLOCK.findall(text)] if path.suffix == ".md" else [text]
    examples = [block for block in blocks if CALL.search(block)]
    in_examples = sum(len(CALL.findall(example)) for example in examples)
    if in_examples != len(CALL.findall(text)):
        sys.exit(f"{path} calls an APK workflow or npm-publish.yml outside a yaml code block")
    return examples


with os.fdopen(os.dup(sys.stdout.fileno()), "w") as answer:
    os.dup2(sys.stderr.fileno(), sys.stdout.fileno())
    environments = {
        environment
        for path in sys.argv[1:]
        for example in examples_in(Path(path))
        for environment in calls_in(yaml.load(example, yaml.BaseLoader))
    }
    print(*sorted(environments), sep="\n", file=answer)
