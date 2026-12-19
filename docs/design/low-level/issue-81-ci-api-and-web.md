# E05-05 The backend and the whole shop in `make ci`

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `tools/checks/` and `.github/workflows/`. Waiting for review.**
Ticket: #81 (E05-05), part of epic #15.
Test plan: [../test/issue-81-ci-api-and-web.md](../test/issue-81-ci-api-and-web.md)

## Words used below

- **Workflow:** a file that tells GitHub what to run on its own computers.
- **Library:** a program part that somebody else wrote, and that ours uses.
- **SBOM** (software bill of materials): a file that lists every library of a program with its exact name and version.

## What was already decided

- Every pull request passes `make ci` on the developer's machine. GitHub runs the same checks at a release and by hand (owner decision, 2026-09-16, [decisions.md](../../platform/decisions.md)).

## The change

| Check | Command | What it does |
|---|---|---|
| `api-tests` | `make ci-api` | Builds the backend and runs all its tests |
| `api-vulnerabilities` | `make ci-api` | Looks up its libraries in a public list of known security holes |
| `shop-tests` | `make ci-e2e` | Starts the whole shop in containers and asks it as a browser would (#77) |

`make ci` now runs all 21 checks. Two new workflows, `api` and `e2e`, run the same commands on GitHub, without any secret.

### Looking for holes in the right place

The obvious way is to let the scanner look at the program's jar files. It does not work:
it guesses a library's name from the file, and was wrong for 61 of 124, among them Tomcat, Spring and the PostgreSQL driver.
A wrong name is in no list of holes, so the check would have been green for ever.

So the build writes an SBOM, where Maven itself names the libraries, and the scanner reads that. It recognises all 124.
The file is also part of the program, so a server's copy can be checked later.

### `make ci` is faster

The tests of `make ci` itself run it many times on copies of the repository, and each copy ran two slow groups again.
Those copies now use stand-ins. This takes 52 seconds instead of 270.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| Docker is not running | `make doctor` says "start it". The checks that need it fail |
| A hole that nobody has judged yet | Counts as high |
| No network | `api-vulnerabilities` fails, because it cannot know |

## What later tickets must do

- **E05-06 (#82):** tests in a real browser join `make ci-e2e`, and the `e2e` workflow keeps what a failed test recorded.

## Questions on the ticket, and how they were settled

The last two are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "The backend and the whole shop in `make ci`". The owner can change them.

1. **When do the hosted checks run?** At a release and by hand (owner decision, 2026-09-16).
2. **When does the whole shop start?** In every `make ci`.
3. **How long are recordings kept?** There are none yet. E05-06 decides it.
