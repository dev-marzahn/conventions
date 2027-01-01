import json
import os
import re
import shutil
import subprocess
import sys
import time
from pathlib import Path

import yaml

CONVENTIONS = Path(__file__).resolve().parents[3]
TOKEN = "ghs_secret"
JOB_FAILED = 10
SECONDS_BEFORE_THE_COMMANDS = 60
SECONDS_PER_CHECKOUT = 10
CONTEXT = re.compile(r"\b(?:github|jobs?|inputs|steps|needs|matrix|runner|secrets)\.[\w.-]+")
STATUS_FUNCTION = re.compile(r"\b(?:cancelled|failure)\(\)")
SIMULATED_SETUP = (
    "actions/cache@",
    "actions/setup-java@",
    "actions/setup-node@",
    "gradle/actions/setup-gradle@",
    "oven-sh/setup-bun@",
)


class Text(str):
    def __repr__(self):
        return f"Text({super().__repr__()})"

    def __ne__(self, number_or_text):
        if isinstance(number_or_text, str):
            return super().__ne__(number_or_text)
        try:
            return float(self.strip() or 0) != number_or_text
        except ValueError:
            return True


class Runner:
    def __init__(self, workspace, event, secrets=()):
        self.workspace = Path(workspace)
        self.secrets = dict(secrets)
        self.github = {"token": TOKEN, "event": event, "sha": os.environ.get("GITHUB_SHA", "")}
        self.workflow_env = {}
        self.exported = {}
        self.checked_out_at = 0.0

    def run_workflow(self, file, given):
        workflow = yaml.safe_load(file.read_text())
        call = workflow[True]["workflow_call"]
        inputs = inputs_of(call, given)
        self.workflow_env = self.fill_all(workflow.get("env", {}), {"inputs": inputs})
        jobs = {}
        for name, job in workflow["jobs"].items():
            needs = {needed: jobs[needed] for needed in as_list(job.get("needs", []))}
            jobs[name] = self.run_job(name, job, {"inputs": inputs, "needs": needs})
        for name, output in call.get("outputs", {}).items():
            print(f"output {name}={self.fill(output['value'], {'jobs': jobs})}", flush=True)
        return all(job["result"] != "failure" for job in jobs.values())

    def run_job(self, name, job, context):
        needed = all(need["result"] == "success" for need in context["needs"].values())
        if not needed or not self.evaluate(job.get("if", "True"), context):
            print(f"job {name}: skipped", flush=True)
            return {"result": "skipped", "outputs": {}}
        results = [self.run_job_once(name, job, context | {"matrix": matrix}) for matrix in self.matrix_of(job, context)]
        failed = any(result["result"] == "failure" for result in results)
        return {"result": "failure" if failed else "success", "outputs": results[-1]["outputs"]}

    def matrix_of(self, job, context):
        if "strategy" not in job:
            return [{}]
        ((axis, values),) = job["strategy"]["matrix"].items()
        if axis == "include":
            return values
        return [{axis: value} for value in self.evaluate(values, context)]

    def run_job_once(self, name, job, context):
        for folder in (self.workspace.parent, Path(os.environ["RUNNER_TEMP"])):
            shutil.rmtree(folder, ignore_errors=True)
            folder.mkdir(parents=True)
        self.workspace.mkdir(parents=True, exist_ok=True)
        self.exported = {}
        self.github |= {"job": name, "workspace": str(self.workspace)}
        self.checked_out_at = time.time() - SECONDS_BEFORE_THE_COMMANDS
        env = self.workflow_env | self.fill_all(job.get("env", {}), context)
        succeeded, steps = self.run_steps(job["steps"], context, env)
        result = "success" if succeeded else "failure"
        print(f"job {self.fill(job.get('name', name), context)}: {result}", flush=True)
        return {"result": result, "outputs": self.fill_all(job.get("outputs", {}), context | {"steps": steps})}

    def run_steps(self, steps, context, env, action_env=None):
        done = {}
        succeeded = True
        for step in steps:
            status = {"status": "success" if succeeded else "failure"}
            context = context | {"steps": done, "job": status}
            condition = str(step.get("if", "True"))
            runs = succeeded or STATUS_FUNCTION.search(condition)
            if not runs or not self.evaluate(condition, context):
                outcome, outputs = "skipped", {}
            else:
                passed, outputs = self.run_step(step, context, env, action_env or {})
                outcome = "success" if passed else "failure"
                continues = passed or self.evaluate(str(step.get("continue-on-error", False)), context)
                succeeded = succeeded and continues
            if "id" in step:
                done[step["id"]] = {"outcome": outcome, "outputs": outputs}
        return succeeded, done

    def run_step(self, step, context, env, action_env):
        env = env | self.fill_all(step.get("env", {}), context)
        given = self.fill_all(step.get("with", {}), context)
        uses = step.get("uses", "")
        if uses.startswith("actions/checkout@"):
            self.check_out(given)
            return True, {}
        if uses.startswith("actions/upload-artifact@"):
            self.upload(given)
            return True, {}
        if uses.startswith(SIMULATED_SETUP):
            print(f"set up {uses.partition('@')[0]} {json.dumps(given)}", flush=True)
            return True, {}
        if uses:
            return self.run_action(self.workspace / uses, given, env)
        folder = self.workspace / self.fill(step.get("working-directory", "."), context)
        return self.run_script(step["run"], folder, env | action_env)

    def run_action(self, folder, given, env):
        action = yaml.safe_load((folder / "action.yml").read_text())
        github = {"action_path": str(folder)}
        succeeded, steps = self.run_steps(
            action["runs"]["steps"],
            {"inputs": inputs_of(action, given), "github": github},
            env,
            {"GITHUB_ACTION_PATH": str(folder)},
        )
        outputs = {name: output["value"] for name, output in action.get("outputs", {}).items()}
        return succeeded, self.fill_all(outputs, {"steps": steps})

    def run_script(self, script, folder, env):
        if "${{" in script:
            raise ValueError(f"an expression in a script: {script}")
        files = {name: Path(os.environ["RUNNER_TEMP"], name) for name in ("GITHUB_OUTPUT", "GITHUB_ENV", "GITHUB_PATH")}
        for file in files.values():
            file.write_text("")
        ran = subprocess.run(
            ["bash", "-eo", "pipefail", "-c", script],
            cwd=folder,
            env=os.environ | self.exported | env | {name: str(file) for name, file in files.items()},
        )
        self.exported |= settings_in(files["GITHUB_ENV"])
        return ran.returncode == 0, settings_in(files["GITHUB_OUTPUT"])

    def check_out(self, given):
        target = self.workspace / given.get("path", ".")
        if given.get("repository"):
            for folder in given["sparse-checkout"].split():
                shutil.copytree(CONVENTIONS / folder, target / folder, symlinks=True)
        else:
            self.clone(target, given)
        self.checked_out_at += SECONDS_PER_CHECKOUT
        for file in target.rglob("*"):
            os.utime(file, (self.checked_out_at, self.checked_out_at), follow_symlinks=False)

    def clone(self, target, given):
        shutil.rmtree(target)
        target.mkdir()
        depth = [] if given.get("fetch-depth") == "0" else ["--depth=1"]
        sha = given.get("ref") or self.github["sha"]
        git = ["git", "-C", target]
        subprocess.run([*git, "init", "-q"], check=True)
        subprocess.run([*git, "remote", "add", "origin", self.github["event"]["repository"]["clone_url"]], check=True)
        fetch = [*git, "fetch", "-q", "--no-auto-maintenance", *depth]
        subprocess.run([*fetch, "origin", "+refs/heads/*:refs/remotes/origin/*", sha], check=True)
        subprocess.run([*git, "checkout", "-q", "--detach", sha], check=True)
        if given.get("persist-credentials") != "false":
            subprocess.run([*git, "config", "http.extraheader", f"AUTHORIZATION: {TOKEN}"], check=True)

    def upload(self, given):
        for path in given["path"].splitlines():
            folder, files = self.workspace, path
            if Path(path).is_absolute():
                folder, files = Path(path), "*"
            for file in sorted(folder.glob(files)):
                print(f"kept in {given['name']}: {file.relative_to(folder)}", flush=True)

    def fill_all(self, values, context):
        return {name: self.fill(value, context) for name, value in values.items()}

    def fill(self, value, context):
        return re.sub(
            r"\$\{\{ (.+?) \}\}", lambda found: as_text(self.evaluate(found[1], context)), as_text(value)
        )

    def evaluate(self, expression, context):
        expression = expression.removeprefix("${{").removesuffix("}}").strip()
        python = re.sub(r"!(?!=)", " not ", expression.replace("&&", " and ").replace("||", " or "))
        python = CONTEXT.sub(lambda found: literal(self.look_up(found[0], context)), python)
        functions = {
            "Text": Text,
            "cancelled": lambda: False,
            "contains": lambda text, part: part in text,
            "failure": lambda: context["job"]["status"] == "failure",
            "fromJSON": json.loads,
            "toJSON": json.dumps,
        }
        return eval(python.strip(), {"__builtins__": {}} | functions)

    def look_up(self, name, context):
        value = context | {
            "github": self.github | context.get("github", {}),
            "job": {"workflow_repository": "o/conventions", "workflow_sha": "main"} | context.get("job", {}),
            "runner": {"temp": os.environ["RUNNER_TEMP"]},
            "secrets": self.secrets,
        }
        for key in name.split("."):
            value = value.get(key, "") if isinstance(value, dict) else ""
        return value


def literal(value):
    return repr(Text(value) if isinstance(value, str) else value)


def as_text(value):
    return str(value).lower() if isinstance(value, bool) else str(value)


def as_list(value):
    return value if isinstance(value, list) else [value]


def settings(lines):
    return dict(line.split("=", 1) for line in lines)


def settings_in(file):
    return settings(file.read_text().splitlines())


def inputs_of(callee, given):
    declared = callee.get("inputs", {})
    if unknown := given.keys() - declared.keys():
        raise ValueError(f"no such inputs: {unknown}")
    if missing := {name for name, spec in declared.items() if spec.get("required")} - given.keys():
        raise ValueError(f"inputs missing: {missing}")
    return {name: spec.get("default", "") for name, spec in declared.items()} | given


def main():
    workflow_or_action, workspace, event, *given = sys.argv[1:]
    source = Path(workflow_or_action)
    secrets = settings([pair.removeprefix("secrets.") for pair in given if pair.startswith("secrets.")])
    given = settings([pair for pair in given if not pair.startswith("secrets.")])
    runner = Runner(workspace, json.loads(event), secrets)
    if source.is_dir():
        passed, _ = runner.run_action(source, given, {})
    else:
        passed = runner.run_workflow(source, given)
    sys.exit(0 if passed else JOB_FAILED)


if __name__ == "__main__":
    main()
