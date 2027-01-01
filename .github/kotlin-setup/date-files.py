import os
import subprocess
import sys
from hashlib import sha256
from pathlib import Path

START_OF_2000_NS = 946_684_800 * 10**9
REGULAR_FILES = {"100644", "100755"}
LINK = "120000"
SDK_FILES_A_BUILD_READS = {"platforms": "*.jar", "build-tools": "**/*"}


def sources_with_digest_of_content(repository):
    list_files = ["git", "-C", repository, "ls-files", "--stage", "-z"]
    entries = subprocess.run(list_files, check=True, capture_output=True, text=True).stdout
    digests = {}
    links = []
    for entry in filter(None, entries.split("\0")):
        details, path = entry.split("\t", 1)
        mode, blob, _ = details.split(" ")
        if mode in REGULAR_FILES:
            digests[repository / path] = blob
        elif mode == LINK:
            links.append(repository / path)
    links_to_files = {link: digests[link.resolve()] for link in links if link.resolve() in digests}
    return (digests | links_to_files).items()


def sdk_files_with_digest_of_revision(sdk):
    for kind, files in SDK_FILES_A_BUILD_READS.items():
        for properties in sdk.glob(f"{kind}/*/source.properties"):
            revision = sha256(properties.read_bytes()).hexdigest()
            for file in properties.parent.glob(files):
                yield file, revision


def date(file, digest):
    time = START_OF_2000_NS + int(digest[:14], 16)
    os.utime(file, ns=(time, time), follow_symlinks=False)


FILES_WITH_DIGEST = {"sources": sources_with_digest_of_content, "android-sdk": sdk_files_with_digest_of_revision}

kind, folder = sys.argv[1:]
for file, digest in FILES_WITH_DIGEST[kind](Path(folder).resolve()):
    date(file, digest)
