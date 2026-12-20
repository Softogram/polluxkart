# Test plan: E05-04 Short commands for the local shop

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #80 (E05-04).
Design: [../low-level/issue-80-make-targets.md](../low-level/issue-80-make-targets.md)

## How these run

T1 runs with `python3 -m unittest discover -s infra/compose`. T2 was run by hand, in a worktree.

| Id | Case | Expected |
|---|---|---|
| T1.1 | The usual folder | Ports 8000 and 5433, as the documents say |
| T1.2 | Two worktrees, one with odd characters in its name | Different names and ports, the same ones each time |
| T1.3 | A person has set a name or port | It is used |
| T1.4 | A start that fails | No address is printed, but how to find the cause |
| T1.5 | `make db-reset` while Docker works on another computer | Nothing is deleted |
| T2.1 | `make up`, a new table, `make down`, `make up` | The table is still there |
| T2.2 | `make db-reset` | The table is gone, and the shop's own tables exist |
| T2.3 | A taken port | Fails and names the port |
| T2.4 | A new field in an answer of the API, then `make gen-api` | It appears in the description and in the website's types. Taken away again, both files are as before |
