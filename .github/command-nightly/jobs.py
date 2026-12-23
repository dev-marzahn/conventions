import json
import re
import sys

TIME_LIMIT = 45
LONGEST_TIME_LIMIT = 300
NOT_IN_AN_ARTIFACT_NAME = re.compile(r'[":<>|*?\\/\x00-\x1f]')
VARIABLE_NAME = re.compile(r"[A-Za-z_]\w*", re.ASCII)


def is_text(value) -> bool:
    return isinstance(value, str) and bool(value.strip())


def is_name(value) -> bool:
    return is_text(value) and not NOT_IN_AN_ARTIFACT_NAME.search(value)


def is_list_of_texts(value) -> bool:
    return isinstance(value, list) and all(map(is_text, value))


def is_time_limit(value) -> bool:
    return type(value) is int and 1 <= value <= LONGEST_TIME_LIMIT


def is_environment(value) -> bool:
    return isinstance(value, dict) and all(
        VARIABLE_NAME.fullmatch(name) and isinstance(setting, str) for name, setting in value.items()
    )


REQUIRED = {
    "name": (is_name, 'a text on one line without any of " : < > | * ? \\ /'),
    "run": (is_text, "a command"),
}
OPTIONAL = {
    "system-packages": (is_list_of_texts, "a list of package names"),
    "env": (is_environment, "an object of variable names with texts as values"),
    "timeout-minutes": (is_time_limit, f"a whole number from 1 to {LONGEST_TIME_LIMIT}"),
    "junit": (is_list_of_texts, "a list of globs"),
    "failure-artifacts": (is_list_of_texts, "a list of paths"),
}
KEYS = REQUIRED | OPTIONAL


def name_of(job) -> str | None:
    name = job.get("name") if isinstance(job, dict) else None
    return name if is_text(name) else None


def label(position: int, job) -> str:
    name = name_of(job)
    return f"Job {position} ({json.dumps(name)})" if name else f"Job {position}"


def mistakes_in_job(job) -> list[str]:
    if not isinstance(job, dict):
        return ["is no object"]
    missing = [f"has no {key}" for key in REQUIRED if key not in job]
    unknown = [f"has the unknown key {json.dumps(key)}" for key in job if key not in KEYS]
    wrong = [
        f"has a wrong {key}: it has to be {expected}"
        for key, (is_right, expected) in KEYS.items()
        if key in job and not is_right(job[key])
    ]
    return missing + unknown + wrong


def mistakes_in(jobs) -> list[str]:
    if not isinstance(jobs, list):
        return ["The jobs are no JSON list"]
    if not jobs:
        return ["The list of jobs is empty"]
    mistakes = []
    names = set()
    for position, job in enumerate(jobs, start=1):
        mistakes += [f"{label(position, job)} {mistake}" for mistake in mistakes_in_job(job)]
        if name := name_of(job):
            if name in names:
                mistakes.append(f"{label(position, job)} has the name of an earlier job")
            names.add(name)
    return mistakes


def with_defaults(job: dict) -> dict:
    return {
        "name": job["name"],
        "command": {"run": job["run"], "env": job.get("env", {})},
        "timeout-minutes": job.get("timeout-minutes", TIME_LIMIT),
        "system-packages": " ".join(job.get("system-packages", [])),
        "junit": "\n".join(job.get("junit", [])),
        "failure-artifacts": "\n".join(job.get("failure-artifacts", [])),
    }


def main() -> None:
    try:
        jobs = json.load(sys.stdin)
    except ValueError as error:
        sys.exit(f"::error::The jobs are no JSON list: {error}")
    if mistakes := mistakes_in(jobs):
        sys.exit("\n".join(f"::error::{mistake}" for mistake in mistakes))
    print(json.dumps([with_defaults(job) for job in jobs]))


main()
