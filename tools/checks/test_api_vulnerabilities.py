"""Tests of the check for known security holes in the backend's libraries."""

from __future__ import annotations

import io
import json
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path
from types import SimpleNamespace

import api_vulnerabilities as check


def answer(*severities):
    groups = [{"ids": ["GHSA-%d" % i], "max_severity": each} for i, each in enumerate(severities)]
    package = {"name": "org.example:old", "version": "1.0"}
    return json.dumps({"results": [{"packages": [{"package": package, "groups": groups}]}]})


class VulnerabilitiesTest(unittest.TestCase):
    def check(self, code, output, bill=True):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            if bill:
                (root / check.BILL).parent.mkdir(parents=True)
                (root / check.BILL).write_text("{}")
            said = io.StringIO()
            with redirect_stdout(said):
                result = check.main(
                    root, run=lambda *a, **k: SimpleNamespace(returncode=code, stdout=output, stderr="why")
                )
            return result, said.getvalue()

    def test_no_hole_passes(self) -> None:
        self.assertEqual(self.check(0, "")[0], 0)

    def test_a_high_hole_fails_and_is_named(self) -> None:
        for severity in ("7.0", "10.0"):
            with self.subTest(severity):
                result, said = self.check(1, answer("5.1", severity))
                self.assertEqual(result, 1)
                self.assertIn("org.example:old 1.0", said)
                self.assertIn("https://osv.dev/GHSA-1", said)

    def test_a_smaller_hole_is_named_and_passes(self) -> None:
        result, said = self.check(1, answer("6.9"))
        self.assertEqual(result, 0)
        self.assertIn("https://osv.dev/GHSA-0", said)

    def test_a_hole_that_nobody_has_judged_yet_counts_as_high(self) -> None:
        for severity in ("", None):
            with self.subTest(severity):
                self.assertEqual(self.check(1, answer(severity))[0], 1)

    def test_a_scanner_that_could_not_look_fails(self) -> None:
        result, said = self.check(127, "")
        self.assertEqual(result, 1)
        self.assertIn("why", said)

    def test_a_missing_list_of_libraries_fails(self) -> None:
        result, said = self.check(0, "", bill=False)
        self.assertEqual(result, 1)
        self.assertIn("make ci-api", said)


if __name__ == "__main__":
    unittest.main()
