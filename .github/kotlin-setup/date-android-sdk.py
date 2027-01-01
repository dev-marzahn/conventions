import os
import sys
from hashlib import sha256
from pathlib import Path

FILES_A_BUILD_READS = {"platforms": "*.jar", "build-tools": "**/*"}


def time_of_revision(properties):
    return int(sha256(properties.read_bytes()).hexdigest()[:14], 16)


sdk = Path(sys.argv[1])
for kind, files in FILES_A_BUILD_READS.items():
    for properties in sdk.glob(f"{kind}/*/source.properties"):
        time = time_of_revision(properties)
        for file in properties.parent.glob(files):
            os.utime(file, ns=(time, time))
