"""Tests for the pull request check: each rule is shown passing and failing.

Run with: python3 -m unittest discover -s tools/pull_requests
Test plan: docs/design/test/issue-305-merge-rules.md
"""

from __future__ import annotations

import io
import subprocess
import unittest

import check
from check import GhError, RealGh, Ticket, evaluate, pull_context

CONTRIBUTOR = "someone"
REPO = "Softogram/polluxkart"
CODE_AND_TESTS = ["api/order/src/main/Order.java", "api/order/src/test/OrderTest.java"]


def run(body: str, files: list[str], tickets: dict[int, Ticket] | None = None, author: str = CONTRIBUTOR):
    return evaluate(author=author, body=body, files=files, tickets=tickets or {}, repository=REPO)


def open_ticket(number: int = 42) -> dict[int, Ticket]:
    return {number: Ticket(number=number)}


class LinkingTest(unittest.TestCase):
    def test_no_ticket_reference_fails(self) -> None:
        result = run("Adds things", ["api/order/src/main/X.java"])
        self.assertFalse(result.ok)
        self.assertIn("Implements #N", result.messages[0])

    def test_both_kinds_of_reference_fail(self) -> None:
        result = run("Implements #42\nPlans #43", ["docs/a.md"], open_ticket() | open_ticket(43))
        self.assertFalse(result.ok)

    def test_reference_must_be_on_its_own_line(self) -> None:
        self.assertFalse(run("This Implements #42 inline", ["Makefile"], open_ticket()).ok)

    def test_a_body_written_in_the_browser_passes(self) -> None:
        """GitHub's website ends each line with two characters, \\r and \\n."""
        self.assertTrue(run("Implements #42\r\nCloses #42\r\n", ["Makefile"], open_ticket()).ok)

    def test_dependabot_needs_no_ticket(self) -> None:
        self.assertTrue(run("Bumps a dependency", ["web/package.json"], author="dependabot[bot]").ok)
        self.assertFalse(run("Bumps a dependency", ["web/package.json"]).ok)


class PlanningTest(unittest.TestCase):
    def test_documents_only_passes(self) -> None:
        result = run("Plans #7", ["docs/design/low-level/issue-7-x.md", "docs/platform/decisions.md"], open_ticket(7))
        self.assertTrue(result.ok, result.messages)

    def test_it_cannot_change_code(self) -> None:
        result = run("Plans #7", ["docs/a.md", "api/order/src/main/A.java"], open_ticket(7))
        self.assertFalse(result.ok)
        self.assertTrue(any("only Markdown" in m for m in result.messages))

    def test_it_cannot_close_its_ticket(self) -> None:
        self.assertFalse(run("Plans #7\n\nCloses #7", ["docs/a.md"], open_ticket(7)).ok)

    def test_a_closed_or_missing_ticket_fails(self) -> None:
        self.assertFalse(run("Plans #7", ["docs/a.md"], {7: Ticket(number=7, state="closed")}).ok)
        self.assertFalse(run("Plans #8", ["docs/a.md"], {8: Ticket(number=8, exists=False)}).ok)
        self.assertFalse(run("Plans #9", ["docs/a.md"], {9: Ticket(number=9, is_pull_request=True)}).ok)


class ImplementationTest(unittest.TestCase):
    def test_an_open_ticket_passes(self) -> None:
        result = run("Implements #42\nCloses #42", CODE_AND_TESTS, open_ticket())
        self.assertTrue(result.ok, result.messages)

    def test_a_closed_or_missing_ticket_fails(self) -> None:
        self.assertFalse(run("Implements #42", CODE_AND_TESTS, {42: Ticket(number=42, state="closed")}).ok)
        self.assertFalse(run("Implements #42", CODE_AND_TESTS, {42: Ticket(number=42, exists=False)}).ok)
        self.assertFalse(run("Implements #42", CODE_AND_TESTS, {42: Ticket(number=42, is_pull_request=True)}).ok)
        self.assertFalse(run("Implements #42", CODE_AND_TESTS).ok)

    def test_more_than_one_implemented_ticket_fails(self) -> None:
        self.assertFalse(run("Implements #42\nImplements #43", CODE_AND_TESTS, open_ticket() | open_ticket(43)).ok)

    def test_closing_another_ticket_fails(self) -> None:
        self.assertFalse(run("Implements #42\nCloses #42\nFixes #50", CODE_AND_TESTS, open_ticket()).ok)

    def test_backend_code_without_tests_fails(self) -> None:
        result = run("Implements #42", ["api/order/src/main/Order.java"], open_ticket())
        self.assertFalse(result.ok)
        self.assertTrue(any("api/**/src/test/" in m for m in result.messages))

    def test_frontend_code_needs_a_test(self) -> None:
        self.assertFalse(run("Implements #42", ["web/src/app/page.tsx"], open_ticket()).ok)
        for test in ("e2e/checkout.spec.ts", "web/e2e/checkout.spec.ts", "web/src/app/page.test.tsx"):
            self.assertTrue(run("Implements #42", ["web/src/app/page.tsx", test], open_ticket()).ok, test)

    def test_a_tooling_change_has_no_test_rule(self) -> None:
        self.assertTrue(run("Implements #42", ["Makefile", ".github/workflows/ci.yml"], open_ticket()).ok)


class ReleaseTest(unittest.TestCase):
    def release(self, body="Release", author=CONTRIBUTOR, **where):
        place = {"base_ref": "main", "head_ref": "development", "head_repository": REPO} | where
        return evaluate(author=author, body=body, files=["Makefile"], tickets={}, repository=REPO, **place)

    def test_development_into_main_passes(self) -> None:
        self.assertTrue(self.release().ok)

    def test_anything_else_into_main_fails(self) -> None:
        for where in ({"head_ref": "feature/x"}, {"head_repository": "other/polluxkart"}, {"head_repository": "none"}):
            result = self.release(**where)
            self.assertFalse(result.ok, where)
            self.assertIn("must come from this repository's development branch", result.messages[0])

    def test_dependabot_into_main_fails(self) -> None:
        self.assertFalse(self.release(author="dependabot[bot]", head_ref="dependabot/npm_and_yarn/left-pad-1.0.0").ok)

    def test_a_release_ignores_ticket_lines(self) -> None:
        self.assertTrue(self.release(body="Implements #999\nCloses #999").ok)

    def test_into_development_still_needs_a_ticket_line(self) -> None:
        self.assertFalse(self.release(base_ref="development", head_ref="feature/x").ok)

    def test_a_deleted_fork_has_no_repository(self) -> None:
        context = pull_context({"base": {"ref": "main"}, "head": {"ref": "development", "repo": None}})
        self.assertEqual(context, {"base_ref": "main", "head_ref": "development", "head_repository": "none"})


class FakeGh:
    """GitHub with one pull request, #1."""

    def __init__(self, body="Implements #42\nCloses #42", files=None, issues=None, broken=False) -> None:
        self.pull = {
            "user": {"login": CONTRIBUTOR},
            "body": body,
            "base": {"ref": "development"},
            "head": {"ref": "feature/x", "repo": {"full_name": REPO}},
        }
        self.names = CODE_AND_TESTS if files is None else files
        self.issues = {42: {"state": "open", "labels": []}} if issues is None else issues
        self.broken = broken

    def get(self, path: str) -> dict:
        if self.broken:
            raise GhError("error connecting to api.github.com")
        kind, number = path.rsplit("/", 2)[1:]
        if kind == "pulls" and number == "1":
            return self.pull
        if kind == "issues" and int(number) in self.issues:
            answer = self.issues[int(number)]
            if isinstance(answer, Exception):
                raise answer
            return answer
        raise GhError("gh: Not Found (HTTP 404)")

    def files(self, number: int) -> list[str]:
        return self.names


class CommandTest(unittest.TestCase):
    def command(self, *arguments, gh=None):
        stream = io.StringIO()
        return check.main(list(arguments), gh=gh or FakeGh(), stream=stream), stream.getvalue()

    def test_a_ticket_that_never_had_a_label_passes(self) -> None:
        code, said = self.command("1")
        self.assertEqual(code, 0, said)
        self.assertIn("PASS", said)

    def test_labels_change_nothing(self) -> None:
        for label in ("stage: planning", "stage: awaiting-approval", "stage: in-review"):
            issue = {"state": "open", "labels": [{"name": label}]}
            self.assertEqual(self.command("1", gh=FakeGh(issues={42: issue}))[0], 0, label)

    def test_a_broken_rule_fails_and_says_which(self) -> None:
        code, said = self.command("1", gh=FakeGh(files=CODE_AND_TESTS[:1]))
        self.assertEqual(code, 1)
        self.assertIn("no test changed", said)

    def test_a_ticket_that_does_not_exist_fails(self) -> None:
        code, said = self.command("1", gh=FakeGh(issues={}))
        self.assertEqual(code, 1)
        self.assertIn("#42 is not an issue", said)

    def test_no_answer_from_github_is_never_a_pass(self) -> None:
        for gh in (FakeGh(broken=True), FakeGh(issues={42: GhError("HTTP 502")})):
            code, said = self.command("1", gh=gh)
            self.assertEqual(code, 1)
            self.assertIn("does not pass", said)

    def test_it_wants_one_number(self) -> None:
        for arguments in ((), ("1", "2"), ("main",), ("",)):
            self.assertEqual(self.command(*arguments)[0], 1, arguments)


class RealGhTest(unittest.TestCase):
    def gh(self, out="", code=0, error=""):
        self.asked = []

        def run(command, **_options):
            self.asked.append(command)
            return subprocess.CompletedProcess(command, code, out, error)

        return RealGh(run)

    def test_it_reads_every_page_of_files(self) -> None:
        self.assertEqual(self.gh('"a b.md"\n"c.md"\n').files(1), ["a b.md", "c.md"])
        self.assertIn("--paginate", self.asked[0])

    def test_a_failure_of_gh_is_an_error(self) -> None:
        with self.assertRaisesRegex(GhError, "HTTP 404"):
            self.gh(code=1, error="gh: Not Found (HTTP 404)").get("x")
        for nonsense in ("", "[]", "<html>"):
            with self.assertRaises(GhError):
                self.gh(nonsense).get("x")

    def test_gh_missing_is_an_error(self) -> None:
        def run(*_arguments, **_options):
            raise FileNotFoundError("gh")

        with self.assertRaises(GhError):
            RealGh(run).get("x")


if __name__ == "__main__":
    unittest.main()
