import os
import re
import shutil
import subprocess
import sys

import yaml

usage = "usage: run-publish-job.py <workflow> <download> <run directory> [<input>=<value>...]"
if len(sys.argv) < 4:
    sys.exit(usage)
workflow_path, download, run_directory = sys.argv[1:4]
passed_inputs = dict(argument.split("=", 1) for argument in sys.argv[4:])

with open(workflow_path) as source:
    workflow = yaml.load(source, Loader=yaml.BaseLoader)
declared_inputs = workflow["on"]["workflow_call"]["inputs"]
job = workflow["jobs"]["publish"]
if unknown := passed_inputs.keys() - declared_inputs.keys():
    sys.exit(f"inputs the workflow does not have: {unknown}")

values = {"github.token": "token"}
for name, declaration in declared_inputs.items():
    values[f"inputs.{name}"] = passed_inputs.get(name, declaration.get("default", ""))
for step in job["steps"]:
    if "id" in step:
        values[f"steps.{step['id']}.outputs.commit"] = ""


def expand(text):
    return re.sub(r"\$\{\{ (\S+) \}\}", lambda match: values[match[1]], text)


def is_met(condition):
    for clause in condition.split(" && "):
        name, operator = re.fullmatch(r"(\S+) (==|!=) ''", clause).groups()
        if (values[name] == "") != (operator == "=="):
            return False
    return True


def read_settings(path):
    with open(path) as settings:
        return dict(line.rstrip("\n").split("=", 1) for line in settings)


def run_step(step, environment):
    output_path = os.path.join(run_directory, "output")
    open(output_path, "w").close()
    step_environment = {name: expand(value) for name, value in step.get("env", {}).items()}
    script = expand(step["run"])
    status = subprocess.run(
        ["bash", "-e", "-c", script], env={**environment, **step_environment, "GITHUB_OUTPUT": output_path}
    ).returncode
    if status != 0:
        sys.exit(status)
    for name, value in read_settings(output_path).items():
        values[f"steps.{step['id']}.outputs.{name}"] = value


github_env = os.path.join(run_directory, "env")
open(github_env, "w").close()
base_environment = {
    **os.environ,
    **{name: expand(value) for name, value in job["env"].items()},
    "GITHUB_ENV": github_env,
    "RUNNER_TEMP": run_directory,
}
for step in job["steps"]:
    if "if" in step and not is_met(step["if"]):
        continue
    environment = {**base_environment, **read_settings(github_env)}
    if "run" in step:
        run_step(step, environment)
    elif step["uses"].startswith("actions/download-artifact@"):
        shutil.copytree(download, environment["ASSETS_DIR"], dirs_exist_ok=True)
