"""End-to-end: the real make command on throwaway copies of this checkout.

The copy leaves this file out so make ci does not recurse.
"""

from __future__ import annotations

import os
import shutil
import stat
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SELF = Path(__file__).name

CHECK_ORDER = [
    "docslint-tests",
    "docslint",
    "pull-request-tests",
    "agent-hook-tests",
    "board-tests",
    "githooks-tests",
    "rulesets-tests",
    "secrets-tests",
    "secrets",
    "workflow-pins",
    "checks-tests",
    "api-changes",
    "actionlint",
    "dockerfile-lint",
    "images-tests",
    "shop-name-tests",
    "shop-name",
    "web-install",
    "web-lint",
    "web-types",
    "web-tests",
    "web-vulnerabilities",
    "api-tests",
    "api-vulnerabilities",
    "shop-tests",
]
DOCS_CHECKS = CHECK_ORDER[:2]
TOOLING_CHECKS = CHECK_ORDER[2:17]
WEB_CHECKS = CHECK_ORDER[17:22]
API_CHECKS = CHECK_ORDER[22:24]
# make ci on a laptop. The others run on GitHub (#385).
LIGHT_CHECKS = CHECK_ORDER[:22]


def _host_env() -> dict:
    env = os.environ.copy()
    for key in list(env):
        if key.startswith("GIT_"):
            del env[key]
    return env


def _copy_repo(dest: Path) -> None:
    host = _host_env()
    listed = subprocess.check_output(
        ["git", "ls-files", "--cached", "--others", "--exclude-standard"],
        cwd=str(ROOT),
        env=host,
        text=True,
    ).splitlines()
    for rel in listed:
        if os.path.basename(rel) == SELF:
            continue
        src = ROOT / rel
        if not src.is_file():
            continue
        target = dest / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, target)
    # Building the backend and starting the shop takes minutes, and the tests of
    # the hooks and the secret scan many seconds. These tests run make ci many
    # times, so in the copies a stand-in says that everything went well.
    (dest / "api" / "mvnw").write_text(
        '#!/bin/sh\necho "asked in $(basename "$PWD"): mvnw $*"\n'
        "mkdir -p app/target/classes/META-INF/sbom\n"
        "echo '{}' > app/target/classes/META-INF/sbom/application.cdx.json\n"
    )
    slow = ("infra/compose/test_stack.py", "tools/githooks/test_*.py", "tools/secrets/test_*.py")
    for path in (found for pattern in slow for found in dest.glob(pattern)):
        path.write_text(
            "import unittest\nclass StandIn(unittest.TestCase):\n    def test(self): pass\n"
        )
    subprocess.check_call(["git", "init", "-q"], cwd=str(dest), env=host)
    subprocess.check_call(["git", "add", "-A"], cwd=str(dest), env=host)
    # The secret scan needs a starting point for the commits it must cover.
    # One commit, with origin/development pointing at it, is the state just
    # after a merge: no commits in range, and the tracked files are scanned.
    subprocess.check_call(["git", "config", "user.email", "test@example.com"], cwd=str(dest), env=host)
    subprocess.check_call(["git", "config", "user.name", "test"], cwd=str(dest), env=host)
    subprocess.check_call(
        ["git", "commit", "-q", "-m", "copy", "--no-verify"], cwd=str(dest), env=host
    )
    subprocess.check_call(
        ["git", "update-ref", "refs/remotes/origin/development", "HEAD"], cwd=str(dest), env=host
    )


def _fake_program(folder: Path, name: str, script: str) -> None:
    folder.mkdir(exist_ok=True)
    program = folder / name
    program.write_text("#!/bin/sh\n" + script)
    program.chmod(program.stat().st_mode | stat.S_IXUSR)


def _run_make(dest: Path, *args: str, env=None, timeout=180):
    merged = _host_env()
    # What matters here is that the programs are asked, and that their answer counts.
    fake = dest.parent / "fake"
    for name in ("pnpm", "java", "docker", "osv-scanner"):
        if not (fake / name).exists():
            _fake_program(fake, name, "exit 0\n")
    merged["PATH"] = str(fake) + os.pathsep + merged["PATH"]
    if env:
        merged.update(env)
        for key in list(merged):
            if key.startswith("GIT_"):
                del merged[key]
    return subprocess.run(
        ["make", *args],
        cwd=str(dest),
        env=merged,
        capture_output=True,
        text=True,
        timeout=timeout,
    )


def _summary_names(text: str) -> list[str]:
    names = []
    for line in text.splitlines():
        stripped = line.strip()
        if stripped.startswith("passed") or stripped.startswith("failed") or stripped.startswith("not run"):
            parts = stripped.split()
            if len(parts) >= 2:
                names.append(parts[1])
    return names


def _failed_names(text: str) -> list[str]:
    names = []
    for line in text.splitlines():
        stripped = line.strip()
        if stripped.startswith("failed"):
            parts = stripped.split()
            if len(parts) >= 2:
                names.append(parts[1])
    return names


class MakeEndToEndTest(unittest.TestCase):
    def test_e1_1_clean_copy_passes(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / "repo"
            dest.mkdir()
            _copy_repo(dest)
            result = _run_make(dest, "ci")
            combined = result.stdout + result.stderr
            self.assertEqual(result.returncode, 0, combined)
            self.assertEqual(_summary_names(combined), LIGHT_CHECKS)
            self.assertNotIn("mvnw", combined)
            self.assertRegex(combined, r"\d+\.\d+s")

    def test_e1_2_broken_docs_link_then_fix(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / "repo"
            dest.mkdir()
            _copy_repo(dest)
            readme = dest / "docs" / "README.md"
            readme.write_text(readme.read_text() + "\n[missing](this-file-does-not-exist.md)\n")
            result = _run_make(dest, "ci")
            combined = result.stdout + result.stderr
            self.assertNotEqual(result.returncode, 0, combined)
            self.assertEqual(_failed_names(combined), ["docslint"])
            readme.write_text(readme.read_text().replace("\n[missing](this-file-does-not-exist.md)\n", "\n"))
            result = _run_make(dest, "ci")
            combined = result.stdout + result.stderr
            self.assertEqual(result.returncode, 0, combined)

    def test_e1_3_failing_docslint_test(self) -> None:
        self._assert_only_one_failure("tools/docslint/test_deliberate_fail.py", "docslint-tests")

    def test_e1_4_failing_pull_request_test(self) -> None:
        self._assert_only_one_failure("tools/pull_requests/test_deliberate_fail.py", "pull-request-tests")

    def test_e1_5_failing_hook_test(self) -> None:
        self._assert_only_one_failure(".claude/hooks/test_deliberate_fail.py", "agent-hook-tests")

    def test_e1_6_failing_checks_test(self) -> None:
        self._assert_only_one_failure("tools/checks/test_deliberate_fail.py", "checks-tests")

    def test_e1_6_failing_board_test(self) -> None:
        self._assert_only_one_failure("tools/board/test_deliberate_fail.py", "board-tests")

    def test_e1_7_unknown_github_field(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / "repo"
            dest.mkdir()
            _copy_repo(dest)
            (dest / ".github" / "workflows" / "broken.yml").write_text(
                "name: broken\n"
                "on: workflow_dispatch\n"
                "jobs:\n"
                "  x:\n"
                "    runs-on: ubuntu-24.04\n"
                "    steps:\n"
                "      - run: echo ${{ github.no_such_field }}\n"
            )
            result = _run_make(dest, "ci")
            combined = result.stdout + result.stderr
            self.assertNotEqual(result.returncode, 0, combined)
            self.assertEqual(_failed_names(combined), ["actionlint"])
            self.assertIn("broken.yml", combined)

    def test_e1_8_unquoted_shell_variable(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / "repo"
            dest.mkdir()
            _copy_repo(dest)
            (dest / ".github" / "workflows" / "shell.yml").write_text(
                "name: shell\n"
                "on: workflow_dispatch\n"
                "jobs:\n"
                "  x:\n"
                "    runs-on: ubuntu-24.04\n"
                "    steps:\n"
                "      - run: echo $UNQUOTED\n"
            )
            result = _run_make(dest, "ci")
            combined = result.stdout + result.stderr
            self.assertNotEqual(result.returncode, 0, combined)
            self.assertEqual(_failed_names(combined), ["actionlint"])
            self.assertRegex(combined, r"SC[0-9]+")

    def test_e1_9_two_failures_named(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / "repo"
            dest.mkdir()
            _copy_repo(dest)
            readme = dest / "docs" / "README.md"
            readme.write_text(readme.read_text() + "\n[missing](this-file-does-not-exist.md)\n")
            (dest / ".github" / "workflows" / "broken.yml").write_text(
                "name: broken\n"
                "on: workflow_dispatch\n"
                "jobs:\n"
                "  x:\n"
                "    runs-on: ubuntu-24.04\n"
                "    steps:\n"
                "      - run: echo ${{ github.no_such_field }}\n"
            )
            result = _run_make(dest, "ci")
            combined = result.stdout + result.stderr
            self.assertNotEqual(result.returncode, 0, combined)
            self.assertEqual(_failed_names(combined), ["docslint", "actionlint"])
            self.assertIn(
                "2 of %s checks failed: docslint, actionlint" % len(LIGHT_CHECKS), combined
            )

    def test_e1_10_actionlint_missing_from_path(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / "repo"
            dest.mkdir()
            _copy_repo(dest)
            bindir = Path(tmp) / "bin"
            bindir.mkdir()
            for name, src in (
                ("python3", sys.executable),
                ("make", shutil.which("make")),
                ("git", shutil.which("git")),
            ):
                os.symlink(src, bindir / name)
            path = str(bindir) + os.pathsep + "/usr/bin" + os.pathsep + "/bin"
            which_actionlint = subprocess.run(
                ["which", "actionlint"],
                env={**os.environ, "PATH": path},
                capture_output=True,
                text=True,
            )
            self.assertNotEqual(which_actionlint.returncode, 0, "actionlint was still findable; PATH isolation failed")
            result = _run_make(dest, "ci", env={"PATH": path})
            combined = result.stdout + result.stderr
            self.assertNotEqual(result.returncode, 0, combined)
            failed = _failed_names(combined)
            self.assertIn("actionlint", failed)
            self.assertIn("checks-tests", failed)
            self.assertIn("not installed; run make doctor", combined)
            for name in ("docslint-tests", "docslint", "pull-request-tests", "agent-hook-tests", "board-tests", "githooks-tests", "rulesets-tests"):
                self.assertIn(name, _summary_names(combined))

    def test_e2_1_ci_docs(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / "repo"
            dest.mkdir()
            _copy_repo(dest)
            result = _run_make(dest, "ci-docs")
            combined = result.stdout + result.stderr
            self.assertEqual(result.returncode, 0, combined)
            self.assertEqual(_summary_names(combined), DOCS_CHECKS)

    def test_e2_2_ci_tooling(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / "repo"
            dest.mkdir()
            _copy_repo(dest)
            result = _run_make(dest, "ci-tooling")
            combined = result.stdout + result.stderr
            self.assertEqual(result.returncode, 0, combined)
            self.assertEqual(_summary_names(combined), TOOLING_CHECKS)

    def test_e2_4_ci_web(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / "repo"
            dest.mkdir()
            _copy_repo(dest)
            _fake_program(
                Path(tmp) / "fake",
                "pnpm",
                'echo "asked in $(basename "$PWD"): $*"\ncase "$*" in *typecheck*) exit 3;; esac\n',
            )
            result = _run_make(dest, "ci-web")
            combined = result.stdout + result.stderr
            self.assertNotEqual(result.returncode, 0, combined)
            self.assertEqual(_summary_names(combined), WEB_CHECKS)
            self.assertEqual(_failed_names(combined), ["web-types"])
            self.assertEqual(
                [line for line in combined.splitlines() if line.startswith("asked ")],
                [
                    "asked in web: install --frozen-lockfile --prefer-offline",
                    "asked in web: lint",
                    "asked in web: typecheck",
                    "asked in web: test",
                    "asked in web: audit --prod --audit-level high",
                ],
            )

    def test_e2_5_ci_api(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / "repo"
            dest.mkdir()
            _copy_repo(dest)
            _fake_program(Path(tmp) / "fake", "osv-scanner", "exit 127\n")
            result = _run_make(dest, "ci-api")
            combined = result.stdout + result.stderr
            self.assertNotEqual(result.returncode, 0, combined)
            self.assertIn("asked in api: mvnw -B verify", combined)
            self.assertEqual(_summary_names(combined), API_CHECKS)
            self.assertEqual(_failed_names(combined), ["api-vulnerabilities"])

    def test_e2_6_ci_e2e(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / "repo"
            dest.mkdir()
            _copy_repo(dest)
            result = _run_make(dest, "ci-e2e")
            combined = result.stdout + result.stderr
            self.assertEqual(result.returncode, 0, combined)
            self.assertEqual(_summary_names(combined), ["shop-tests"])

    def test_e2_3_ci_docs_ignores_broken_workflow(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / "repo"
            dest.mkdir()
            _copy_repo(dest)
            (dest / ".github" / "workflows" / "broken.yml").write_text(
                "name: broken\n"
                "on: workflow_dispatch\n"
                "jobs:\n"
                "  x:\n"
                "    runs-on: ubuntu-24.04\n"
                "    steps:\n"
                "      - run: echo ${{ github.no_such_field }}\n"
            )
            result = _run_make(dest, "ci-docs")
            combined = result.stdout + result.stderr
            self.assertEqual(result.returncode, 0, combined)

    def test_d3_1_doctor_with_fake_tools(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / "repo"
            dest.mkdir()
            _copy_repo(dest)
            bindir = Path(tmp) / "bin"
            bindir.mkdir()
            self._write_fake_tools(bindir)
            path = str(bindir)
            result = _run_make(dest, "doctor", env={"PATH": path})
            combined = result.stdout + result.stderr
            self.assertEqual(result.returncode, 0, combined)
            self.assertIn("ok", combined)
            self.assertIn("not installed", combined)
            self.assertIn("All tools needed today are ready", combined)

    def test_d3_2_doctor_missing_actionlint(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / "repo"
            dest.mkdir()
            _copy_repo(dest)
            bindir = Path(tmp) / "bin"
            bindir.mkdir()
            self._write_fake_tools(bindir, skip=("actionlint",))
            path = str(bindir)
            result = _run_make(dest, "doctor", env={"PATH": path})
            combined = result.stdout + result.stderr
            self.assertNotEqual(result.returncode, 0, combined)
            self.assertIn("missing", combined)
            self.assertIn("actionlint", combined)
            self.assertIn("brew install actionlint", combined)

    def test_e5_1_make_help(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / "repo"
            dest.mkdir()
            _copy_repo(dest)
            result = _run_make(dest)
            combined = result.stdout + result.stderr
            self.assertEqual(result.returncode, 0, combined)
            self.assertIn("make doctor", combined)
            self.assertIn("make ci", combined)
            self.assertIn("make ci-docs", combined)
            self.assertIn("make ci-tooling", combined)
            self.assertNotIn("make ci summary", combined)

    def _assert_only_one_failure(self, relpath: str, expected: str) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dest = Path(tmp) / "repo"
            dest.mkdir()
            _copy_repo(dest)
            path = dest / relpath
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(
                "import unittest\n"
                "class DeliberateFail(unittest.TestCase):\n"
                "    def test_fail(self):\n"
                "        self.fail('deliberate')\n"
            )
            result = _run_make(dest, "ci")
            combined = result.stdout + result.stderr
            self.assertNotEqual(result.returncode, 0, combined)
            self.assertEqual(_failed_names(combined), [expected])

    def _write_fake_tools(self, bindir: Path, skip=()) -> None:
        scripts = {
            "python3": "#!/bin/sh\nexec %s \"$@\"\n" % sys.executable,
            "make": None,
            "git": "#!/bin/sh\n"
            "if [ \"$1\" = config ] && [ \"$2\" = --get ] && [ \"$3\" = core.hooksPath ]; then echo .githooks; exit 0; fi\n"
            "echo 'git version 2.52.0'\n",
            "gh": "#!/bin/sh\necho 'gh version 2.96.0'\n",
            "actionlint": "#!/bin/sh\necho '1.7.12'\n",
            "shellcheck": "#!/bin/sh\necho 'version: 0.11.0'\n",
            "gitleaks": "#!/bin/sh\necho '8.30.1'\n",
            "oasdiff": "#!/bin/sh\necho 'oasdiff version 1.46.0'\n",
            "pnpm": "#!/bin/sh\necho '12.30.1'\n",
            "osv-scanner": "#!/bin/sh\necho 'osv-scanner version: 2.8.0'\n",
            "hadolint": "#!/bin/sh\necho 'Haskell Dockerfile Linter 2.17.0'\n",
            "java": "#!/bin/sh\necho 'openjdk version 25.0.1'\n",
            "docker": "#!/bin/sh\necho 'Docker version 29.0.2'\n",
        }
        real_make = shutil.which("make")
        for name, body in scripts.items():
            if name in skip:
                continue
            target = bindir / name
            if name == "make":
                os.symlink(real_make, target)
                continue
            if name == "python3":
                os.symlink(sys.executable, target)
                continue
            target.write_text(body)
            target.chmod(target.stat().st_mode | stat.S_IEXEC)


if __name__ == "__main__":
    unittest.main()
