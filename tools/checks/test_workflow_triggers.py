"""Tests that no check starts by itself on GitHub.

Test plan: docs/design/test/issue-305-merge-rules.md

Owner decision, 2026-12-20: checks run on the laptop only. On GitHub a check
starts at a release, which is a push to main, or by hand, and never for a pull
request or on a timetable. board-sync checks nothing, it moves the cards on the
project board, so it is the one exception.
"""

from __future__ import annotations

import os
import sys
import unittest
from pathlib import Path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import miniyaml  # noqa: E402

WORKFLOWS = Path(__file__).resolve().parents[2] / ".github" / "workflows"
NOT_A_CHECK = {"board-sync.yml"}
AT_RELEASE = {"branches": ["main"]}


def problems(name, workflow):
    """What starts this workflow besides a release and a person."""
    triggers = workflow.get("on")
    if isinstance(triggers, str):
        triggers = {triggers: None}
    elif isinstance(triggers, list):
        triggers = dict.fromkeys(triggers)
    found = ["%s starts on %s" % (name, event) for event in triggers if event not in ("push", "workflow_dispatch")]
    if "push" in triggers and triggers["push"] != AT_RELEASE:
        found.append("%s starts on a push that is no release" % name)
    return found


def read(text):
    return miniyaml.load("name: t\n" + text)


class WorkflowTriggersTest(unittest.TestCase):
    def test_the_real_workflows_start_at_release_or_by_hand(self):
        files = sorted(path for pattern in ("*.yml", "*.yaml") for path in WORKFLOWS.glob(pattern))
        self.assertTrue(files)
        found = []
        for path in files:
            if path.name not in NOT_A_CHECK:
                found.extend(problems(path.name, miniyaml.load_file(str(path))))
        self.assertEqual(found, [])

    def test_the_exception_exists(self):
        for name in NOT_A_CHECK:
            self.assertTrue((WORKFLOWS / name).is_file(), name)

    def test_release_and_by_hand_pass(self):
        self.assertEqual(problems("t", read("on:\n  push:\n    branches: [main]\n  workflow_dispatch:\n")), [])

    def test_everything_else_is_caught(self):
        for text in (
            "on:\n  pull_request:\n",
            "on:\n  pull_request_target:\n    types: [opened]\n",
            'on:\n  schedule:\n    - cron: "15 20 * * *"\n',
            "on:\n  issues:\n    types: [labeled]\n",
            "on:\n  push:\n",
            "on:\n  push:\n    branches: [main, development]\n",
            "on: pull_request\n",
            "on: push\n",
            "on: [workflow_dispatch, pull_request]\n",
        ):
            with self.subTest(text):
                self.assertEqual(len(problems("t", read(text))), 1)


if __name__ == "__main__":
    unittest.main()
