import os
import subprocess

START_OF_2000_NS = 946_684_800 * 10**9
REGULAR_FILES = {"100644", "100755"}


def time_of_content(blob):
    return START_OF_2000_NS + int(blob[:14], 16)


entries = subprocess.run(["git", "ls-files", "--stage", "-z"], check=True, capture_output=True, text=True).stdout
for entry in filter(None, entries.split("\0")):
    details, path = entry.split("\t", 1)
    mode, blob, _ = details.split(" ")
    if mode in REGULAR_FILES:
        time = time_of_content(blob)
        os.utime(path, ns=(time, time))
