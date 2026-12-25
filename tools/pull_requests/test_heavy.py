"""Tests for `make ci-heavy`, which starts the heavy checks on GitHub and waits.

Run with: python3 -m unittest discover -s tools/pull_requests
Test plan: docs/design/test/issue-385-heavy-tests-on-github.md
"""

from __future__ import annotations

import io
import subprocess
import unittest

import heavy
from check import HEAVY_WORKFLOWS, REPO, GhError

TREE = "tree-here"


def run_of(number, status="completed", conclusion="success", tree=TREE):
    return {"id": number, "status": status, "conclusion": conclusion, "head_commit": {"tree_id": tree}}


class Laptop:
    """git and gh on this machine, and GitHub behind them."""

    def __init__(self, dirty="", branch="feature/x", there="c0ffee", earlier=None, answers=None):
        self.git = {"status": dirty, "branch": branch, "rev-parse HEAD": "c0ffee", "rev-parse HEAD^{tree}": TREE}
        self.there = there
        self.earlier = earlier or {}
        self.answers = answers or {}
        self.started = []
        self.slept = 0

    def run(self, command, **_options):
        if command[0] == "git":
            key = " ".join(command[1:]) if command[1] == "rev-parse" else command[1]
            return subprocess.CompletedProcess(command, 0, self.git[key] + "\n", "")
        self.assert_start(command)
        self.started.append(command[3])
        number = 100 + HEAVY_WORKFLOWS.index(command[3])
        return subprocess.CompletedProcess(command, 0, f"https://github.com/{REPO}/actions/runs/{number}\n", "")

    @staticmethod
    def assert_start(command):
        assert command[:3] == ["gh", "workflow", "run"], command
        assert command[4:] == ["--repo", REPO, "--ref", "feature/x"], command

    def get(self, path):
        if path.endswith("/git/ref/heads/feature/x"):
            if self.there is None:
                raise GhError("gh: Not Found (HTTP 404)")
            return {"object": {"sha": self.there}}
        for name in HEAVY_WORKFLOWS:
            if f"/workflows/{name}/runs?" in path:
                return {"workflow_runs": self.earlier.get(name, [])}
        number = int(path.rsplit("/", 1)[1])
        answers = self.answers.get(number, [run_of(number)])
        answer = answers.pop(0) if len(answers) > 1 else answers[0]
        if isinstance(answer, Exception):
            raise answer
        return answer

    def sleep(self, _seconds):
        self.slept += 1


class HeavyTest(unittest.TestCase):
    def heavy(self, laptop):
        stream = io.StringIO()
        return heavy.main(gh=laptop, run=laptop.run, sleep=laptop.sleep, stream=stream), stream.getvalue()

    def test_it_starts_both_and_waits_for_them(self):
        laptop = Laptop(answers={101: [run_of(101, "queued", None), run_of(101, "in_progress", None), run_of(101)]})
        code, said = self.heavy(laptop)
        self.assertEqual(code, 0, said)
        self.assertEqual(laptop.started, list(HEAVY_WORKFLOWS))
        self.assertEqual(laptop.slept, 2)
        self.assertIn("passed on GitHub for c0ffee", said)

    def test_one_failure_fails_and_says_how_to_read_why(self):
        code, said = self.heavy(Laptop(answers={100: [run_of(100, conclusion="failure")]}))
        self.assertEqual(code, 1)
        self.assertIn("gh run view 100", said)
        self.assertIn("success  e2e.yml", said)
        self.assertIn("failed on GitHub for c0ffee: api.yml", said)

    def test_what_passed_or_still_runs_is_not_started_again(self):
        laptop = Laptop(earlier={"api.yml": [run_of(7)], "e2e.yml": [run_of(8, "in_progress", None)]})
        self.assertEqual(self.heavy(laptop)[0], 0)
        self.assertEqual(laptop.started, [])

    def test_what_failed_or_ran_for_other_files_is_started_again(self):
        laptop = Laptop(earlier={"api.yml": [run_of(7, conclusion="failure")], "e2e.yml": [run_of(8, tree="old")]})
        self.assertEqual(self.heavy(laptop)[0], 0)
        self.assertEqual(laptop.started, list(HEAVY_WORKFLOWS))

    def test_only_what_github_has_is_checked(self):
        for laptop, words in (
            (Laptop(dirty=" M Makefile"), "commit or remove"),
            (Laptop(there="older"), "push feature/x first"),
            (Laptop(there=None), "push feature/x first"),
            (Laptop(branch=""), "on no branch"),
        ):
            code, said = self.heavy(laptop)
            self.assertEqual((code, laptop.started), (1, []), said)
            self.assertIn(words, said)

    def test_a_lost_network_is_waited_out_but_not_for_ever(self):
        lost = GhError("error connecting to api.github.com")
        self.assertEqual(self.heavy(Laptop(answers={100: [lost] * heavy.MISSING_ANSWERS + [run_of(100)]}))[0], 0)
        code, said = self.heavy(Laptop(answers={100: [lost]}))
        self.assertEqual(code, 1)
        self.assertIn("not passed", said)

    def test_a_run_for_other_files_is_no_pass(self):
        code, said = self.heavy(Laptop(answers={100: [run_of(100, tree="another")]}))
        self.assertEqual(code, 1)
        self.assertIn("other files than yours", said)

    def test_a_start_that_github_refuses_is_no_pass(self):
        laptop = Laptop()
        good = laptop.run

        def refusing(command, **options):
            if command[0] == "gh":
                return subprocess.CompletedProcess(command, 1, "", "HTTP 422: Workflow is disabled")
            return good(command, **options)

        laptop.run = refusing
        code, said = self.heavy(laptop)
        self.assertEqual(code, 1)
        self.assertIn("Workflow is disabled", said)


if __name__ == "__main__":
    unittest.main()
