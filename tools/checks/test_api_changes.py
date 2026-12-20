"""The check that reports breaking API changes, run against small real repositories."""

from __future__ import annotations

import contextlib
import copy
import io
import json
import subprocess
import tempfile
import unittest
from pathlib import Path

import api_changes

OLD = {
    "openapi": "3.1.0",
    "info": {"title": "Shop", "version": "v1"},
    "paths": {
        "/api/v1/health": {
            "get": {
                "operationId": "health",
                "responses": {
                    "200": {
                        "description": "OK",
                        "content": {
                            "application/json": {
                                "schema": {
                                    "type": "object",
                                    "required": ["status"],
                                    "properties": {"status": {"type": "string"}},
                                }
                            }
                        },
                    },
                    "default": {
                        "description": "Every error",
                        "content": {
                            "application/problem+json": {
                                "schema": {"$ref": "#/components/schemas/Problem"}
                            }
                        },
                    },
                },
            }
        }
    },
    "components": {
        "schemas": {
            "Problem": {
                "type": "object",
                "required": ["code"],
                "properties": {"code": {"type": "string", "enum": ["not_found"]}},
            }
        }
    },
}


def _answer(api):
    responses = api["paths"]["/api/v1/health"]["get"]["responses"]
    return responses["200"]["content"]["application/json"]["schema"]


class ApiChangesTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        self._git("init", "-q", "-b", "work")
        self._git("config", "user.email", "test@example.com")
        self._git("config", "user.name", "test")
        self._git("commit", "-q", "--allow-empty", "-m", "start")

    def _git(self, *args):
        subprocess.run(["git", *args], cwd=self.root, check=True, capture_output=True)

    def _write(self, api):
        spec = self.root / api_changes.SPEC
        spec.parent.mkdir(parents=True, exist_ok=True)
        spec.write_text(api if isinstance(api, str) else json.dumps(api))
        self._git("add", api_changes.SPEC)

    def _on_development(self, api):
        self._write(api)
        self._git("commit", "-q", "-m", "api")
        self._git("update-ref", "refs/remotes/origin/development", "HEAD")

    def _check(self):
        out = io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
            code = api_changes.main(str(self.root))
        return code, out.getvalue()

    def test_a_removed_field_is_reported_and_not_refused(self):
        self._on_development(OLD)
        new = copy.deepcopy(OLD)
        _answer(new)["properties"] = {}
        _answer(new)["required"] = []
        self._write(new)
        code, said = self._check()
        self.assertEqual(code, 0, said)
        self.assertIn("BREAKS THE OLD WEBSITE", said)
        self.assertIn("status", said)

    def test_an_added_field_is_fine(self):
        self._on_development(OLD)
        new = copy.deepcopy(OLD)
        _answer(new)["properties"]["since"] = {"type": "string"}
        self._write(new)
        self.assertEqual(self._check(), (0, "no breaking change to the API\n"))

    def test_a_new_error_code_is_fine(self):
        self._on_development(OLD)
        new = copy.deepcopy(OLD)
        new["components"]["schemas"]["Problem"]["properties"]["code"]["enum"].append("sold_out")
        self._write(new)
        self.assertEqual(self._check(), (0, "no breaking change to the API\n"))

    def test_what_others_added_meanwhile_is_not_counted_as_removed(self):
        self._on_development(OLD)
        newer = copy.deepcopy(OLD)
        newer["paths"]["/api/v1/orders"] = OLD["paths"]["/api/v1/health"]
        self._git("checkout", "-q", "-b", "other")
        self._on_development(newer)
        self._git("checkout", "-q", "work")
        self.assertEqual(self._check(), (0, "no breaking change to the API\n"))

    def test_the_first_description_has_nothing_to_compare_with(self):
        self._git("update-ref", "refs/remotes/origin/development", "HEAD")
        self._write(OLD)
        code, said = self._check()
        self.assertEqual(code, 0)
        self.assertIn("no API description to compare with", said)

    def test_a_file_that_cannot_be_read_fails(self):
        self._on_development(OLD)
        for broken, reason in (
            ("{ not json", "cannot be read"),
            ('{"openapi": "3.1.0", "paths": 5}', "could not compare"),
        ):
            with self.subTest(broken):
                self._write(broken)
                code, said = self._check()
                self.assertEqual(code, 1)
                self.assertIn(reason, said)

    def test_a_deleted_file_fails(self):
        self._on_development(OLD)
        (self.root / api_changes.SPEC).unlink()
        code, said = self._check()
        self.assertEqual(code, 1)
        self.assertIn("cannot be read", said)


if __name__ == "__main__":
    unittest.main()
