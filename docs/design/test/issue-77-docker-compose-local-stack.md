# Test plan: E05-01 The whole shop on one computer

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #77 (E05-01).
Design: [../low-level/issue-77-docker-compose-local-stack.md](../low-level/issue-77-docker-compose-local-stack.md)

## How these run

T1 runs with `python3 -m unittest discover -s infra/compose`, with Docker running. It starts a shop with its own name and ports, and removes it again.
T2 was tried by hand on macOS.

| Id | Case | Expected |
|---|---|---|
| T1.1 | The front page | Shows what the API said, so the website, the API and the database work together |
| T1.2 | `/api/v1/health` at the same address | `UP` |
| T1.3 | `/internal/revalidate` from outside, written in seven ways, with the right secret | 404. From inside, the same request works |
| T1.4 | The API's port for detailed health checks, from another container | Closed |
| T1.5 | The settings of the running API | No password that may change tables |
| T1.6 | The user of both programs | Not the administrator |
| T1.7 | A visitor who claims another address, more often than the limit allows | Is not believed. Past the door the same claim is believed, and refused in the end |
| T2.1 | T1 with a door that believes visitors and closes nothing | T1.3 and T1.7 fail |
| T2.2 | Two shops at once | Both work, and a table in one is not in the other |
| T2.3 | The website by hand, with `pnpm dev` | A changed page shows in the open browser, without loading it again |
| T2.4 | The API by hand | The pages show its answers. Once it is stopped, the door answers 502 |

## Not covered

- Linux and Windows: nobody has tried them yet. The commands are the same.
