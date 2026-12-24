# Test plan: E02-08 The power p, the shop's new logo

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-24). Every row passed.**
Ticket: #354 (E02-08).
Design: [../low-level/issue-354-logo.md](../low-level/issue-354-logo.md)
It replaces the rows G1.1 and G2.1 of [issue-51-logo.md](issue-51-logo.md), which compared the drawing and the tab's icon with the first version's.

## How these run

- L1 and L2 run with `pnpm test` in `web/`: `web/src/components/brand/Logo.test.tsx`, `web/src/components/store/ShopFrame.test.tsx`, `web/tests/logo-files.test.tsx` and `web/src/test/png.test.ts`.
- L3 runs in `web/tests/addresses.test.ts`, which builds the website and asks it as a browser does.
- L4 runs with `./mvnw -B verify` in `api/`: `EmailTemplatesTest`, `SesEmailSenderTest` and `SmtpEmailSenderTest` in `api/notification`.
- L5 runs with the browser tests in `make ci-e2e`, on the Android phone, the iPhone and the laptop, against the whole shop and its fake inbox.

Pictures are read dot by dot with `web/src/test/png.ts`, so a test sees what the painter really painted, not only what it was asked for.
No request to the API and no database write is new.

| Id | Case | Expected |
|---|---|---|
| L1.1 | `Logo` in its four sizes, with and without the name | The first version's sizes and words, the drawing apart |
| L1.2 | The drawing in `Logo` | The power p on its tile |
| L1.3 | Two logos and every form on one page | No `id`, no `url(` and no `href` anywhere, so no copy can take another's colours |
| L1.4 | What a screen reader gets | The shop's name once, with or without the words |
| L1.5 | Each of the five forms | The tile in `--foreground`, the p and the dot in the tokens of the owner's choice, each equal to its value in `globals.css` |
| L1.6 | The list of forms | Every form has a row in L1.5 |
| L1.7 | The square form | It fills its picture, with no round corners |
| L1.8 | The header and the footer of the shop, in `ShopFrame.test.tsx` | Each shows the name and draws the power p in four shapes, with nothing named inside it, and no two elements of the page share an `id` |
| L2.1 | Each copy: the tab's icon, the email's PNG, the four SVGs of the docs, the maintenance page | Byte for byte what the drawing makes now; "run make logo" when not |
| L2.2 | The four forms of the docs | The owner's four files of 2026-12-24, byte for byte |
| L2.3 | The email's PNG | 108 by 108 |
| L2.4 | The email's PNG, dot by dot | See-through outside the round corners; the tile, the stem, the ring and the dot in their colours |
| L2.5 | The iPhone's icon, dot by dot | A PNG of 180 by 180, its four corners solid `--foreground`, the stem and the dot in their colours |
| L2.6 | The maintenance page | Exactly one drawing, the tile, and exactly one icon for its tab, the tile inside the page |
| L2.7 | `readPng`, the reader of pictures that L2.4 and L2.5 use, in `web/src/test/png.test.ts` | It reads rows written as they are and rows that add the byte to their left, the two kinds that the painter writes; it refuses any other kind of row, any other kind of picture and a file that is no picture |
| L3.1 | The icon of the browser tab, asked of the built website | The file `icon.svg` |
| L3.2 | The icon for iPhones, asked of the built website | A PNG of 180 by 180 |
| L4.1 | Every email | Its only `src=` is `cid:logo`, at 36 by 36 with an empty text; nothing is loaded |
| L4.2 | What goes to Amazon SES | The texts as before, and one inline attachment: `logo.png`, `image/png`, content id `logo`, the PNG's bytes |
| L4.3 | What goes to the fake inbox (SMTP) | One picture part, `image/png` named `logo.png`, `Content-ID: <logo>`, inline, beside the HTML in `multipart/related`, the PNG's bytes |
| L4.4 | The texts in the SMTP email | The plain text and the HTML, unchanged, and the subject |
| L4.5 | The PNG that each email gets | A copy, so that changing one changes nothing for the next |
| L5.1 | The first email of a new shopper, in the fake inbox | One inline picture, `logo`, `image/png`, `logo.png` |
| L5.2 | That email, shown as an email app shows it | Its one picture loads, 108 dots wide, and axe refuses nothing |

## Planted mistakes

Each one was put alone into a copy of the code, after a run without one passed, and the tests named here failed.
None went unnoticed.
The browser tests of L5 ran against the real shop, without a planted mistake.

| Mistake | Noticed by |
|---|---|
| The p in `--foreground` on the tile | L1.5, L2.1, L2.2 |
| The dot in `--primary` on the tile | L1.5, L2.1, L2.2 |
| The tile in `--primary-dark`, a colour of the theme that the owner did not choose for it | L1.5, L2.1, L2.2, L2.5 |
| A colour that is no token, one step off the teal | L1.5, L2.1, L2.2, L2.5 |
| The stem 6 wide | L2.1, L2.2 |
| The ring open at the bottom, the other arc of its circle | L2.1, L2.2 |
| The dot moved up by one | L2.1, L2.2 |
| On white with a teal p | L1.5, L2.1, L2.2 |
| One colour with a teal dot | L1.5, L2.1, L2.2 |
| On a dark band, with the tile behind | L1.5, L2.1, L2.2 |
| The square form with round corners | L1.7, L2.5 |
| The square form shows the whole grid, with a see-through edge | L1.7, L2.5 |
| The drawing names a part of itself with an `id` | L1.3, L1.8, L2.1, L2.2 |
| `Logo` draws another form than the tile | L1.2, L1.8 |
| `Logo` without its name for screen readers | L1.4 |
| `Logo` drawn at another size | L1.1 |
| The footer's logo without the name | L1.8 |
| The iPhone's icon painted from the tile | L2.5 |
| The iPhone's icon at 192 by 192 | L2.5 |
| The tab's icon left behind after a change of the drawing | L2.1 |
| The docs' tile left behind | L2.1 |
| The maintenance page with another logo | L2.1 |
| The maintenance page with two drawings | L2.1 |
| The maintenance page's tab icon left behind | L2.1 |
| The reader of pictures forgets the byte to the left | L2.4, L2.5, L2.7 |
| The reader reads any kind of row as one written as it is | L2.7 |
| The reader reads any kind of picture | L2.7 |
| The email names another picture | L4.1 |
| The email loads the logo from the shop's server | L4.1 |
| The email shows the picture at another size | L4.1 |
| The picture has a text, which would be read out beside the name | L4.1 |
| The SES email without the picture | L4.2 |
| The picture to SES as a file to save, not inline | L4.2 |
| SES names the picture otherwise than the email does | L4.2 |
| The SMTP email without the picture | L4.3 |
| SMTP names the picture otherwise than the email does | L4.3 |
| SMTP puts the picture among files, not beside the HTML | L4.3 |
| The SMTP email without its plain text | L4.4 |
| `EmailLogo.picture()` gives out its own bytes | L4.5 |
