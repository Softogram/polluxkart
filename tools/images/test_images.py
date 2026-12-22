"""Tests of images.py. Docker is played by a stand-in; git and gitleaks are the real ones.

    python3 -m unittest discover -s tools/images

The real images are built and checked by infra/compose/test_stack.py, in make ci.
"""

from __future__ import annotations

import gzip
import io
import json
import os
import subprocess
import sys
import tarfile
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import images  # noqa: E402

COMMIT_TIME = 1766361600  # 2025-12-22, any time after 1980 that zip files can hold


def made_up_key() -> str:
    """Shaped like a private key, so that gitleaks names it, but made up while the test runs: the
    repository's own scan never sees one."""
    body = ("MADE" * 16 + "\n") * 4
    return "-----BEGIN " + "PRIVATE KEY-----\n" + body + "-----END " + "PRIVATE KEY-----\n"


def a_repository(folder: Path) -> Path:
    """A small repository like ours: api/ and web/ with a Dockerfile each, and the files of made-up values."""
    root = folder / "repo"
    for path, text in {
        "api/Dockerfile": "FROM scratch\n",
        "api/src/Main.java": "class Main {}\n",
        "web/Dockerfile": "FROM scratch\n",
        "web/src/page.tsx": "export default 1\n",
        "web/.env.example": "REVALIDATE_SECRET=only-for-your-own-machine-0123456789\n",
        ".env.example": "POLLUXKART_DATABASE_APP_PASSWORD=only-for-your-own-machine\n",
        "infra/compose/compose.yml": "      POLLUXKART_WEBSITE_SECRET: &website-secret made-up-for-the-test-of-images\n",
        ".gitignore": ".env\nnode_modules/\n",
    }.items():
        (root / path).parent.mkdir(parents=True, exist_ok=True)
        (root / path).write_text(text)
    (root / "api" / "mvnw").write_text("#!/bin/sh\n")
    (root / "api" / "mvnw").chmod(0o755)
    environment = {**os.environ, "GIT_COMMITTER_DATE": "@%d +0000" % COMMIT_TIME, "GIT_AUTHOR_DATE": "@%d +0000" % COMMIT_TIME}
    for command in (
        ["git", "init", "-q"],
        ["git", "config", "user.email", "test@example.com"],
        ["git", "config", "user.name", "test"],
        ["git", "add", "."],
        ["git", "commit", "-q", "-m", "first", "--no-verify"],
    ):
        subprocess.run(command, cwd=root, check=True, env=environment, capture_output=True)
    return root


def names_in(tar: bytes) -> dict:
    with tarfile.open(fileobj=io.BytesIO(tar)) as archive:
        return {member.name: member for member in archive.getmembers()}


def layer(files: dict, compress=False) -> bytes:
    buffer = io.BytesIO()
    with tarfile.open(fileobj=buffer, mode="w") as archive:
        for name, data in files.items():
            info = tarfile.TarInfo(name)
            info.size = len(data)
            archive.addfile(info, io.BytesIO(data))
    data = buffer.getvalue()
    return gzip.compress(data) if compress else data


def saved_image(layers: list) -> bytes:
    """What docker image save writes: a manifest and one tar file for each layer."""
    buffer = io.BytesIO()
    with tarfile.open(fileobj=buffer, mode="w") as archive:
        names = []
        for number, data in enumerate(layers):
            name = "blobs/sha256/%064d" % number
            names.append(name)
            info = tarfile.TarInfo(name)
            info.size = len(data)
            archive.addfile(info, io.BytesIO(data))
        manifest = json.dumps([{"Config": "config.json", "RepoTags": ["x:y"], "Layers": names}]).encode()
        info = tarfile.TarInfo("manifest.json")
        info.size = len(manifest)
        archive.addfile(info, io.BytesIO(manifest))
    return buffer.getvalue()


def good_config(revision: str) -> dict:
    return {
        "Architecture": "arm64",
        "Os": "linux",
        "Config": {
            "User": "10001",
            "WorkingDir": "/web",
            "Env": ["PATH=/usr/local/bin:/usr/bin", "NODE_ENV=production", "NODE_VERSION=26.15.1"],
            "Healthcheck": {"Test": ["CMD", "node", "-e", "1"]},
            "Labels": {images.REVISION: revision, "org.opencontainers.image.source": images.SOURCE},
        },
    }


class FakeDocker:
    """Answers the docker commands of images.py, and passes everything else, git and gitleaks, on."""

    def __init__(self, config=None, steps=(), layers=(), build_code=0, holes=None):
        self.config = config
        self.steps = list(steps)
        self.layers = list(layers)
        self.build_code = build_code
        # What osv-scanner says of each image: nothing found, unless a test gives a report.
        self.holes = holes
        self.calls = []

    def __call__(self, command, **options):
        if command[0] == "osv-scanner":
            self.calls.append((list(command), options))
            if self.holes is None:
                return subprocess.CompletedProcess(command, 0, '{"results": []}', "")
            return subprocess.CompletedProcess(command, 1, json.dumps(self.holes), "")
        if command[0] != "docker":
            return subprocess.run(command, **options)
        self.calls.append((list(command), options))
        if command[1:3] == ["buildx", "build"]:
            return subprocess.CompletedProcess(command, self.build_code)
        if command[1:3] == ["image", "inspect"]:
            if self.config is None:
                return subprocess.CompletedProcess(command, 1, "", "No such image")
            return subprocess.CompletedProcess(command, 0, json.dumps([self.config]), "")
        if command[1:3] == ["image", "history"]:
            return subprocess.CompletedProcess(command, 0, "\n".join(self.steps) + "\n", "")
        if command[1:3] == ["image", "save"]:
            options["stdout"].write(saved_image(self.layers))
            return subprocess.CompletedProcess(command, 0)
        raise AssertionError("not expected: %s" % command)

    def builds(self):
        return [command for command, _options in self.calls if command[1:3] == ["buildx", "build"]]


class NamesTest(unittest.TestCase):
    def test_files_that_hold_a_secret_by_their_name(self) -> None:
        for path in ("web/.env", "web/.env.production", "api/.env.local", "x/.ssh/id_ed25519", "root/.npmrc",
                     "home/a/.aws/credentials", "root/.docker/config.json", "root/.m2/settings.xml"):
            with self.subTest(path):
                self.assertEqual(images.secrets_by_name([path]), [path])
                self.assertTrue(images.SECRET_FILES.search(path))

    def test_keys_count_in_our_own_files(self) -> None:
        for path in ("api/deploy.pem", "web/server.key", "api/store.p12", "api/keys.jks", "web/.git/config"):
            with self.subTest(path):
                self.assertEqual(images.secrets_by_name([path]), [path])
                self.assertFalse(images.SECRET_FILES.search(path))

    def test_what_is_no_secret(self) -> None:
        paths = ["web/.env.example", ".env.example", "api/mvnw", "web/src/keys.ts", "web/src/lib/env.ts",
                 "api/src/main/java/KeyRing.java", "web/environment.md"]
        self.assertEqual(images.secrets_by_name(paths), [])


class ContextTest(unittest.TestCase):
    def setUp(self) -> None:
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.root = a_repository(Path(self.folder.name))

    def test_docker_gets_what_git_knows_and_nothing_that_it_ignores(self) -> None:
        (self.root / "api" / ".env").write_text("POLLUXKART_DATABASE_APP_PASSWORD=real\n")
        (self.root / "api" / "node_modules").mkdir()
        (self.root / "api" / "node_modules" / "x.js").write_text("1\n")
        (self.root / "api" / "New.java").write_text("class New {}\n")
        (self.root / "api" / "src" / "Main.java").unlink()

        sent = names_in(images.context(self.root, "api", COMMIT_TIME))

        # A new file goes too, so that a test builds what a person is working on, and a deleted one does not.
        self.assertEqual(sorted(sent), ["Dockerfile", "New.java", "mvnw"])

    def test_every_file_has_one_owner_and_time_and_keeps_only_whether_it_runs(self) -> None:
        sent = names_in(images.context(self.root, "api", COMMIT_TIME))
        self.assertEqual({(m.uid, m.gid, m.mtime) for m in sent.values()}, {(0, 0, COMMIT_TIME)})
        self.assertEqual(sent["mvnw"].mode, 0o755)
        self.assertEqual(sent["Dockerfile"].mode, 0o644)
        self.assertEqual(images.context(self.root, "api", COMMIT_TIME), images.context(self.root, "api", COMMIT_TIME))

    def test_a_file_that_looks_like_a_secret_stops_the_build_before_docker_sees_it(self) -> None:
        (self.root / "api" / "src" / "deploy.pem").write_text(made_up_key())
        with self.assertRaises(images.Refused) as refused:
            images.context(self.root, "api", COMMIT_TIME)
        self.assertIn("api/src/deploy.pem", str(refused.exception))
        self.assertNotIn("MADE", str(refused.exception))

    def test_a_folder_without_its_dockerfile_is_refused(self) -> None:
        (self.root / "web" / "Dockerfile").unlink()
        with self.assertRaises(images.Refused):
            images.context(self.root, "web", COMMIT_TIME)


class ReleaseTest(unittest.TestCase):
    def setUp(self) -> None:
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.root = a_repository(Path(self.folder.name))
        self.commit = subprocess.run(["git", "rev-parse", "HEAD"], cwd=self.root, capture_output=True, text=True).stdout.strip()

    def release(self, docker: FakeDocker):
        out = io.StringIO()
        error = io.StringIO()
        old = sys.stderr
        sys.stderr = error
        try:
            code = images.release(self.root, run=docker, out=out)
        finally:
            sys.stderr = old
        return code, out.getvalue(), error.getvalue()

    def test_both_images_are_named_after_the_commit_and_built_for_arm_from_the_newest_bases(self) -> None:
        docker = FakeDocker(config=None)
        self.release(docker)
        builds = docker.builds()
        self.assertEqual(len(builds), 2)
        for program, command in zip(images.PROGRAMS, builds):
            with self.subTest(program):
                self.assertEqual(command[command.index("--tag") + 1], "polluxkart-%s:%s" % (program, self.commit))
                self.assertEqual(command[command.index("--platform") + 1], "linux/arm64")
                self.assertIn("%s=%s" % (images.REVISION, self.commit), command)
                self.assertIn("--pull", command)
                # The newest repairs of the system, also when the base has not changed since the last build.
                self.assertEqual(command[command.index("--no-cache-filter") + 1], "runtime")
                self.assertEqual(command[-1], "-")
        sent = [names_in(options["input"]) for command, options in docker.calls if command[1:3] == ["buildx", "build"]]
        self.assertIn("mvnw", sent[0])
        self.assertIn("src/page.tsx", sent[1])

    def test_a_commit_id_is_forty_letters_and_digits(self) -> None:
        self.assertRegex(self.commit, images.COMMIT)

    def test_files_that_differ_from_the_commit_stop_it_before_anything_is_built(self) -> None:
        for change in (
            lambda: (self.root / "web" / "src" / "page.tsx").write_text("export default 2\n"),
            lambda: (self.root / "web" / "src" / "new.tsx").write_text("1\n"),
            lambda: (self.root / "api" / "src" / "Main.java").unlink(),
        ):
            with self.subTest(change):
                change()
                docker = FakeDocker()
                code, _out, error = self.release(docker)
                self.assertEqual(code, 1)
                self.assertIn("must hold exactly that commit", error)
                self.assertEqual(docker.calls, [])
                subprocess.run(["git", "checkout", "-q", "--", "."], cwd=self.root, check=True)
                for extra in (self.root / "web" / "src" / "new.tsx",):
                    extra.unlink(missing_ok=True)

    def test_a_failed_build_stops_and_checks_nothing(self) -> None:
        docker = FakeDocker(build_code=1)
        code, _out, error = self.release(docker)
        self.assertEqual(code, 1)
        self.assertIn("did not build", error)
        self.assertEqual(len(docker.builds()), 1)

    def test_an_image_that_fails_its_check_is_refused(self) -> None:
        config = good_config(self.commit)
        config["Config"]["User"] = ""
        docker = FakeDocker(config=config, layers=[layer({"web/server.js": b"1"})])
        code, _out, error = self.release(docker)
        self.assertEqual(code, 1)
        self.assertIn("may not go to a server", error)
        self.assertIn("administrator", error)

    def test_good_images_are_ready(self) -> None:
        config = good_config(self.commit)
        docker = FakeDocker(config=config, layers=[layer({"web/server.js": b"console.log(1)\n"})])
        code, out, error = self.release(docker)
        self.assertEqual((code, error), (0, ""))
        self.assertIn("polluxkart-web:%s is ready, for linux/arm64" % self.commit, out)

    def test_a_build_for_tests_takes_the_files_as_they_are_and_says_so_in_its_label(self) -> None:
        (self.root / "web" / "src" / "page.tsx").write_text("export default 2\n")
        docker = FakeDocker(config=None)
        old = sys.stderr
        sys.stderr = io.StringIO()
        try:
            images.main(["build", "--api", "a:test", "--web", "w:test"], root=self.root, run=docker)
        finally:
            sys.stderr = old
        command = docker.builds()[0]
        self.assertEqual(command[command.index("--tag") + 1], "a:test")
        self.assertIn("%s=%s-changed" % (images.REVISION, self.commit), command)
        self.assertNotIn("--pull", command)
        self.assertNotIn("--no-cache-filter", command)
        # The system's holes are judged before a release, not in each test (see the design).
        self.assertFalse([c for c, _o in docker.calls if c[0] == "osv-scanner"])

    def test_a_release_with_a_hole_that_has_a_repair_is_refused(self) -> None:
        docker = FakeDocker(config=good_config(self.commit), layers=[layer({"web/server.js": b"1\n"})],
                            holes=report(hole("openssl", "8.1", fixed={"resolute": "3.5.5-1ubuntu3.8"})))
        code, _out, error = self.release(docker)
        self.assertEqual(code, 1)
        self.assertIn("these holes have a repair that it lacks", error)
        self.assertIn("openssl 3.5.5-1ubuntu3.7  8.1  https://osv.dev/USN-1  repaired in 3.5.5-1ubuntu3.8", error)
        scans = [c for c, _o in docker.calls if c[0] == "osv-scanner"]
        self.assertEqual([c[-1] for c in scans], ["polluxkart-api:" + self.commit, "polluxkart-web:" + self.commit])

    def test_a_release_with_holes_that_nobody_has_repaired_goes_and_names_them(self) -> None:
        docker = FakeDocker(config=good_config(self.commit), layers=[layer({"web/server.js": b"1\n"})],
                            holes=report(hole("glibc", "7.8", fixed={"noble": "2.39-0ubuntu8.13"})))
        code, out, error = self.release(docker)
        self.assertEqual((code, error), (0, ""))
        self.assertIn("1 high holes that nobody has repaired yet", out)
        self.assertIn("No known high hole with a repair in either image", out)


def hole(name: str, score: str, fixed: dict, ecosystem="Ubuntu:26.04", ident="USN-1") -> dict:
    """One package as osv-scanner reports it, version 3.5.5-1ubuntu3.7 of the release resolute, with
    repairs for the releases named in fixed."""
    purl = "pkg:deb/ubuntu/%s@3.5.5-1ubuntu3.7?arch=arm64&distro=resolute" % name
    return {
        "package": {"name": name, "version": "3.5.5-1ubuntu3.7", "ecosystem": ecosystem, "purl": purl},
        "groups": [{"ids": [ident], "max_severity": score}],
        "vulnerabilities": [{
            "id": ident,
            "affected": [
                {"package": {"name": name, "ecosystem": "Ubuntu:%s:LTS" % release,
                             "purl": "pkg:deb/ubuntu/%s?arch=source&distro=%s" % (name, release)},
                 "ranges": [{"type": "ECOSYSTEM", "events": [{"introduced": "0"}, {"fixed": version}]}]}
                for release, version in fixed.items()
            ],
        }],
    }


def report(*packages: dict) -> dict:
    return {"results": [{"source": {"path": "/var/lib/dpkg/status", "type": "os"}, "packages": list(packages)}]}


class HolesTest(unittest.TestCase):
    def test_a_high_hole_with_a_repair_for_the_images_own_release_stops_it(self) -> None:
        refused, waiting = images.judge(report(hole("openssl", "8.1", fixed={"noble": "3.0.13", "resolute": "3.5.5-1ubuntu3.8"})))
        self.assertEqual(refused, ["openssl 3.5.5-1ubuntu3.7  8.1  https://osv.dev/USN-1  repaired in 3.5.5-1ubuntu3.8"])
        self.assertEqual(waiting, [])

    def test_a_repair_for_another_release_cannot_be_installed_and_stops_nothing(self) -> None:
        refused, waiting = images.judge(report(hole("glibc", "9.8", fixed={"noble": "2.39-0ubuntu8.13"})))
        self.assertEqual(refused, [])
        self.assertEqual(waiting, ["glibc 3.5.5-1ubuntu3.7  9.8  https://osv.dev/USN-1"])

    def test_the_border_of_high(self) -> None:
        for score, stops in (("7.0", True), ("6.9", False), ("10.0", True)):
            with self.subTest(score):
                refused, waiting = images.judge(report(hole("perl", score, fixed={"resolute": "5.40.1-7ubuntu0.6"})))
                self.assertEqual(bool(refused), stops)
                self.assertEqual(waiting, [])

    def test_a_hole_that_nobody_has_judged_yet_is_named_and_stops_nothing(self) -> None:
        refused, waiting = images.judge(report(hole("stdlib", "", fixed={"resolute": "1.27.4"})))
        self.assertEqual(refused, [])
        self.assertEqual(waiting, ["stdlib 3.5.5-1ubuntu3.7  not judged yet  https://osv.dev/USN-1"])

    def test_a_package_without_a_release_is_matched_by_its_ecosystem(self) -> None:
        package = hole("stdlib", "7.5", fixed={})
        package["package"]["purl"] = "pkg:golang/stdlib@1.27.3"
        package["package"]["ecosystem"] = "Go"
        package["vulnerabilities"][0]["affected"] = [
            {"package": {"name": "stdlib", "ecosystem": "Go"}, "ranges": [{"events": [{"introduced": "0"}, {"fixed": "1.27.4"}]}]},
        ]
        self.assertEqual(images.judge(report(package))[0], ["stdlib 3.5.5-1ubuntu3.7  7.5  https://osv.dev/USN-1  repaired in 1.27.4"])

    def test_osv_scanner_that_cannot_look_stops_the_release(self) -> None:
        def broken(command, **options):
            return subprocess.CompletedProcess(command, 127, "", "cannot reach the database")
        refused, _waiting = images.holes("polluxkart-api:abc", run=broken)
        self.assertEqual(refused, ["osv-scanner could not look: cannot reach the database"])


class SettingsTest(unittest.TestCase):
    def test_a_good_image(self) -> None:
        self.assertEqual(images.settings_problems(good_config("abc"), "abc"), [])

    def test_what_is_wrong_with_an_image_is_named(self) -> None:
        cases = {
            "for linux/amd64": lambda c: c.update(Architecture="amd64"),
            "administrator": lambda c: c["Config"].update(User="root"),
            "administrator ": lambda c: c["Config"].update(User="0:0"),
            "administrator  ": lambda c: c["Config"].pop("User"),
            "HEALTHCHECK": lambda c: c["Config"].pop("Healthcheck"),
            "label": lambda c: c["Config"]["Labels"].update({images.REVISION: "other"}),
            "NEXT_PUBLIC_RAZORPAY_KEY_ID": lambda c: c["Config"]["Env"].append("NEXT_PUBLIC_RAZORPAY_KEY_ID=rzp"),
            "REVALIDATE_SECRET": lambda c: c["Config"]["Env"].append("REVALIDATE_SECRET=x"),
            "POLLUXKART_DATABASE_APP_PASSWORD": lambda c: c["Config"]["Env"].append("POLLUXKART_DATABASE_APP_PASSWORD=x"),
            "POLLUXKART_NOTIFICATION_CONTENT_KEY": lambda c: c["Config"]["Env"].append("POLLUXKART_NOTIFICATION_CONTENT_KEY=x"),
        }
        for words, spoil in cases.items():
            with self.subTest(words):
                config = good_config("abc")
                spoil(config)
                problems = images.settings_problems(config, "abc")
                self.assertEqual(len(problems), 1, problems)
                self.assertIn(words.strip(), problems[0])

    def test_settings_that_only_sound_alike_are_no_secret(self) -> None:
        config = good_config("abc")
        config["Config"]["Env"] += ["JAVA_HOME=/opt/java", "KEYBOARD=us", "MONKEY=1", "NODE_ENV=production"]
        self.assertEqual(images.settings_problems(config, "abc"), [])


class HistoryTest(unittest.TestCase):
    def test_steps_that_bake_in_copy_or_hold_a_secret(self) -> None:
        made_up = ["only-for-your-own-machine-0123456789"]
        cases = {
            "ENV NEXT_PUBLIC_MEDIA=https://media.polluxkart.com": "NEXT_PUBLIC_",
            "ARG REVALIDATE_SECRET=only-for-your-own-machine-0123456789": "made-up secret",
            "COPY deploy.pem /etc/ # buildkit": "looks like a secret",
            "COPY .env.production ./ # buildkit": "looks like a secret",
            "ADD id_rsa /root/.ssh/ # buildkit": "looks like a secret",
        }
        for step, words in cases.items():
            with self.subTest(step):
                problems = images.history_problems([step], made_up)
                self.assertTrue(problems)
                self.assertIn(words, problems[0])

    def test_ordinary_steps(self) -> None:
        steps = ["COPY /web/.next ./.next # buildkit", "RUN /bin/sh -c pnpm build # buildkit", "USER 10001",
                 "COPY package.json next.config.ts ./ # buildkit", "ENV NODE_ENV=production"]
        self.assertEqual(images.history_problems(steps, ["only-for-your-own-machine"]), [])


class LayersTest(unittest.TestCase):
    def setUp(self) -> None:
        self.folder = Path(tempfile.mkdtemp())
        self.addCleanup(lambda: __import__("shutil").rmtree(self.folder))

    def read(self, layers: list, workdir="/web"):
        saved = self.folder / "image.tar"
        saved.write_bytes(saved_image(layers))
        into = self.folder / "layers"
        into.mkdir(exist_ok=True)
        return images.read_layers(saved, into, workdir), into

    def test_a_secret_that_a_later_layer_deletes_is_still_in_its_own_layer(self) -> None:
        problems, into = self.read([
            layer({"web/settings.txt": b"REVALIDATE_SECRET=only-for-your-own-machine-0123456789\n"}),
            layer({"web/.wh.settings.txt": b""}, compress=True),
        ])
        self.assertEqual(problems, [])
        self.assertEqual(
            images.contents_problems(into, ["only-for-your-own-machine-0123456789"]),
            ["1/web/settings.txt holds a made-up secret of the local shop"],
        )

    def test_files_named_like_secrets(self) -> None:
        problems, _into = self.read([
            layer({"etc/ssl/certs/public.pem": b"x", "root/.npmrc": b"x", "web/.env.production": b"x",
                   "usr/local/lib/node_modules/npm/.npmrc": b"x", "home/node/.aws/credentials": b"x"}),
            layer({"web/node_modules/x/server.key": b"x", "usr/lib/test.key": b"x"}, compress=True),
        ])
        self.assertEqual(problems, [
            "layer 1 holds root/.npmrc",
            "layer 1 holds web/.env.production",
            "layer 1 holds home/node/.aws/credentials",
            "layer 2 holds web/node_modules/x/server.key",
        ])

    def test_only_our_own_folder_is_unpacked(self) -> None:
        _problems, into = self.read([layer({"usr/bin/node": b"x", "web/server.js": b"1", "webby/x": b"2"})])
        self.assertEqual(sorted(str(p.relative_to(into)) for p in into.rglob("*") if p.is_file()), ["1/web/server.js"])

    def test_a_layer_that_cannot_be_read_stops_the_check(self) -> None:
        with self.assertRaises(images.Refused):
            self.read([b"not a tar file at all" * 100])


class CheckTest(unittest.TestCase):
    """check() with Docker played and the real gitleaks, as make images runs it."""

    def check(self, layers, config=None, steps=()):
        return images.check(images.ROOT, "polluxkart-web:abc", "abc", run=FakeDocker(
            config=config or good_config("abc"), steps=steps, layers=layers,
        ))

    def test_a_clean_image(self) -> None:
        self.assertEqual(self.check([layer({"web/server.js": b"console.log('hello')\n"})]), [])

    def test_gitleaks_finds_a_key_in_any_layer_and_never_prints_it(self) -> None:
        problems = self.check([
            layer({"web/server.js": b"1\n", "web/lib/keys.js": made_up_key().encode()}),
            layer({"web/lib/.wh.keys.js": b""}),
        ])
        self.assertEqual(len(problems), 1, problems)
        self.assertRegex(problems[0], r"^gitleaks: private-key  1/web/lib/keys\.js:1$")

    def test_the_made_up_secrets_of_the_local_shop(self) -> None:
        secret = images.made_up_secrets(images.ROOT)[0].encode()
        problems = self.check([layer({"web/.next/server/chunk.js": b"const s='" + secret + b"'\n"})])
        self.assertEqual(problems, ["1/web/.next/server/chunk.js holds a made-up secret of the local shop"])

    def test_the_settings_and_steps_are_read_too(self) -> None:
        config = good_config("abc")
        config["Config"]["Env"].append("NEXT_PUBLIC_SITE=https://polluxkart.com")
        problems = self.check([layer({"web/a.js": b"1"})], config=config, steps=["COPY a.pem /etc/ # buildkit"])
        self.assertEqual(len(problems), 2, problems)

    def test_an_image_without_a_folder_of_its_own(self) -> None:
        config = good_config("abc")
        config["Config"]["WorkingDir"] = ""
        self.assertIn("no WORKDIR", self.check([layer({"a": b"1"})], config=config)[-1])

    def test_an_image_that_is_not_there(self) -> None:
        problems = images.check(images.ROOT, "polluxkart-web:none", "abc", run=FakeDocker(config=None))
        self.assertEqual(problems, ["there is no image polluxkart-web:none"])

    def test_the_made_up_secrets_come_from_the_files_of_the_local_shop(self) -> None:
        found = images.made_up_secrets(images.ROOT)
        self.assertIn("only-for-your-own-machine-0123456789", found)
        self.assertIn("rzp_test_StandInOnly000", found)
        self.assertFalse([value for value in found if value.startswith("*") or "://" in value], found)


if __name__ == "__main__":
    unittest.main()
