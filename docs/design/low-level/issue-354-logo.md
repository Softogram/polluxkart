# E02-08 The power p, the shop's new logo

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-24).**
Ticket: #354 (E02-08), part of epic #12.
Test plan: [../test/issue-354-logo.md](../test/issue-354-logo.md)
It supersedes the drawing and the icons of [issue-51-logo.md](issue-51-logo.md) (#51).
The sizes, the words beside the drawing and the rules for screen readers of #51 stay.

## Words used below

- **SVG:** a picture written as shapes, so it is sharp at every size.
- **PNG:** a picture written as dots, the kind that every email app and every phone can show.
- **Form:** one way of colouring the same drawing, for one kind of background.
- **Inline picture:** a picture that travels inside the email itself, as a part of it, and is shown where the email's HTML names it. HTML is the language that web pages and most emails are written in. The email names the picture by a `cid:` address, a name that points to a part of the same email.
- **Token:** a named colour of the theme, such as `--primary`, in `web/src/styles/globals.css`.

## What was decided

- **The owner chose the power p on 2026-12-24**, option A of the second round of designs, in their words "i like option A" ([decisions.md](../../platform/decisions.md), "The power p is the logo").
- Only the logo changes. The colours, the fonts, the theme and the layout stay exactly as they are (owner decision, 2026-09-13).
- The words beside it stay: the shop's name from `shop.json` in Space Grotesk bold, "Pollux" in `--foreground` and "Kart" in `--primary` (#352).

## The drawing

The letter p is drawn as a power button: an open ring with a stem down from its left side.
The dot in the ring's gap is the star Pollux, switched on.

On a grid of 64 by 64:

| Part | Shape |
|---|---|
| Tile | A square from 4 to 60 with corners of radius 14 |
| Ring | A circle round (35, 26) with radius 12, open at the top, drawn with a line 7 wide and round ends |
| Stem | A line from (23, 26) down to (23, 51), 7 wide, round ends |
| Dot | A circle at (35, 14) with radius 3.3 |

It is drawn once, by `LogoPicture` in `web/src/components/brand/Logo.tsx`.
It has no gradients and names nothing inside itself, so any number of copies can stand on one page.
The first version's logo named its gradients, and one copy could take another's colours (#51); that cannot happen any more.

### Its forms

Every colour is a token that the theme already has. No colour was added.

| Form | Where | Behind the p | The p | The dot |
|---|---|---|---|---|
| `tile` | The header, the footer, admin, the browser tab, emails, the preview of a link, Razorpay's payment window (#378) | A tile in `--foreground` | `--primary` | `--accent` |
| `square` | The icon on an iPhone's home screen | The tile's square, without round corners | `--primary` | `--accent` |
| `onDark` | On a dark band, where the tile would vanish | Nothing | `--primary` | `--accent` |
| `onWhite` | On white, without the tile | Nothing | `--foreground` | `--primary` |
| `oneColour` | The invoice, and print | Nothing | `--foreground` | `--foreground` |

The four forms of the owner's choice are in `docs/design/brand/`, as the owner saw them:

| Tile | On a dark band | On white | One colour |
|---|---|---|---|
| ![The power p on its tile](../brand/power-p-tile.svg) | ![The power p for a dark band](../brand/power-p-on-dark.svg) | ![The power p on white](../brand/power-p-on-white.svg) | ![The power p in one colour](../brand/power-p-one-colour.svg) |

The `square` form exists because an iPhone rounds an icon's corners itself and paints anything see-through black.
The tile's own round corners would leave thin dark slivers there.

## Where it stands

| Place | How | File |
|---|---|---|
| Header, footer, admin | `Logo`, the tile beside the name, in the first version's four sizes | `web/src/components/brand/Logo.tsx` |
| Preview picture of a link (WhatsApp) | Painted from `LogoPicture` while the website is built | `web/src/app/opengraph-image.tsx` |
| Browser tab | An SVG file, the tile | `web/src/app/icon.svg` |
| iPhone's home screen | Painted from `LogoPicture` while the website is built, the square form, 180 by 180 | `web/src/app/apple-icon.tsx` |
| Every email | A PNG of the tile, 108 by 108, shown 36 by 36 beside the name, inside the email | `api/notification/src/main/resources/pictures/logo.png` |
| Razorpay's payment window (#378) | A PNG of the tile, 192 by 192, as text inside the window's options | `web/src/lib/logo-for-razorpay.ts` |
| The page shown while the shop cannot sell | The tile above its words, and the tile as the icon of its tab, both inside the page | `ops/maintenance/index.html` |
| The four forms for people and later tickets | SVG files | `docs/design/brand/` |

The iPhone's icon was a picture file before.
It is painted now, like the preview of a link, so it cannot fall behind the drawing.

### One drawing, and copies that cannot fall behind

Some places cannot draw the logo themselves: a file that a browser reads, the API, which is built from its own folder, and documents.
They hold a copy, and every copy is made from the one drawing:

- `make logo` writes every copy again, after a change of the drawing.
  It runs `web/tests/logo-files.test.tsx` with `WRITE_LOGO=1`.
- Without that setting, the same test compares every copy with the drawing, byte for byte, and fails with "run make logo" when one differs.
  It is part of `pnpm test`, so `make ci` refuses a copy that fell behind.
- The PNG is painted by the painter of `next/og`, the one that paints the preview of a link.
  Its program is the same on every computer, so the same drawing gives the same bytes.
  A new version of Next.js may paint a few dots differently; then the test fails, and `make logo` paints it again.

### The logo in emails

Emails load nothing, so that nobody learns when an email was opened (delegated choice of 2026-12-20, "What our emails look like and say").
The logo keeps that promise by travelling inside each email as an inline picture.

- `layout.html` shows it with `<img src="cid:logo" width="36" height="36" alt="">`.
  Its text is empty, because the shop's name stands beside it as text, and a screen reader would otherwise say the name twice.
- `EmailLogo` (`api/notification/.../transport/`) reads the PNG once and gives each sender a copy.
- `SesEmailSender` hands it to Amazon SES as an attachment that is inline, with the content id `logo` and the name `logo.png`.
- `SmtpEmailSender` puts it into the email beside the HTML (MIME `multipart/related`, the standard way to send a picture with the text that shows it), for the fake inbox on our own computers.
- Every email carries it, about 3 KB, because every email has the same layout.
- The plain text of an email is unchanged.

Gmail, Outlook and Apple Mail show inline pictures without asking, also where they block pictures from the internet.
Nobody has looked at a real email in them yet: #89 does.
An app that cannot show them shows the shop's name, which stands beside the picture as text.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| Two or more logos on one page, such as a hidden one in the header | Each draws its own shapes, and none can take another's colours |
| The drawing changes and nobody runs `make logo` | `make ci` fails and names the copy |
| The PNG of the emails is missing from the API's files | `EmailLogo` fails when the notification service starts, never in the middle of sending |
| An email app that blocks every picture | The name beside it, in its two colours, still says whose email it is |
| An email app that lists the inline picture as a file too | The email still reads right; the picture is called `logo.png` |
| A shopper's name that holds `cid:logo` | It is text, escaped, and changes nothing |
| Another name in `shop.json` | The drawing holds no letter of the name, so nothing of the logo changes. Only the words beside it do |
| A picture from the first version that a test compared with | Only the words and sizes are still compared with `legacy/frontend/src/components/brand/Logo.jsx` |

## What later tickets must do

- **#156 (the invoice as a PDF): done** in [issue-156-invoice-pdf-download.md](issue-156-invoice-pdf-download.md) (2026-12-25), as a PNG. It was asked to take the `oneColour` form.
  Add its file to `COPIES` in `web/tests/logo-files.test.tsx`, as a copy in the invoice service's resources, and run `make logo`.
  OpenHTMLtoPDF, the program that #156 plans for making PDFs, reads SVG only with an extra library, so a PNG may be simpler there.
- **Razorpay's payment window: done** in [issue-378-razorpay-logo.md](issue-378-razorpay-logo.md) (#378, 2026-12-25).
  It shows the tile next to the shop's name, through its option `image`.
- **#89 (real email):** look at the logo of a real email in Gmail, Outlook and on an iPhone.
- **E19-06 (deleting `legacy/`):** `Logo.test.tsx` still reads `legacy/frontend/src/components/brand/Logo.jsx`. Move what it compares next to the test first.
- **A dark band, or a page on white without the tile:** use `LogoPicture` with `onDark` or `onWhite`, never a new colour.
- **The maintenance page that is online now:** this change writes the power p into `ops/maintenance/index.html`, but nothing here uploads it. The page online keeps the first logo until the owner, or a ticket that the owner allows, uploads it again.

## Questions on the ticket, and how they were settled

The pick is the owner's.
The rest are delegated choices (2026-12-24), in [decisions.md](../../platform/decisions.md), "The power p is the logo".

1. **Which form stands in the header?** The tile, as the owner's sheet showed it.
2. **How does an email show a picture and still load nothing?** Inside the email, as an inline picture. Also possible: a picture on the shop's server, which tells the shop when an email was opened and is blocked by many apps; or the name alone, as before, which leaves out the logo that the owner asked for in emails.
3. **How does the iPhone's icon stay the drawing?** It is painted while the website is built, from the square form. Also possible: a PNG file in the repository, which needs a check of its own.
4. **What keeps the other copies in step?** `make logo`, and a test that compares each copy with the drawing.
