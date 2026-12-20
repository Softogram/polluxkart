#!/usr/bin/env python3
"""Report changes to the API that break a website built against the old one.

It compares api/openapi/openapi.json with the same file where this branch
left development. A breaking change is reported and never refused: the
website changes in the same pull request, so the reviewer decides.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile

SPEC = "api/openapi/openapi.json"
DEVELOPMENT = "origin/development"


def _git(root, *args):
    return subprocess.run(["git"] + list(args), cwd=root, capture_output=True, text=True)


def _let_codes_grow(api):
    """Nearly every ticket adds an error code, and the website has a sentence for one it does not know."""
    types = api.get("components", {}).get("schemas", {})
    for name in ("Problem", "ProblemField"):
        code = types.get(name, {}).get("properties", {}).get("code", {})
        if "enum" in code:
            code["x-extensible-enum"] = code.pop("enum")
    return api


def _compare(before, now):
    with tempfile.TemporaryDirectory() as folder:
        for name, text in (("before.json", before), ("now.json", now)):
            with open(os.path.join(folder, name), "w") as handle:
                json.dump(_let_codes_grow(json.loads(text)), handle)
        return subprocess.run(
            ["oasdiff", "breaking", "--color", "never", "--fail-on", "WARN", "before.json", "now.json"],
            cwd=folder, capture_output=True, text=True,
        )


def main(root=None):
    root = root or os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    base = _git(root, "merge-base", DEVELOPMENT, "HEAD").stdout.strip()
    before = _git(root, "show", "%s:%s" % (base, SPEC))
    if not base or before.returncode != 0:
        print("%s has no API description to compare with" % DEVELOPMENT)
        return 0
    try:
        with open(os.path.join(root, SPEC)) as handle:
            result = _compare(before.stdout, handle.read())
    except (OSError, ValueError) as error:
        sys.stderr.write("%s cannot be read: %s\n" % (SPEC, error))
        return 1
    # 0 is no breaking change and 1 is at least one. Anything else is a problem of its own.
    if result.returncode not in (0, 1):
        sys.stderr.write("oasdiff could not compare the two files\n" + result.stderr)
        return 1
    if result.returncode == 1:
        print("THE API CHANGED IN A WAY THAT BREAKS THE OLD WEBSITE. Say why in the pull request.")
        print("Somebody with a page open during the release still has the old one.\n")
        print(result.stdout.strip())
    else:
        print("no breaking change to the API")
    return 0


if __name__ == "__main__":
    sys.exit(main())
