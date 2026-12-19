# E05-04 Short commands for the local shop

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `Makefile` and `infra/compose/commands.py`. Waiting for review.**
Ticket: #80 (E05-04), part of epic #15.
Test plan: [../test/issue-80-make-targets.md](../test/issue-80-make-targets.md)

## Words used below

- **Worktree:** a second working copy of the same repository, in its own folder.
- **Port:** the number after the colon in `localhost:8000`. Two programs cannot use the same one.

## What was already decided

- One worktree per task (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- `make help` lists every command, and is made from the Makefile (owner decision, 2026-09-14).

## The change

| Command | What it does |
|---|---|
| `make up` | Builds what changed, starts the shop, waits until it answers, and prints its address |
| `make down` | Stops it. The data stays |
| `make db-reset` | Deletes the data, creates the tables again, and starts |
| `make gen-api` | Writes the API's description from the code, and the website's types from that |

In the usual folder the shop is at port 8000 and its database at 5433.
In a worktree, the name and the ports are made from the folder's name, so they differ between worktrees and stay the same each time.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A part does not start, or a port is taken | Docker names it, and `make up` says how to read what it wrote |
| Two folder names lead to the same port (1 in 1,000) | The second does not start. `POLLUXKART_PORT` chooses another one |
| Docker is set to work on another computer | `make db-reset` refuses. It cannot reach any other database, because it knows no address, only its own container |

## What later tickets must do

- **E05-05 (#81):** the tests of the backend and of the whole shop in `make ci`.

## Questions on the ticket, and how they were settled

Both are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "Short commands for the local shop". The owner can change them.

1. **May `make db-reset` ever work on another database?** No.
2. **Separate commands for Windows?** No, the same ones inside WSL.
