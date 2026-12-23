# Test plan: E08-03 What our emails look like and say

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #103 (E08-03).
Design: [../low-level/issue-103-email-templates.md](../low-level/issue-103-email-templates.md)

## How these run

T1 runs with `make ci-api`, and T2 with `make ci-e2e` in Chromium on a phone and on a laptop, and in WebKit on an iPhone.

| Id | Case | Expected |
|---|---|---|
| T1.1 | The plain text of two emails | As written here, with the time in India and our last line |
| T1.2 | Each of the five emails | Has its subject as title, a heading, our last line, and an example in the test |
| T1.3 | What each of them loads | Nothing: no picture, no font, no style sheet |
| T1.4 | Each link | Leads to the address of this shop, so staging never leads to the real one |
| T1.5 | Each colour | Is one of the theme, compared with the website's own file, and no text is white |
| T1.6 | A name with a script, a line break with `Bcc:`, and code for the template tool | Shown as text |
| T1.7 | Every file | Has no way to put in a value as code, and no long dash |
| T2.1 | An email that arrived, opened in a browser | axe finds no barrier, it fits a phone, and the button is large enough for a thumb |
| T2.2 | Press its button | The page of the shop opens, and nothing is wrong with it either |

## Seen failing

Nine mistakes were planted one by one, and the tests of T1 noticed each:

- white text on the button, and a border in a colour that is not ours
- a picture from another website, and a style sheet
- an email without the layout, one without the last line in its plain text, and a title that is the same for all
- a button that leads nowhere
- a heading that is put in as code

**T2.1 found a mistake in the first draft.** Only the sentences were in the main region of the page, so somebody who jumps there with a screen reader missed the heading and the last line. Now the whole email is in it.

**T2.2 found a mistake in the browser tests themselves.** On the iPhone it failed in 13 of 15 runs. `look` in `web/e2e/shop.ts` measured the colours while the button of the new page was still fading into them. It now waits until the page has loaded and nothing moves any more, and 15 of 15 runs passed. This holds for every browser test.

**The full check found one in `web/tests/addresses.test.ts`,** which has nothing to do with emails. The test stopped reading what the website prints as soon as it knew the address, and the website then died on its next line: in 37 of 40 starts, when it printed them apart. The test now reads on, and 40 of 40 starts worked.

**Once, the whole shop did not answer at its address with http,** and everything that uses it failed, T2.2 too. The reason is not known for certain, and 30 more starts of the door worked. `infra/compose/test_stack.py` had one weakness that looks exactly like this: it chose ports that another program already used on `::1`, the other address of localhost. It does not any more. If the door is dead again, the test says so at once, and names where the connection ends.

White text on the button needs the test in T1.5. The browser tests let white on teal pass, because the website keeps it until #48 is answered.
**Revised 2026-12-23:** the browser tests refuse white on teal since the owner chose dark text on teal (#48), and T1.5 stays as a second guard.

## Not covered

- Gmail, Outlook and Apple Mail. They change emails in their own ways, and need a real email (#89).
