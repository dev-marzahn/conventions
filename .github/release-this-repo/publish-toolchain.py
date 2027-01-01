#!/usr/bin/env python3
import argparse
import subprocess
import sys
import threading
from functools import partial
from http import HTTPStatus
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

TARGET = """\
repositories:
  - id: release
    url: http://127.0.0.1:{port}
    resolve: false
    publish: true

settings:
  publishing:
    version: {version}
"""


class MavenFolder(SimpleHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def do_PUT(self):
        file = Path(self.translate_path(self.path))
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_bytes(self.rfile.read(int(self.headers["Content-Length"])))
        self.send_response(HTTPStatus.CREATED)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def log_message(self, *arguments):
        pass


def main():
    parser = argparse.ArgumentParser(
        description="Publishes a project on the Kotlin Toolchain into the folder of a Maven repository. Its publish "
        "command only uploads over HTTP, so a server on this machine writes what it uploads to the folder."
    )
    parser.add_argument("project", type=Path, help="the folder with the kotlin script")
    parser.add_argument("maven", type=Path, help="the folder of the Maven repository")
    parser.add_argument("version", help="the version to publish")
    parser.add_argument("modules", nargs="+", metavar="module", help="a module to publish, without those it depends on")
    arguments = parser.parse_args()

    with ThreadingHTTPServer(("127.0.0.1", 0), partial(MavenFolder, directory=arguments.maven)) as server:
        threading.Thread(target=server.serve_forever, daemon=True).start()
        target = TARGET.format(port=server.server_port, version=arguments.version)
        (arguments.project / "publishing-target.module-template.yaml").write_text(target)
        modules = [f"--module={module}" for module in arguments.modules]
        publish = ["./kotlin", "publish", "--non-transitive", *modules, "release"]
        status = subprocess.run(publish, cwd=arguments.project).returncode
        server.shutdown()
    sys.exit(status)


main()
