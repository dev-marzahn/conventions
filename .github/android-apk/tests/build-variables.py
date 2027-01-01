import sys

import yaml

workflow, build_step = sys.argv[1:]
with open(workflow) as file:
    jobs = yaml.safe_load(file)["jobs"].values()
builds = [(job, step) for job in jobs for step in job["steps"] if step.get("name") == build_step]
if not builds:
    sys.exit(f"{workflow} has no step '{build_step}'")
for job, step in builds:
    print(*job["env"], *step["env"])
