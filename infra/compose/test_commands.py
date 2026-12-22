"""Tests of make up, make down, make db-reset, make admin and make pincodes. They start no container."""

from __future__ import annotations

import io
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from types import SimpleNamespace

import commands


class FakeDocker:
    """Remembers each call, and answers where Docker runs."""

    def __init__(self, host="unix:///var/run/docker.sock", fails=(), images=()):
        self.host = host
        self.fails = fails
        self.images = images
        self.calls = []

    def __call__(self, argv, env=None, capture_output=False, text=False, stdin=None):
        if argv[1] == "context":
            return SimpleNamespace(returncode=0, stdout=self.host + "\n")
        if argv[1] == "image":
            return SimpleNamespace(returncode=0 if argv[-1] in self.images else 1, stdout="sha256:1\n")
        self.calls.append((" ".join(argv[4:]), env))
        self.given = None if stdin is None else stdin.read()
        return SimpleNamespace(returncode=1 if argv[4] in self.fails else 0)


def run(command, docker, root=Path("/code/polluxkart"), environ=None):
    out, err = io.StringIO(), io.StringIO()
    with redirect_stdout(out), redirect_stderr(err):
        code = commands.main(command.split(" "), root=root, environ=environ or {}, run=docker)
    return code, out.getvalue() + err.getvalue()


class SettingsTest(unittest.TestCase):
    def test_the_usual_copy_has_the_addresses_of_the_documentation(self) -> None:
        with tempfile.TemporaryDirectory() as folder:
            (Path(folder) / ".git").mkdir()
            self.assertEqual(
                commands.settings(Path(folder), {}),
                {
                    "COMPOSE_PROJECT_NAME": "polluxkart",
                    "POLLUXKART_PORT": "8000",
                    "POLLUXKART_HTTPS_PORT": "8443",
                    "POLLUXKART_DB_PORT": "5433",
                    "POLLUXKART_MAIL_PORT": "8025",
                    "POLLUXKART_SMTP_PORT": "1025",
                    "POLLUXKART_GOOGLE_PORT": "8090",
                    "POLLUXKART_RAZORPAY_PORT": "8070",
                    "POLLUXKART_RAZORPAY_HTTPS_PORT": "8444",
                },
            )

    def test_each_worktree_has_its_own_name_and_ports_and_keeps_them(self) -> None:
        with tempfile.TemporaryDirectory() as parent:
            found = []
            for name in ("implements-91-registration", "Plan_92 (sign in)"):
                folder = Path(parent) / name
                folder.mkdir()
                # In a worktree, .git is a file and not a folder.
                (folder / ".git").write_text("gitdir: elsewhere\n")
                found.append(commands.settings(folder, {}))
                self.assertEqual(commands.settings(folder, {}), found[-1])
            self.assertEqual(
                [each["COMPOSE_PROJECT_NAME"] for each in found],
                ["polluxkart-implements-91-registration", "polluxkart-plan_92--sign-in-"],
            )
            ports = [each[key] for each in found for key in each if key.endswith("_PORT")]
            self.assertEqual(len(set(ports)), 16)
            self.assertFalse({"8000", "8443", "5433", "8025", "1025", "8090", "8070", "8444"} & set(ports))
            # Never where the tests of the whole shop take theirs, nor where the system lends its own.
            self.assertTrue(all(14000 <= int(port) < 20000 or 28000 <= int(port) < 30000 for port in ports))

    def test_what_a_person_sets_wins(self) -> None:
        mine = {"COMPOSE_PROJECT_NAME": "mine", "POLLUXKART_PORT": "9000", "PATH": "/bin"}
        self.assertEqual(
            commands.settings(Path("/code/polluxkart"), mine),
            {
                **mine,
                "POLLUXKART_HTTPS_PORT": "8443",
                "POLLUXKART_DB_PORT": "5433",
                "POLLUXKART_MAIL_PORT": "8025",
                "POLLUXKART_SMTP_PORT": "1025",
                "POLLUXKART_GOOGLE_PORT": "8090",
                "POLLUXKART_RAZORPAY_PORT": "8070",
                "POLLUXKART_RAZORPAY_HTTPS_PORT": "8444",
            },
        )


class CommandsTest(unittest.TestCase):
    def test_up_builds_waits_and_says_where_the_shop_is(self) -> None:
        docker = FakeDocker()
        code, said = run("up", docker)
        self.assertEqual(code, 0)
        self.assertEqual([call for call, _ in docker.calls], ["up --build --wait"])
        self.assertEqual(docker.calls[0][1]["COMPOSE_PROJECT_NAME"], "polluxkart")
        self.assertIn("http://localhost:8000", said)
        self.assertIn("https://localhost:8443", said)
        self.assertIn("http://localhost:8025", said)
        self.assertIn("localhost:5433", said)

    def test_up_starts_the_images_of_make_images_without_building(self) -> None:
        docker = FakeDocker(images=("polluxkart-api:" + "a" * 40, "polluxkart-web:" + "a" * 40))
        code, said = run("up", docker, environ={"POLLUXKART_IMAGES": "a" * 40})
        self.assertEqual(code, 0, said)
        self.assertEqual([call for call, _ in docker.calls], ["up --no-build --wait"])
        given = docker.calls[0][1]
        self.assertEqual(given["POLLUXKART_API_IMAGE"], "polluxkart-api:" + "a" * 40)
        self.assertEqual(given["POLLUXKART_WEB_IMAGE"], "polluxkart-web:" + "a" * 40)

    def test_up_with_images_that_are_not_there_starts_nothing(self) -> None:
        docker = FakeDocker(images=("polluxkart-api:abc",))
        code, said = run("up", docker, environ={"POLLUXKART_IMAGES": "abc"})
        self.assertEqual((code, docker.calls), (1, []))
        self.assertIn("There is no image polluxkart-web:abc. make images builds both", said)

    def test_a_second_api_next_to_the_shop_is_the_same_image(self) -> None:
        docker = FakeDocker()
        run("admin priya@example.com", docker, environ={"POLLUXKART_IMAGES": "abc"})
        self.assertEqual(docker.calls[0][1]["POLLUXKART_API_IMAGE"], "polluxkart-api:abc")
        run("admin priya@example.com", docker)
        self.assertNotIn("POLLUXKART_API_IMAGE", docker.calls[1][1])

    def test_up_that_fails_says_where_to_look_and_names_no_address(self) -> None:
        docker = FakeDocker(fails=("up",))
        code, said = run("up", docker)
        self.assertEqual(code, 1)
        self.assertIn("docker compose -p polluxkart -f infra/compose/compose.yml logs api", said)
        self.assertNotIn("http://localhost", said)

    def test_down_keeps_the_data(self) -> None:
        docker = FakeDocker()
        self.assertEqual(run("down", docker)[0], 0)
        self.assertEqual([call for call, _ in docker.calls], ["down"])

    def test_db_reset_deletes_the_data_and_starts_again(self) -> None:
        docker = FakeDocker()
        self.assertEqual(run("db-reset", docker)[0], 0)
        self.assertEqual(
            [call for call, _ in docker.calls], ["down --volumes", "up --build --wait"]
        )

    def test_db_reset_touches_nothing_on_another_computer(self) -> None:
        for host in ("ssh://deploy@shop.example", "tcp://10.0.0.5:2376", ""):
            with self.subTest(host):
                docker = FakeDocker(host=host)
                code, said = run("db-reset", docker)
                self.assertEqual(code, 1)
                self.assertEqual(docker.calls, [])
                self.assertIn("another computer", said)

    def test_admin_runs_the_command_next_to_the_api(self) -> None:
        docker = FakeDocker()
        self.assertEqual(run("admin priya@example.com", docker)[0], 0)
        self.assertEqual(
            [call for call, _ in docker.calls],
            ["run --rm --no-deps --no-TTY api make-admin priya@example.com"],
        )

    def test_admin_asks_who(self) -> None:
        # This is what make gives on without an EMAIL.
        for command in ("admin", "admin "):
            with self.subTest(command):
                docker = FakeDocker()
                code, said = run(command, docker)
                self.assertEqual((code, docker.calls), (2, []))
                self.assertIn("make admin EMAIL=", said)

    def test_pincodes_sends_the_file_through_a_pipe_to_the_command(self) -> None:
        with tempfile.TemporaryDirectory() as folder:
            file = Path(folder) / "india-pincodes.csv"
            file.write_bytes(b"pincode,district,statename\n999001,SAMPLE NORTH,GOA\n")
            docker = FakeDocker()
            self.assertEqual(run("pincodes " + str(file), docker)[0], 0)
        self.assertEqual(
            [call for call, _ in docker.calls],
            ["run --rm --no-deps --no-TTY api import-pincodes /dev/stdin"],
        )
        self.assertEqual(docker.given, b"pincode,district,statename\n999001,SAMPLE NORTH,GOA\n")

    def test_pincodes_passes_on_a_failure(self) -> None:
        with tempfile.NamedTemporaryFile(suffix=".csv") as file:
            self.assertEqual(run("pincodes " + file.name, FakeDocker(fails=("run",)))[0], 1)

    def test_pincodes_asks_which_file_and_needs_one_that_exists(self) -> None:
        # This is what make gives on without a FILE.
        for command, says in (
            ("pincodes", "make pincodes FILE="),
            ("pincodes ", "make pincodes FILE="),
            ("pincodes /nowhere/pincodes.csv", "There is no file /nowhere/pincodes.csv"),
        ):
            with self.subTest(command):
                docker = FakeDocker()
                code, said = run(command, docker)
                self.assertEqual((code, docker.calls), (2, []))
                self.assertIn(says, said)


if __name__ == "__main__":
    unittest.main()
