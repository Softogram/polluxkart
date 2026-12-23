# Test plan: E02-01 Dark text on the teal buttons

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-24). Every row passed, in `make ci` and in a look at the worktree's own shop on 2026-12-23.**
Ticket: #48 (E02-01).
Design: [../low-level/issue-48-dark-text-on-teal.md](../low-level/issue-48-dark-text-on-teal.md)

## How these run

T1 and T2 run with `pnpm test` in `web/`.
T3 runs with the browser tests in `make ci-e2e`, on the Android phone, the iPhone and the laptop.
No request to the API and no database write is new.

| Id | Case | Expected |
|---|---|---|
| T1.1 | Dark text on teal, measured from the theme | About 6.91 to 1, enough for normal text |
| T1.2 | White on teal, measured from the theme | About 2.15 to 1, too low, and in neither list of allowed pairs |
| T1.3 | Every class list in `web/src` | None puts white on teal, and every pair is listed |
| T2.1 | The lint of the website with the classes of the teal button | Allowed, as a part of the theme |
| T3.1 | White text on our teal, put into a real page | axe refuses it |
| T3.2 | Dark text on our teal, put into a real page | Nothing is refused |
| T3.3 | Teal text on white, one of the four kept pairs, put into a real page | Still let through |
| T3.4 | Every page that the browser tests visit, with its teal buttons, badges and the count of the cart | axe refuses nothing |

## Planted mistakes

Each one was put into the code alone, after a run without one passed, and the tests noticed it.
On real pages, T3.1 shows that axe refuses the same pair wherever it stands.

| Mistake | Noticed by |
|---|---|
| The teal button gets white text again | T1.3 |
| The teal button gets the page's white (`text-background`) | T1.3 |
| The teal badge gets white text again | T1.3 |
| The count of the cart gets white text again | T1.3 |
| White on teal is put back into `KEPT_FOR_NOW` | T1.2 |
| `REFUSED` is emptied | Not noticed, and rightly: a pair that is not listed fails T1.3 all the same. The list makes the failure say why |

## Seen in a real browser (2026-12-23)

On the page of a product, on the Android phone and the laptop, "Add to cart" and the count of the cart showed `rgb(31, 41, 46)` on `rgb(32, 197, 181)`: the theme's dark text on its teal.
axe found no button or count among the pairs that are too faint.
