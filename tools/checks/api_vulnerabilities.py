#!/usr/bin/env python3
"""Fail when a library of the backend has a known security hole that is high or critical.

The build writes the list of libraries with their exact names. Scanning the
jar files instead gives half of them a wrong name, and never finds a hole.

A written exception goes into api/osv-scanner.toml.
"""

from __future__ import annotations

import json
import subprocess
import sys
from pathlib import Path

BILL = "api/app/target/classes/META-INF/sbom/application.cdx.json"
HIGH = 7.0


def main(root=Path(__file__).resolve().parents[2], run=subprocess.run) -> int:
    if not (root / BILL).is_file():
        print("There is no list of libraries yet. Run make ci-api, which builds the backend first.")
        return 1
    command = ["osv-scanner", "scan", "source", "--format", "json"]
    command += ["--config", "api/osv-scanner.toml", "--lockfile", BILL]
    answer = run(command, cwd=root, capture_output=True, text=True)
    if answer.returncode == 0:
        print("No known security holes in the backend's libraries")
        return 0
    # 1 means that it found something. Everything else means that it could not look.
    if answer.returncode != 1:
        print("osv-scanner could not look:\n%s" % answer.stderr)
        return 1

    failed = False
    for result in json.loads(answer.stdout)["results"]:
        for package in result["packages"]:
            for hole in package["groups"]:
                severity = hole.get("max_severity") or "not judged yet"
                high = severity == "not judged yet" or float(severity) >= HIGH
                failed = failed or high
                print(
                    "%s  %s %s  %s  https://osv.dev/%s"
                    % (
                        "FAIL" if high else "note",
                        package["package"]["name"],
                        package["package"]["version"],
                        severity,
                        hole["ids"][0],
                    )
                )
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
