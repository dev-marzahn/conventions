import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

import yaml

CONVENTIONS = Path(__file__).resolve().parents[2]
TOKEN = "ghs_secret"
JOB_FAILED = 10
CONTEXT = re.compile(r"\b(?:github|job|inputs|steps)\.[\w.-]+")
TOOLCHAIN = ("oven-sh/setup-bun@", "actions/setup-node@")


class Runner:
    def __init__(self, workspace, event):
        self.workspace = Path(workspace)
        self.event = event
        self.exported = {}

    def run_workflow(self, file, given):
        workflow = yaml.safe_load(file.read_text())
        (job,) = workflow["jobs"].values()
        return self.run_steps(job["steps"], inputs_of(workflow[True]["workflow_call"], given), {}, {})

    def run_steps(self, steps, inputs, env, action_env):
        done = {}
        succeeded = True
        for step in steps:
            condition = step.get("if", "")
            runs = "cancelled()" in condition or succeeded
            if not runs or (condition and not self.evaluate(condition, inputs, done)):
                outcome, outputs = "skipped", {}
            else:
                passed, outputs = self.run_step(step, inputs, done, env, action_env)
                outcome = "success" if passed else "failure"
                succeeded = succeeded and passed
            if "id" in step:
                done[step["id"]] = {"outcome": outcome, "outputs": outputs}
        return succeeded

    def run_step(self, step, inputs, done, env, action_env):
        env = env | self.fill(step.get("env", {}), inputs, done)
        given = self.fill(step.get("with", {}), inputs, done)
        uses = step.get("uses", "")
        if uses.startswith("actions/checkout@"):
            self.check_out(given)
            return True, {}
        if uses.startswith(TOOLCHAIN):
            return True, {}
        if uses:
            return self.run_action(self.workspace / uses, given, env), {}
        return self.run_script(step["run"], env | action_env)

    def run_action(self, folder, given, env):
        action = yaml.safe_load((folder / "action.yml").read_text())
        return self.run_steps(
            action["runs"]["steps"], inputs_of(action, given), env, {"GITHUB_ACTION_PATH": str(folder)}
        )

    def run_script(self, script, env):
        if "${{" in script:
            raise ValueError(f"an expression in a script: {script}")
        files = {name: Path(os.environ["RUNNER_TEMP"], name) for name in ("GITHUB_OUTPUT", "GITHUB_ENV", "GITHUB_PATH")}
        for file in files.values():
            file.write_text("")
        ran = subprocess.run(
            ["bash", "-eo", "pipefail", "-c", script],
            cwd=self.workspace,
            env=os.environ | self.exported | env | {name: str(file) for name, file in files.items()},
        )
        self.exported |= settings_in(files["GITHUB_ENV"])
        return ran.returncode == 0, settings_in(files["GITHUB_OUTPUT"])

    def check_out(self, given):
        target = self.workspace / given.get("path", ".")
        if given.get("repository"):
            for folder in given["sparse-checkout"].split():
                shutil.copytree(CONVENTIONS / folder, target / folder)
            return
        shutil.rmtree(target)
        target.mkdir()
        depth = [] if given.get("fetch-depth") == "0" else ["--depth=1"]
        sha = os.environ["GITHUB_SHA"]
        git = ["git", "-C", target]
        subprocess.run([*git, "init", "-q"], check=True)
        subprocess.run([*git, "remote", "add", "origin", self.event["repository"]["clone_url"]], check=True)
        subprocess.run([*git, "fetch", "-q", *depth, "origin", "+refs/heads/*:refs/remotes/origin/*", sha], check=True)
        subprocess.run([*git, "checkout", "-q", "--detach", sha], check=True)
        if given.get("persist-credentials") != "false":
            subprocess.run([*git, "config", "http.extraheader", f"AUTHORIZATION: {TOKEN}"], check=True)

    def fill(self, values, inputs, done):
        return {
            name: re.sub(r"\$\{\{ (.+?) \}\}", lambda found: self.look_up(found[1], inputs, done), as_text(value))
            for name, value in values.items()
        }

    def evaluate(self, condition, inputs, done):
        expression = condition.removeprefix("${{").removesuffix("}}").strip()
        expression = CONTEXT.sub(lambda found: repr(self.look_up(found[0], inputs, done)), expression)
        return eval(expression.replace("!cancelled()", "True").replace("&&", "and"), {"__builtins__": {}})

    def look_up(self, name, inputs, done):
        value = {
            "github": {"token": TOKEN, "event": self.event},
            "job": {"workflow_repository": "o/conventions", "workflow_sha": "main"},
            "inputs": inputs,
            "steps": done,
        }
        for key in name.split("."):
            value = value.get(key, "") if isinstance(value, dict) else ""
        return value


def as_text(value):
    return str(value).lower() if isinstance(value, bool) else str(value)


def settings_in(file):
    return dict(line.split("=", 1) for line in file.read_text().splitlines())


def inputs_of(callee, given):
    declared = callee["inputs"]
    if unknown := given.keys() - declared.keys():
        raise ValueError(f"no such inputs: {unknown}")
    if missing := {name for name, spec in declared.items() if spec.get("required")} - given.keys():
        raise ValueError(f"inputs missing: {missing}")
    return {name: spec.get("default", "") for name, spec in declared.items()} | given


def main():
    workflow_or_action, workspace, event, *given = sys.argv[1:]
    source = Path(workflow_or_action)
    given = dict(pair.split("=", 1) for pair in given)
    runner = Runner(workspace, json.loads(event))
    passed = runner.run_action(source, given, {}) if source.is_dir() else runner.run_workflow(source, given)
    sys.exit(0 if passed else JOB_FAILED)


main()
