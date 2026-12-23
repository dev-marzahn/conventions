import json
import os

RUNNER_FILES = ("GITHUB_ENV", "GITHUB_PATH", "GITHUB_STEP_SUMMARY")

command = json.loads(os.environ.pop("COMMAND"))
environment = os.environ | command["env"] | dict.fromkeys(RUNNER_FILES, os.devnull)
os.execvpe("bash", ["bash", "-eo", "pipefail", "-c", command["run"]], environment)
