import re
import sys

import yaml

SECRETS = re.compile(r"(?<![\w.-])secrets\b", re.IGNORECASE)
PRESENCE = re.compile(r"secrets\.(\w+) != 0 \|\| contains\(secrets\.\1, '0'\)")


def expressions(content, key=None):
    if isinstance(content, dict):
        for child_key, child in content.items():
            yield from expressions(child, child_key)
    elif isinstance(content, list):
        for child in content:
            yield from expressions(child)
    elif key == "if":
        yield str(content)
    else:
        yield from re.findall(r"\$\{\{\s*(.*?)\s*\}\}", str(content), re.DOTALL)


def places(workflow):
    yield "outside the jobs", {key: value for key, value in workflow.items() if key != "jobs"}
    for job_name, job in workflow["jobs"].items():
        yield f"{job_name}, outside its steps", {key: value for key, value in job.items() if key != "steps"}
        for number, step in enumerate(job["steps"], start=1):
            yield f"{job_name}, {step.get('name') or step.get('uses') or f'step {number}'}", step


with open(sys.argv[1]) as file:
    parsed = yaml.safe_load(file)
for place, content in places(parsed):
    for expression in expressions(content):
        if SECRETS.search(expression) and not PRESENCE.fullmatch(expression):
            print(f"{place}: {expression}")
