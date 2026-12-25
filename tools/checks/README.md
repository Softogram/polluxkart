# Local checks

The Makefile is the front door. Python under `tools/checks/` does the work.

| Command | What it runs |
| --- | --- |
| `make doctor` | Is this machine missing anything the checks need? |
| `make ci` | Every light check, on the laptop. |
| `make ci-heavy` | Every heavy check, on GitHub, for the pushed commit: `ci-api` and `ci-e2e`. It waits for them. |
| `make ci-docs` | Docs checks only (the `docs` workflow). |
| `make ci-tooling` | Tooling checks only (the `tooling-tests` workflow). |
| `make ci-web` | Website checks only (the `web` workflow). |
| `make ci-api` | Backend checks only. The `api` workflow runs it on GitHub, never a laptop. |
| `make ci-e2e` | The whole shop in containers, used in real browsers. The `e2e` workflow runs it on GitHub, never a laptop. |

`make ci` keeps going after a failure and prints a summary. Ctrl+C stops the current check; later checks are listed as not run.

Python 3.10 or newer is required. Older versions print an error and exit 1 before any check runs. If Python is not installed at all, `make` itself prints `python3: command not found`; install Python 3.10 or newer first.

`oasdiff` compares two descriptions of the API and is required for the `api-changes` check, which reports a breaking change and never refuses one.

`actionlint` and ShellCheck are required for `make ci` (the `actionlint` check, and the end-to-end tests inside `checks-tests`). On GitHub's Linux machines, `tools/checks/install_linters.py` installs the pinned versions. Locally, install them with Homebrew or your package manager. `make doctor` fails if they are missing or older than the pin.

pnpm installs and runs the website's checks. They start in `web/`, because pnpm takes its own version from the folder that it is started in.

`osv-scanner` looks up the backend's libraries in a public list of known security holes, for the `api-vulnerabilities` check.
It reads the list of libraries that the build writes, because it gives half of the jar files a wrong name and would then never find anything.
A hole that is high or critical fails. An accepted one goes into `api/osv-scanner.toml`, with a date and a reason.

`hadolint` checks both Dockerfiles, for the `dockerfile-lint` check, with the rules in `.hadolint.yaml` (#86).
`images-tests` tests `tools/images/`, which builds the images and reads every layer. The real images are built and read in `shop-tests`.
`shop-name` refuses a file that writes the shop's name or web address itself, because both stand in `shop.json` (#352). `shop-name-tests` tests it.

Pinned versions live in `tools/checks/linters.py`.

## Exit codes

| Code | Meaning |
| --- | --- |
| 0 | Every selected check passed |
| 1 | At least one check failed, or Python is older than 3.10 |
| 2 | Wrong usage, such as an unknown group name |
| 130 | Stopped with Ctrl+C; checks not reached are listed as not run |

## How to add a make target

Give it a `## ` help comment on the same line, because `make help` is generated from those comments and is the full list of commands (owner decision, 2026-09-14).
A target with no help comment fails `test_claude_md.py`.
A second `## ` line below adds a second line of help, which is how a target explains an option it takes.

If the target is an everyday command, add a line for it to the "Commands" section of `CLAUDE.md` in the same pull request.
Only commands that exist are listed there, and a `make <target>` in `CLAUDE.md` that the Makefile does not define fails the checks.
## Adding a Dependabot entry when a new folder arrives

`.github/dependabot.yml` lists only GitHub Actions today, because Dependabot reports a configuration error for an ecosystem whose folder holds no dependency files.
The Docker images need no entry: they are named by their main version only, so each build takes the newest repaired one (#77).
The ticket that creates a folder with other dependencies adds its entry in the same pull request, copied from here:

```yaml
  - package-ecosystem: maven          # or npm for pnpm, or docker
    directory: /api                   # or /web, or the Dockerfile's folder
    target-branch: development
    schedule:
      interval: weekly
      day: monday
      time: "09:00"
      timezone: Asia/Kolkata
    groups:
      maven:
        patterns: ["*"]
        update-types: [minor, patch]
    ignore:
      - dependency-name: "*"
        update-types: ["version-update:semver-major"]
```

The `ignore` block keeps major versions out of Dependabot's weekly pull request, because a major version may break things and belongs in its own planned ticket (owner decision, 2026-09-14).
Security updates ignore that block, so a published vulnerability still gets a pull request even when the fix is a new major.
GitHub Actions is the exception: its majors are still proposed, so its entry has no `ignore` block.

`test_workflow_pins.py` fails if a Maven, npm or Docker entry leaves out its group or its major-version ignore, so a later ticket cannot forget them.

**A new dependency file inside `legacy/` needs a rule of its own on GitHub,** with its path written in full, such as `manifest:legacy/backend/requirements.txt`.
A wildcard does not match.
See [security.md](../../docs/platform/security.md), "Alerts from `legacy/`".

## Adding a CodeQL language when a new folder arrives

The same tickets add their language to the matrix in `.github/workflows/codeql.yml`: `java-kotlin` with `api/`, `javascript-typescript` with `web/`, both with `build-mode: none`.
A test fails if a folder exists without its language, or a language is listed without its folder.

## How to add a check

Add a row to `CHECKS` in `checks.py` with a group name.
If the group is new, add a `ci-<group>` target in the `Makefile` and one workflow job that runs `make ci-<group>`. A heavy group joins `HEAVY` in `checks.py` and `HEAVY_WORKFLOWS` in `tools/pull_requests/check.py`. The workflow of a light one stays switched off on GitHub.
`test_coverage.py` fails until all three exist.
