# Pull request check

```
make pr-check PR=305
```

It checks one pull request on GitHub before it is merged.
Run it after `make ci` has passed, and merge only when both pass.
The process in plain words is in `docs/platform/development-process.md`.

Until 2026-12-20 these rules ran on GitHub as the "approval gate", which also asked for a label from the owner.
The owner then decided that finished work needs no label, and that checks run on the laptop only (ticket #305).
Since 2026-12-25 the heavy checks run on GitHub (ticket #385): `heavy.py` is `make ci-heavy`, which starts them and waits, and `make pr-check` refuses a pull request whose files have not passed them.

## What it checks

- The pull request links its ticket on its own line: `Plans #N` (documents only) or `Implements #N` (anything else).
- A planning pull request changes only Markdown files and does not close its ticket.
- An implementation pull request implements exactly one ticket, which is open, and closes no other ticket.
- An implementation pull request includes tests when it changes backend or frontend code.
- Pull requests by Dependabot need no ticket.
- A pull request into `main` passes only when it comes from this repository's `development` branch (a release). Ticket lines on a release are ignored.

It does not look at labels.
It does not run `make ci`, and it cannot know whether somebody did.

It reads GitHub with your own `gh` login and changes nothing.
When GitHub cannot be asked, the check fails: no answer is never a pass.

## Test it

```
python3 -m unittest discover -s tools/pull_requests -v
```

Standard library Python 3.10 or newer; nothing to install.
