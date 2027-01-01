#!/usr/bin/env python3
import os
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def leads_to_a_file_of_the_repo(link):
    return link.exists() and link.resolve().is_relative_to(ROOT)


links = sorted(path for path in ROOT.rglob("*") if path.is_symlink())
broken = [link for link in links if not leads_to_a_file_of_the_repo(link)]
for link in broken:
    path = link.relative_to(ROOT)
    print(
        f"::error file={path}::{path} links to {os.readlink(link)}, which is not in the repo. "
        "GitHub can't unpack the repo for a job that uses one of its actions."
    )
print(f"{len(links)} links, {len(broken)} broken")
sys.exit(1 if broken else 0)
