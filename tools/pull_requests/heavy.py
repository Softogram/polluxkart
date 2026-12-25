#!/usr/bin/env python3
"""Runs the heavy checks on GitHub's machines and waits for them: `make ci-heavy`.

They are the backend's tests and the whole shop in containers, used in real
browsers. They made the owner's laptop hot, so they run on GitHub Actions and
never on a laptop (owner decision, 2026-12-25, docs/platform/decisions.md).
Nothing there starts by itself: this command starts both, for the commit that
was pushed.

Exit code 0 when both passed, 1 otherwise. Ctrl+C stops the waiting only, and
the same command then waits for the same runs again.
"""

from __future__ import annotations

import re
import subprocess
import sys
import time

from check import HEAVY_WORKFLOWS, REPO, GhError, RealGh, newest_run

RUN_RE = re.compile(r"/actions/runs/(\d+)")
SECONDS_BETWEEN = 30
# So many answers in a row may be missing, for a laptop that slept or lost its network.
MISSING_ANSWERS = 20


class Refused(Exception):
    pass


def git(*arguments: str, run=subprocess.run) -> str:
    done = run(["git", *arguments], capture_output=True, text=True, check=False)
    if done.returncode != 0:
        raise Refused((done.stderr or "git failed").strip())
    return done.stdout.strip()


def pushed_commit(gh, run=subprocess.run) -> tuple[str, str, str]:
    """The branch, the commit and its tree, when GitHub has exactly what is here."""
    if git("status", "--porcelain", run=run):
        raise Refused("commit or remove your changes first, so that GitHub checks what you have here")
    branch = git("branch", "--show-current", run=run)
    if not branch:
        raise Refused("this folder is on no branch")
    commit = git("rev-parse", "HEAD", run=run)
    try:
        there = gh.get(f"repos/{REPO}/git/ref/heads/{branch}")["object"]["sha"]
    except GhError as error:
        if "HTTP 404" not in str(error):
            raise
        there = None
    if there != commit:
        raise Refused(f"push {branch} first, because GitHub has another commit of it or none")
    return branch, commit, git("rev-parse", "HEAD^{tree}", run=run)


def start(workflow: str, branch: str, run=subprocess.run) -> int:
    done = run(
        ["gh", "workflow", "run", workflow, "--repo", REPO, "--ref", branch],
        stdin=subprocess.DEVNULL, capture_output=True, text=True, timeout=60, check=False,
    )
    found = RUN_RE.search(done.stdout or "")
    if done.returncode != 0 or not found:
        raise GhError((done.stderr or done.stdout or "gh did not say which run it started").strip())
    return int(found.group(1))


def wait(gh, number: int, sleep=time.sleep) -> dict:
    missing = 0
    while True:
        try:
            answer = gh.get(f"repos/{REPO}/actions/runs/{number}")
            missing = 0
            if answer.get("status") == "completed":
                return answer
        except GhError:
            missing += 1
            if missing > MISSING_ANSWERS:
                raise
        sleep(SECONDS_BETWEEN)


def main(gh=None, run=subprocess.run, sleep=time.sleep, stream=None) -> int:
    gh = RealGh() if gh is None else gh
    stream = sys.stdout if stream is None else stream

    def say(text: str) -> None:
        stream.write(text + "\n")
        stream.flush()

    try:
        branch, commit, tree = pushed_commit(gh, run=run)
        numbers = {}
        for workflow in HEAVY_WORKFLOWS:
            before = newest_run(gh, workflow, branch, tree)
            # One that failed is started again, one that passed or still runs is not.
            if before and (before.get("status") != "completed" or before.get("conclusion") == "success"):
                numbers[workflow] = before["id"]
            else:
                numbers[workflow] = start(workflow, branch, run=run)
            say(f"{workflow}: https://github.com/{REPO}/actions/runs/{numbers[workflow]}")
        failed = []
        for workflow, number in numbers.items():
            answer = wait(gh, number, sleep=sleep)
            if (answer.get("head_commit") or {}).get("tree_id") != tree:
                raise Refused(f"{workflow} ran for other files than yours. Was something pushed meanwhile?")
            say(f"  {answer.get('conclusion')}  {workflow}")
            if answer.get("conclusion") != "success":
                failed.append(workflow)
                say(f"  read why: gh run view {number} --repo {REPO} --log-failed")
    except (Refused, GhError, subprocess.TimeoutExpired) as error:
        say(f"ci-heavy: not passed: {error}")
        return 1
    if failed:
        say(f"ci-heavy: failed on GitHub for {commit[:8]}: {', '.join(failed)}")
        return 1
    say(f"ci-heavy: the heavy checks passed on GitHub for {commit[:8]}")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        sys.exit(130)
