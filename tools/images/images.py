#!/usr/bin/env python3
"""Build the two images that go to the servers, and check each before anybody can send it on.

An image is a sealed bundle of a program and everything that it needs. The shop has two: the API
(every backend service in one Java program) and the website (Next.js).

    images.py build                    what make images runs: both images of the commit that is checked
                                       out, named polluxkart-api:<commit id> and polluxkart-web:<commit id>
    images.py build --api A --web W    both images of the files as they are now, under the names A and W,
                                       for tests (infra/compose/test_stack.py)
    images.py check A W                check two images that exist already

Docker gets only the files that git knows, so nothing that git ignores, such as a .env file, can reach
an image. After each build, every layer of the image is read and refused when it holds a secret.
make images also refuses an image with a known high or critical hole in its system that has a repair
(osv-scanner), and lists the holes that have none yet.

Design: docs/design/low-level/issue-86-container-images.md
"""

from __future__ import annotations

import argparse
import io
import json
import os
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools" / "secrets"))

import scan  # noqa: E402  the secret scan of the repository, with the same rules

PROGRAMS = ("api", "web")
# AWS Graviton, the servers' processors (architecture.md, section 6).
PLATFORM = "linux/arm64"
SOURCE = "https://github.com/Softogram/polluxkart"
REVISION = "org.opencontainers.image.revision"
COMMIT = re.compile(r"^[0-9a-f]{40}$")
# The last stage of each Dockerfile, which make images builds anew, with the system's newest repairs.
RUNTIME = "runtime"
# High and critical, by the score of the Common Vulnerability Scoring System, as in api_vulnerabilities.py.
HIGH = 7.0

# Files that hold a secret by their name alone. None of them may reach Docker, or lie in our own folder
# or a home folder of an image, where programs look for them. npm brings a .npmrc of its own settings.
HOMES = ("root/", "home/")
SECRET_FILES = re.compile(
    r"(^|/)("
    r"\.env(\.(?!example$)[^/]+)?"  # .env and .env.production, but not .env.example
    r"|id_(rsa|dsa|ecdsa|ed25519)[^/]*"
    r"|\.npmrc|\.netrc|\.pgpass|\.git-credentials|settings-security\.xml"
    r"|\.aws/credentials|\.docker/config\.json|\.m2/settings\.xml"
    r")$"
)
# Keys and the folders that keep them. The bases bring public certificates as .pem files, so these
# count in our own files only: what we send to Docker, and the WORKDIR of the image.
KEY_FILES = re.compile(r"(^|/)([^/]+\.(pem|key|p12|pfx|jks|keystore|p8|ppk|kdbx)|(\.git|\.ssh|\.aws|\.gnupg)/.*)$")
# Each difference between staging and production is read when the program starts. Next.js copies a
# value with this prefix into the code for browsers when it builds, so the image would hold one place.
BAKED = "NEXT_PUBLIC_"
# Words in the name of a setting that hold a secret. The image's own settings must have none.
SECRET_SETTING = re.compile(r"SECRET|PASSWORD|PASSWD|TOKEN|CREDENTIAL|PRIVATE|(^|_)KEY($|_)")
# What makes a value made up: compose.yml and the .env.example files hold those of the local shop.
MADE_UP_FILES = ("infra/compose/compose.yml", ".env.example", "web/.env.example")
MADE_UP_VALUE = re.compile(r"^\s*([A-Z0-9_]*(?:PASSWORD|SECRET|KEY)[A-Z0-9_]*)\s*[:=]\s*(?:&\S+\s+)?(\S+)\s*$")


class Refused(Exception):
    """The image may not go anywhere, and the message says why."""


# ------------------------------------------------------------------ git


def git(root: Path, *arguments: str, run=subprocess.run) -> str:
    done = run(["git", *arguments], cwd=root, capture_output=True, text=True, stdin=subprocess.DEVNULL)
    if done.returncode != 0:
        raise Refused("git %s failed: %s" % (arguments[0], (done.stderr or done.stdout).strip()))
    return done.stdout


def changes(root: Path, run=subprocess.run) -> list[str]:
    """What differs from the commit: changed, new and deleted files, also those under api/ and web/ only."""
    listed = git(root, "status", "--porcelain=v1", "--untracked-files=all", run=run)
    return [line for line in listed.splitlines() if line.strip()]


def files(root: Path, folder: str, run=subprocess.run) -> list[str]:
    """The files of one folder that git knows or would know, as they are now. Ignored ones are left out."""
    listed = git(root, "ls-files", "-z", "--cached", "--others", "--exclude-standard", "--", folder, run=run)
    found = []
    for path in listed.split("\0"):
        # A file that was deleted but not yet committed is still listed.
        if path and (root / path).is_file() and not (root / path).is_symlink():
            found.append(path)
    return sorted(set(found))


# ------------------------------------------------------------------ what goes to Docker


def secrets_by_name(paths) -> list[str]:
    return [path for path in paths if SECRET_FILES.search(path) or KEY_FILES.search(path)]


def context(root: Path, folder: str, stamp: int, run=subprocess.run) -> bytes:
    """The folder as a tar file, which is all that Docker sees of the computer. Every file gets the same
    owner and time, so two builds of one commit send the same bytes."""
    paths = files(root, folder, run=run)
    refused = secrets_by_name(paths)
    if refused:
        raise Refused(
            "these files look like secrets, and would be sent to Docker: %s\n"
            "Move them out of the repository's folder, or ask git to ignore them." % ", ".join(refused)
        )
    if not any(path == folder + "/Dockerfile" for path in paths):
        raise Refused("%s/Dockerfile is not a file that git knows" % folder)
    buffer = io.BytesIO()
    with tarfile.open(fileobj=buffer, mode="w", format=tarfile.PAX_FORMAT) as archive:
        for path in paths:
            source = root / path
            info = tarfile.TarInfo(path[len(folder) + 1:])
            info.size = source.stat().st_size
            info.mode = 0o755 if os.access(source, os.X_OK) else 0o644
            info.mtime = stamp
            with source.open("rb") as content:
                archive.addfile(info, content)
    return buffer.getvalue()


def build(root: Path, program: str, name: str, revision: str, pull: bool, run=subprocess.run) -> None:
    stamp = int(git(root, "log", "-1", "--format=%ct", run=run).strip())
    tar = context(root, program, stamp, run=run)
    command = [
        "docker", "buildx", "build", "--platform", PLATFORM, "--load",
        # Docker would add a second, empty image for them, which the servers do not use.
        "--provenance=false", "--sbom=false",
        "--label", "%s=%s" % (REVISION, revision),
        "--label", "org.opencontainers.image.source=%s" % SOURCE,
        "--tag", name,
    ]
    if pull:
        # The newest repaired version of each base, and the repairs published since, for an image that
        # goes to the servers. Builds for tests keep what they did before, and are quicker.
        command += ["--pull", "--no-cache-filter", RUNTIME]
    command.append("-")
    done = run(command, input=tar, cwd=root)
    if done.returncode != 0:
        raise Refused("the image %s did not build, see above" % name)


# ------------------------------------------------------------------ what came out


def made_up_secrets(root: Path) -> list[str]:
    """The made-up passwords and keys of the local shop. A copy of one in an image means that a file of
    settings, or a test, went in with it."""
    found = set()
    for name in MADE_UP_FILES:
        for line in (root / name).read_text().splitlines():
            matched = MADE_UP_VALUE.match(line)
            value = matched.group(2).strip("'\"") if matched else ""
            # A reference to a value above (*name), and the addresses of keys, are not secrets.
            if len(value) >= 12 and not value.startswith("*") and "://" not in value:
                found.add(value)
    return sorted(found)


def settings_problems(config: dict, revision: str) -> list[str]:
    """What the description of an image says about it: where it runs, as whom, and with what settings."""
    problems = []
    if config.get("Architecture") != "arm64" or config.get("Os") != "linux":
        problems.append("it is for %s/%s, not for %s" % (config.get("Os"), config.get("Architecture"), PLATFORM))
    inner = config.get("Config") or {}
    user = (inner.get("User") or "").split(":")[0]
    if user in ("", "0", "root"):
        problems.append("it runs as the administrator of its container (no USER, or USER root)")
    if not (inner.get("Healthcheck") or {}).get("Test"):
        problems.append("it has no HEALTHCHECK, so nobody can tell when it is ready")
    labels = inner.get("Labels") or {}
    if labels.get(REVISION) != revision:
        problems.append("its label %s is %r, not %r" % (REVISION, labels.get(REVISION), revision))
    for setting in inner.get("Env") or []:
        key = setting.split("=", 1)[0]
        if key.startswith(BAKED):
            problems.append("it has the setting %s, which Next.js bakes in when it builds" % key)
        elif SECRET_SETTING.search(key):
            problems.append("it has the setting %s, and a secret is given when it starts, never in the image" % key)
    return problems


def history_problems(steps: list[str], made_up: list[str]) -> list[str]:
    """The commands that made each layer are stored in the image, with the values of their settings."""
    problems = []
    for step in steps:
        # A file that a step copied, wherever it went, such as COPY deploy.pem /etc/.
        copied = re.match(r"^(COPY|ADD) (.*?)( # buildkit)?$", step)
        if copied and any(SECRET_FILES.search(word) or KEY_FILES.search(word) for word in copied.group(2).split()):
            problems.append("a step of its build copies a file that looks like a secret: %s" % step[:120])
        if BAKED in step:
            problems.append("a step of its build names %s: %s" % (BAKED, step[:120]))
        for value in made_up:
            if value in step:
                problems.append("a step of its build holds a made-up secret of the local shop: %s" % step[:120])
    return problems


def read_layers(saved: Path, into: Path, workdir: str) -> list[str]:
    """Unpacks every layer of an image that docker save wrote, each into a folder of its own, and returns
    what is wrong by name. A file that a later layer deletes is still in its own layer, and so it is read.
    Only our own folder, the WORKDIR, is unpacked: the bases bring thousands of files that are not ours,
    and their names are still checked."""
    problems = []
    own = workdir.strip("/") + "/"
    with tarfile.open(saved) as image:
        manifest = json.load(image.extractfile("manifest.json"))
        layers = manifest[0]["Layers"]
        for number, layer in enumerate(layers):
            member = image.extractfile(layer)
            if member is None:
                raise Refused("the image's layer %s could not be read" % layer)
            try:
                inner = tarfile.open(fileobj=member, mode="r:*")
            except tarfile.TarError as error:
                raise Refused("the image's layer %s could not be read: %s" % (layer, error))
            with inner:
                for entry in inner:
                    path = entry.name.lstrip("./")
                    ours = path.startswith(own)
                    if (SECRET_FILES.search(path) and (ours or path.startswith(HOMES))) or (
                        ours and KEY_FILES.search(path)
                    ):
                        problems.append("layer %d holds %s" % (number + 1, path))
                    if entry.isfile() and ours and not os.path.basename(path).startswith(".wh."):
                        target = into / str(number + 1) / path
                        target.parent.mkdir(parents=True, exist_ok=True)
                        with inner.extractfile(entry) as content, target.open("wb") as copy:
                            shutil.copyfileobj(content, copy)
    return problems


def contents_problems(folder: Path, made_up: list[str]) -> list[str]:
    problems = []
    encoded = [value.encode() for value in made_up]
    for path in sorted(folder.rglob("*")):
        if not path.is_file():
            continue
        data = path.read_bytes()
        for value in encoded:
            if value in data:
                problems.append("%s holds a made-up secret of the local shop" % path.relative_to(folder))
                break
    return problems


def check(root: Path, name: str, revision: str, run=subprocess.run) -> list[str]:
    """Everything that is wrong with one image that exists, as sentences. An empty list lets it go."""
    asked = run(["docker", "image", "inspect", name], capture_output=True, text=True, stdin=subprocess.DEVNULL)
    if asked.returncode != 0:
        return ["there is no image %s" % name]
    config = json.loads(asked.stdout)[0]
    made_up = made_up_secrets(root)
    problems = settings_problems(config, revision)
    steps = run(
        ["docker", "image", "history", "--no-trunc", "--format", "{{.CreatedBy}}", name],
        capture_output=True, text=True, stdin=subprocess.DEVNULL,
    ).stdout.splitlines()
    problems += history_problems(steps, made_up)
    workdir = (config.get("Config") or {}).get("WorkingDir") or ""
    if workdir in ("", "/"):
        return problems + ["it has no WORKDIR of its own, so its own files cannot be told apart"]
    temp = Path(tempfile.mkdtemp(prefix="polluxkart-image-"))
    try:
        saved = temp / "image.tar"
        with saved.open("wb") as out:
            if run(["docker", "image", "save", name], stdout=out, stdin=subprocess.DEVNULL).returncode != 0:
                return problems + ["docker could not write out the image %s" % name]
        unpacked = temp / "layers"
        unpacked.mkdir()
        problems += read_layers(saved, unpacked, workdir)
        saved.unlink()
        (unpacked / "steps.txt").write_text("\n".join(steps) + "\n" + json.dumps(config.get("Config"), indent=1))
        problems += contents_problems(unpacked, made_up)
        try:
            findings = scan._run_gitleaks(str(root), "dir", [str(unpacked)], run=run)
        except scan.ScanError as error:
            return problems + [str(error)]
        problems += ["gitleaks: " + line.strip() for line in scan.format_findings(findings, str(unpacked))]
    finally:
        shutil.rmtree(temp, ignore_errors=True)
    return problems


def distribution(package: dict) -> str:
    """The release of the system that a package belongs to, such as trixie, from its package address."""
    found = re.search(r"[?&]distro=([^&]+)", package.get("purl") or "")
    return found.group(1) if found else ""


def repairs(package: dict, ids: list[str]) -> list[str]:
    """The repaired versions for the package's own release only. A repair for another release of the
    system cannot be installed, and Debian and Ubuntu name many."""
    name, release = package["package"]["name"], distribution(package["package"])
    ecosystem = package["package"].get("ecosystem")
    found = set()
    for hole in package.get("vulnerabilities") or []:
        if hole["id"] not in ids:
            continue
        for affected in hole.get("affected") or []:
            other = affected.get("package") or {}
            same = distribution(other) == release if release else other.get("ecosystem") == ecosystem
            if other.get("name") == name and same:
                for span in affected.get("ranges") or []:
                    found |= {event["fixed"] for event in span.get("events") or [] if "fixed" in event}
    return sorted(found)


def judge(report: dict) -> tuple[list[str], list[str]]:
    """What osv-scanner found in an image: the holes that stop it, and the high ones that cannot yet."""
    refused, waiting = [], []
    for result in report.get("results") or []:
        for package in result.get("packages") or []:
            for group in package.get("groups") or []:
                score = group.get("max_severity") or ""
                high = score == "" or float(score) >= HIGH
                if not high:
                    continue
                line = "%s %s  %s  https://osv.dev/%s" % (
                    package["package"]["name"], package["package"]["version"], score or "not judged yet",
                    group["ids"][0],
                )
                repaired = repairs(package, group["ids"])
                if repaired and score:
                    refused.append("%s  repaired in %s" % (line, ", ".join(repaired)))
                else:
                    waiting.append(line)
    return sorted(set(refused)), sorted(set(waiting))


def holes(name: str, run=subprocess.run) -> tuple[list[str], list[str]]:
    asked = run(["osv-scanner", "scan", "image", "--format", "json", name],
                capture_output=True, text=True, stdin=subprocess.DEVNULL)
    if asked.returncode == 0:
        return [], []
    # 1 means that it found something. Everything else means that it could not look.
    if asked.returncode != 1:
        return ["osv-scanner could not look: %s" % (asked.stderr or "")[-500:].strip()], []
    return judge(json.loads(asked.stdout))


# ------------------------------------------------------------------ the commands


def release(root: Path, run=subprocess.run, out=sys.stdout) -> int:
    """make images: the images of the commit that is checked out, named after it."""
    changed = changes(root, run=run)
    if changed:
        sys.stderr.write(
            "An image named after a commit must hold exactly that commit, and these files differ from it:\n  %s\n"
            "Commit them, or move them out of the way, and run make images again.\n" % "\n  ".join(changed[:20])
        )
        return 1
    commit = git(root, "rev-parse", "HEAD", run=run).strip()
    names = {program: "polluxkart-%s:%s" % (program, commit) for program in PROGRAMS}
    code = make(root, names, commit, pull=True, run=run, out=out)
    return code or scanned(names, run=run, out=out)


def scanned(names: dict, run=subprocess.run, out=sys.stdout) -> int:
    """The known holes of each image's system, before it may go to a server (delegated choice, 2026-12-22)."""
    failed = False
    for program in PROGRAMS:
        refused, waiting = holes(names[program], run=run)
        if waiting:
            out.write("%s has %d high holes that nobody has repaired yet, which do not stop it:\n  %s\n"
                      % (names[program], len(waiting), "\n  ".join(waiting)))
        if refused:
            failed = True
            sys.stderr.write("%s may not go to a server, because these holes have a repair that it lacks:\n  %s\n"
                             "Run make images again, which takes the newest repairs.\n"
                             % (names[program], "\n  ".join(refused)))
    if not failed:
        out.write("No known high hole with a repair in either image\n")
    return 1 if failed else 0


def make(root: Path, names: dict, revision: str, pull: bool, run=subprocess.run, out=sys.stdout) -> int:
    try:
        for program in PROGRAMS:
            build(root, program, names[program], revision, pull, run=run)
    except Refused as error:
        sys.stderr.write("%s\n" % error)
        return 1
    return report(root, names, revision, run=run, out=out)


def report(root: Path, names: dict, revision: str, run=subprocess.run, out=sys.stdout) -> int:
    failed = False
    for program in PROGRAMS:
        problems = check(root, names[program], revision, run=run)
        if problems:
            failed = True
            sys.stderr.write("%s may not go to a server:\n  %s\n" % (names[program], "\n  ".join(problems)))
        else:
            out.write("%s is ready, for %s\n" % (names[program], PLATFORM))
    return 1 if failed else 0


def revision_now(root: Path, run=subprocess.run) -> str:
    """The commit, and a mark when the files differ from it, so that a label never claims too much."""
    commit = git(root, "rev-parse", "HEAD", run=run).strip()
    return commit + ("-changed" if changes(root, run=run) else "")


def main(argv=None, root: Path = ROOT, run=subprocess.run) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    commands = parser.add_subparsers(dest="command", required=True)
    built = commands.add_parser("build")
    built.add_argument("--api")
    built.add_argument("--web")
    checked = commands.add_parser("check")
    checked.add_argument("api")
    checked.add_argument("web")
    checked.add_argument("--revision")
    arguments = parser.parse_args(argv)
    if arguments.command == "check":
        return report(root, {"api": arguments.api, "web": arguments.web},
                      arguments.revision or revision_now(root, run=run), run=run)
    if arguments.api is None and arguments.web is None:
        return release(root, run=run)
    if not (arguments.api and arguments.web):
        parser.error("give both --api and --web, or neither")
    return make(root, {"api": arguments.api, "web": arguments.web}, revision_now(root, run=run), pull=False, run=run)


if __name__ == "__main__":
    sys.exit(main())
