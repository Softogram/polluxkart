#!/usr/bin/env python3
"""What make up, make down, make db-reset, make admin and make pincodes do.

They are docker compose with a name and ports for this working copy, so that
two copies of the repository never share a database.
"""

from __future__ import annotations

import os
import re
import subprocess
import sys
import zlib
from pathlib import Path

HERE = Path(__file__).resolve().parent


def settings(root: Path, environ) -> dict:
    """The environment for docker compose. What a person has set themselves wins."""
    ours = {
        "COMPOSE_PROJECT_NAME": "polluxkart",
        "POLLUXKART_PORT": "8000",
        "POLLUXKART_HTTPS_PORT": "8443",
        "POLLUXKART_DB_PORT": "5433",
        "POLLUXKART_MAIL_PORT": "8025",
        "POLLUXKART_SMTP_PORT": "1025",
        "POLLUXKART_GOOGLE_PORT": "8090",
        "POLLUXKART_RAZORPAY_PORT": "8070",
        "POLLUXKART_RAZORPAY_HTTPS_PORT": "8444",
    }
    # In a git worktree, .git is a file. Its name gives the same ports every time.
    if (root / ".git").is_file():
        name = re.sub(r"[^a-z0-9_-]", "-", root.name.lower())
        number = zlib.crc32(name.encode()) % 1000
        ours = {
            "COMPOSE_PROJECT_NAME": "polluxkart-" + name,
            "POLLUXKART_PORT": str(18000 + number),
            "POLLUXKART_HTTPS_PORT": str(17000 + number),
            "POLLUXKART_DB_PORT": str(28000 + number),
            "POLLUXKART_MAIL_PORT": str(19000 + number),
            "POLLUXKART_SMTP_PORT": str(29000 + number),
            "POLLUXKART_GOOGLE_PORT": str(16000 + number),
            "POLLUXKART_RAZORPAY_PORT": str(15000 + number),
            "POLLUXKART_RAZORPAY_HTTPS_PORT": str(14000 + number),
        }
    return {**ours, **environ}


def main(argv, root=HERE.parents[1], environ=os.environ, run=subprocess.run) -> int:
    environment = settings(root, environ)

    def compose(*arguments: str, stdin=None) -> int:
        command = ["docker", "compose", "--file", str(HERE / "compose.yml"), *arguments]
        if stdin is None:
            return run(command, env=environment).returncode
        return run(command, env=environment, stdin=stdin).returncode

    def up() -> int:
        if compose("up", "--build", "--wait") != 0:
            sys.stderr.write(
                "\nThe shop did not start, and Docker's last line says which part or port it was."
                "\nTo read what a part wrote, here the API:"
                "\n  docker compose -p %s -f infra/compose/compose.yml logs api\n"
                % environment["COMPOSE_PROJECT_NAME"]
            )
            return 1
        print("\nThe shop:     http://localhost:%s" % environment["POLLUXKART_PORT"])
        print("For Safari:   https://localhost:%s" % environment["POLLUXKART_HTTPS_PORT"])
        print("Its emails:   http://localhost:%s" % environment["POLLUXKART_MAIL_PORT"])
        print(
            "Razorpay:     http://localhost:%s, and https://localhost:%s for browsers, a stand-in"
            % (environment["POLLUXKART_RAZORPAY_PORT"], environment["POLLUXKART_RAZORPAY_HTTPS_PORT"])
        )
        print("The database: localhost:%s" % environment["POLLUXKART_DB_PORT"])
        return 0

    def down() -> int:
        return compose("down")

    def db_reset() -> int:
        # Docker can be told to work on a server. Nothing there is made-up data.
        asked = ["docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}"]
        host = run(asked, env=environment, capture_output=True, text=True).stdout.strip()
        if not host.startswith(("unix://", "npipe://")):
            sys.stderr.write("Docker works on another computer (%s), so nothing was deleted.\n" % host)
            return 1
        return compose("down", "--volumes") or up()

    def admin() -> int:
        email = argv[1] if len(argv) == 2 else ""
        if not email:
            sys.stderr.write("Say who, for example: make admin EMAIL=priya@example.com\n")
            return 2
        # A second copy of the API next to the one that runs, as on a server.
        return compose("run", "--rm", "--no-deps", "--no-TTY", "api", "make-admin", email)

    def pincodes() -> int:
        file = Path(argv[1]) if len(argv) == 2 and argv[1] else None
        if file is None:
            sys.stderr.write(
                "Say which file, for example: make pincodes FILE=infra/compose/sample-pincodes.csv\n"
            )
            return 2
        if not file.is_file():
            sys.stderr.write("There is no file %s, so nothing has changed.\n" % file)
            return 2
        # The file goes through a pipe, so the container needs no folder of the computer.
        with file.open("rb") as content:
            return compose(
                "run", "--rm", "--no-deps", "--no-TTY", "api", "import-pincodes", "/dev/stdin",
                stdin=content,
            )

    commands = {"up": up, "down": down, "db-reset": db_reset, "admin": admin, "pincodes": pincodes}
    return commands[argv[0]]()


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
