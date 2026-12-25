# Branch rulesets

Files in `.github/rulesets/` are the source of truth.
They name people, never numeric ids.

```
make rulesets-check                        # compare GitHub with the files
make rulesets-apply-dry-run                # print planned writes, change nothing
make rulesets-apply RULESETS=development   # development plus merge settings
make rulesets-apply                        # all three
```

`validate` runs inside `make ci` and does not talk to GitHub.

No ruleset requires a check on GitHub, because `make pr-check` asks for the heavy ones, and no check starts by itself (owner decision, 2026-12-25).
`validate` refuses one that does, since GitHub would wait for it for ever.
`apply` runs `validate` first, and writes nothing when a file breaks a rule.

Named apply still updates the four repository merge settings.

`check` compares rules, merge methods, branch targets and bypass actors.
If a field is missing because this login cannot see it, that is reported as "not visible with this login", not as a match and not as drift.
The `rulesets-drift` job is switched off on GitHub; run `make rulesets-check` with an admin login.

Changing a rule: pull request, merge, then apply the named rulesets, then `make rulesets-check`.
