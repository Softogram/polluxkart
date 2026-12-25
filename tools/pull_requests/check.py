#!/usr/bin/env python3
"""Checks a pull request before it is merged: its ticket, its tests, its branch
and the heavy checks on GitHub.

It runs on the laptop, with `make pr-check PR=<number>`, after `make ci` and
`make ci-heavy` have passed. No label is asked for (owner decisions,
2026-12-20 and 2026-12-25, docs/platform/decisions.md).

The rules:

1. The pull request names its ticket on a line of its own:
   - `Implements #N` for code, or
   - `Plans #N` for documents only.
   Pull requests opened by Dependabot are exempt.
2. A planning pull request changes only Markdown files and never uses a
   closing keyword (closes, fixes, resolves), so planning cannot close a ticket.
3. An implementation pull request implements exactly one ticket, which is open,
   and closes no other one.
4. An implementation pull request ships its tests: code under
   `api/**/src/main/` needs a change under `api/**/src/test/`, and code under
   `web/src/` needs a changed test file in `web/` or a change under `e2e/`.
5. A pull request into `main` passes only when it comes from this repository's
   `development` branch.
6. The heavy checks passed on GitHub for exactly the files of the pull request,
   unless it changes Markdown files only.

Standard library and the GitHub command line tool `gh`. It only reads.
Exit code 0 passes, 1 fails, also when GitHub could not be asked.
"""

from __future__ import annotations

import json
import os
import re
import subprocess
import sys
import urllib.parse
from dataclasses import dataclass

REPO = os.environ.get("GITHUB_REPOSITORY") or "Softogram/polluxkart"
EXEMPT_AUTHORS = {"dependabot[bot]"}
# The checks that are too heavy for a laptop. Each is a workflow, a list of steps for GitHub's machines.
HEAVY_WORKFLOWS = ("api.yml", "e2e.yml")

IMPLEMENTS_RE = re.compile(r"^[ \t]*Implements[ \t]+#(\d+)[ \t]*\r?$", re.IGNORECASE | re.MULTILINE)
PLANS_RE = re.compile(r"^[ \t]*Plans[ \t]+#(\d+)[ \t]*\r?$", re.IGNORECASE | re.MULTILINE)
CLOSING_RE = re.compile(r"\b(?:close[sd]?|fix(?:e[sd])?|resolve[sd]?)\b[ \t]*:?[ \t]+#(\d+)", re.IGNORECASE)
TEST_FILE_RE = re.compile(r"\.(?:test|spec)\.[cm]?[jt]sx?$")


class GhError(Exception):
    pass


@dataclass
class Ticket:
    number: int
    exists: bool = True
    is_pull_request: bool = False
    state: str = "open"


@dataclass
class Result:
    ok: bool
    messages: list[str]


def references(pattern: re.Pattern[str], body: str) -> list[int]:
    return sorted({int(n) for n in pattern.findall(body or "")})


def is_document(path: str) -> bool:
    return path.lower().endswith(".md")


def missing_tests(files: list[str]) -> list[str]:
    problems = []
    api_main = [f for f in files if re.match(r"^api/.+/src/main/", f)]
    api_test = [f for f in files if re.match(r"^api/.+/src/test/", f)]
    if api_main and not api_test:
        problems.append(
            "Backend code changed under api/**/src/main/ but no test changed under api/**/src/test/. "
            "Feature implementation and its tests ship in the same pull request."
        )
    web_code = [f for f in files if f.startswith("web/src/") and not TEST_FILE_RE.search(f)]
    web_test = [f for f in files if (f.startswith("web/") and TEST_FILE_RE.search(f)) or f.startswith("e2e/")]
    if web_code and not web_test:
        problems.append(
            "Frontend code changed under web/src/ but no test file (*.test.ts(x), *.spec.ts(x)) or e2e/ change is included. "
            "Feature implementation and its tests ship in the same pull request."
        )
    return problems


def ticket_problem(number: int, ticket: Ticket | None) -> str | None:
    if ticket is None or not ticket.exists or ticket.is_pull_request:
        return f"#{number} is not an issue in this repository."
    if ticket.state != "open":
        return f"#{number} is closed; a pull request needs an open ticket."
    return None


def evaluate(*, author: str, body: str, files: list[str], tickets: dict[int, Ticket], base_ref: str = "development", head_ref: str = "", head_repository: str = "", repository: str = "") -> Result:
    if base_ref == "main":
        same_repo = bool(repository) and head_repository == repository
        if head_ref == "development" and same_repo:
            return Result(True, ["Release pull request from development into main"])
        return Result(False, ["Pull requests into main must come from this repository's development branch"])
    if author in EXEMPT_AUTHORS:
        return Result(True, [f"Pull request by `{author}` needs no ticket (automated dependency update)."])

    implements = references(IMPLEMENTS_RE, body)
    plans = references(PLANS_RE, body)
    closes = references(CLOSING_RE, body)

    if not implements and not plans:
        return Result(False, [
            "Link this pull request to its ticket on its own line: `Implements #N` for code, "
            "or `Plans #N` for design, test plan or documentation changes."
        ])
    if implements and plans:
        return Result(False, ["Use either `Implements #N` or `Plans #N`, not both."])

    problems: list[str] = []
    if plans:
        non_docs = [f for f in files if not is_document(f)]
        if non_docs:
            shown = ", ".join(non_docs[:10]) + (" ..." if len(non_docs) > 10 else "")
            problems.append(
                "A planning pull request (`Plans #N`) may change only Markdown documents, but it changes: "
                f"{shown}. Code and configuration need `Implements #N`."
            )
        if closes:
            problems.append(
                "A planning pull request must not close its ticket. Remove closing keywords "
                f"(closes, fixes, resolves) for: {', '.join('#' + str(n) for n in closes)}."
            )
        problems.extend(filter(None, (ticket_problem(n, tickets.get(n)) for n in plans)))
        return Result(not problems, problems or ["Planning pull request: documents only, linked to open tickets."])

    if len(implements) != 1:
        return Result(False, [
            "An implementation pull request implements exactly one ticket, but it names: "
            f"{', '.join('#' + str(n) for n in implements)}."
        ])
    number = implements[0]
    problem = ticket_problem(number, tickets.get(number))
    if problem:
        problems.append(problem)
    problems.extend(missing_tests(files))
    others = [n for n in closes if n != number]
    if others:
        problems.append(
            "An implementation pull request may close only its own ticket, but it also closes: "
            f"{', '.join('#' + str(n) for n in others)}."
        )
    return Result(not problems, problems or [f"Implementation pull request for ticket #{number}."])


class RealGh:
    """Reads GitHub with the login of the GitHub command line tool."""

    def __init__(self, run=subprocess.run) -> None:
        self._run = run

    def _api(self, *arguments: str) -> str:
        try:
            done = self._run(
                ["gh", "api", *arguments],
                stdin=subprocess.DEVNULL, capture_output=True, text=True, timeout=60, check=False,
            )
        except (OSError, subprocess.TimeoutExpired) as error:
            raise GhError(str(error)) from error
        if done.returncode != 0:
            raise GhError((done.stderr or done.stdout or "gh api failed").strip())
        return done.stdout

    def get(self, path: str) -> dict:
        try:
            data = json.loads(self._api(path))
        except json.JSONDecodeError as error:
            raise GhError(f"GitHub's answer for {path} is not JSON") from error
        if not isinstance(data, dict):
            raise GhError(f"GitHub's answer for {path} is not what was expected")
        return data

    def files(self, number: int) -> list[str]:
        # One JSON text for each name, so a strange file name cannot look like two.
        lines = self._api("--paginate", f"repos/{REPO}/pulls/{number}/files?per_page=100", "--jq", ".[].filename | tojson")
        return [json.loads(line) for line in lines.splitlines() if line.strip()]


def read_ticket(gh, number: int) -> Ticket:
    try:
        issue = gh.get(f"repos/{REPO}/issues/{number}")
    except GhError as error:
        if "HTTP 404" in str(error) or "HTTP 410" in str(error):
            return Ticket(number=number, exists=False)
        raise
    return Ticket(number=number, is_pull_request="pull_request" in issue, state=issue.get("state") or "unknown")


def newest_run(gh, workflow: str, branch: str, tree: str) -> dict | None:
    """The newest run of a workflow on a branch for exactly these files.

    A tree is git's name for all files of a commit. Two commits with the same
    files have the same one, such as a merge that changed nothing.
    """
    where = f"branch={urllib.parse.quote(branch, safe='')}&event=workflow_dispatch&per_page=50"
    runs = gh.get(f"repos/{REPO}/actions/workflows/{workflow}/runs?{where}").get("workflow_runs") or []
    return next((run for run in runs if (run.get("head_commit") or {}).get("tree_id") == tree), None)


def heavy_problems(gh, branch: str, commit: str) -> list[str]:
    tree = gh.get(f"repos/{REPO}/commits/{commit}")["commit"]["tree"]["sha"]
    problems = []
    for workflow in HEAVY_WORKFLOWS:
        run = newest_run(gh, workflow, branch, tree)
        if run is None:
            problems.append(f"{workflow} did not run on GitHub for these files. Push, then run `make ci-heavy` in this branch.")
        elif run.get("status") != "completed":
            problems.append(f"{workflow} is still running on GitHub: {run.get('html_url')}")
        elif run.get("conclusion") != "success":
            problems.append(f"{workflow} did not pass on GitHub ({run.get('conclusion')}): {run.get('html_url')}")
    return problems


def pull_context(pull: dict) -> dict:
    """Read base/head refs and the head repository from a GitHub pull request.

    A missing head repository, which happens when a fork is deleted, is "none".
    """
    head = pull.get("head") or {}
    return {
        "base_ref": (pull.get("base") or {}).get("ref") or "",
        "head_ref": head.get("ref") or "",
        "head_repository": (head.get("repo") or {}).get("full_name") or "none",
    }


def judge(gh, number: int) -> Result:
    pull = gh.get(f"repos/{REPO}/pulls/{number}")
    body = pull.get("body") or ""
    named = set(references(IMPLEMENTS_RE, body)) | set(references(PLANS_RE, body))
    files = gh.files(number)
    context = pull_context(pull)
    result = evaluate(
        author=(pull.get("user") or {}).get("login", ""),
        body=body,
        files=files,
        tickets={n: read_ticket(gh, n) for n in named},
        repository=REPO,
        **context,
    )
    if files and all(is_document(f) for f in files):
        return result
    missing = heavy_problems(gh, context["head_ref"], pull["head"]["sha"])
    if missing:
        return Result(False, ([] if result.ok else result.messages) + missing)
    return Result(result.ok, result.messages + ["The heavy checks passed on GitHub for these files."])


def main(argv=None, gh=None, stream=None) -> int:
    argv = sys.argv[1:] if argv is None else argv
    stream = sys.stdout if stream is None else stream
    if len(argv) != 1 or not argv[0].isdigit():
        stream.write("pr-check: name one pull request, for example: make pr-check PR=305\n")
        return 1
    number = int(argv[0])
    try:
        result = judge(RealGh() if gh is None else gh, number)
    except GhError as error:
        stream.write(f"pr-check: could not read pull request #{number}, so it does not pass: {error}\n")
        return 1
    stream.write(f"pr-check #{number}: {'PASS' if result.ok else 'FAIL'}\n")
    for message in result.messages:
        stream.write(f"  - {message}\n")
    return 0 if result.ok else 1


if __name__ == "__main__":
    sys.exit(main())
