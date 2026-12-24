# E02-09 The shop's name and web address in one setting each

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-23), in `shop.json`, `tools/shop/`, `web/src/lib/shop.ts` and `api/shared-kernel/`.**
Ticket: #352 (E02-09), part of epic #12.
Test plan: [../test/issue-352-name-and-address.md](../test/issue-352-name-and-address.md)

**Revised 2026-12-23 (#365):** the owner kept the name PolluxKart and the address `polluxkart.com`, so `shop.json` holds `https://polluxkart.com`.
This document says what was built before that decision.

## Words used below

- **The setting:** the file `shop.json` at the top of the repository, with the shop's name and its web address.
- **The address of the real shop:** the one that shoppers will type, such as `https://example.com`.
- **A copy of the shop:** the same program running somewhere else, such as on a laptop, or as staging, the place where a release is tried first.
- **Public address of a copy:** where that one runs, set as `SITE_PUBLIC_URL` for the website and `POLLUXKART_SITE_PUBLIC_URL` for the API.
- **Constant:** a value that is written into the program when it is built, and stays the same while it runs.
- **Structured data:** a description of a product inside its page that search engines read.
- **Preview picture:** the picture that WhatsApp shows with a link that somebody sent.
- **`.example`:** an ending that an internet standard (RFC 2606) keeps free for examples, so nobody can ever own an address with it.

## What was already decided before this document

- **The shop gets a new name and a new address before launch,** neither chosen yet, and only the name and the logo change ([decisions.md](../../platform/decisions.md), "A new name, a new address and a new AWS account", 2026-12-22).
- **Names that shoppers never see keep "polluxkart"**: the repository, packages, settings, databases and containers.
- **The owner chooses the name in #353, and a logo in #354.** Neither is built here.
- **Only the real shop is listed by search engines** (#74).
- **The logo stays exactly as it is** until the owner picks another one (#51).

## Why

"PolluxKart" stood in about 60 files of the website, in most emails and in a few answers of the API.
Whoever changed it by hand would miss one, and a shopper would read the old name after the shop has a new one.
`polluxkart.com` is worse than a wrong word: it runs out, and then anybody can buy it and stand behind a link of ours.

## The change

### One file

```json
{
  "name": "PolluxKart",
  "address": "https://polluxkart.example"
}
```

The API and the website are built into images from their own folders alone, `api/` and `web/`, so neither can read a file outside its folder.
`make shop` writes a copy into each, `api/shared-kernel/src/main/java/com/polluxkart/shared/OurShop.java` and `web/src/lib/shop.ts`.
Nobody changes a copy by hand, and `make ci` refuses one that is behind.

**Constants, and not settings of a server.**
The name is the same on a laptop, on staging and in the real shop.
As a constant it travels with the commit, so no server can show another name because somebody forgot to set it there.
Parts of the website that run in the browser have it too, without asking the server.

### The address, and today's stand-in

There are two addresses, and they answer two questions:

| Question | Where it stands | On a laptop | Staging | The real shop |
|---|---|---|---|---|
| Where does this copy run? | `SITE_PUBLIC_URL`, `POLLUXKART_SITE_PUBLIC_URL` | `http://localhost:8000` | its own address | the same as in `shop.json` |
| Where is the real shop? | `shop.json` | the same everywhere | the same everywhere | the same everywhere |

Links in emails, the main address of a page, the sitemap and the preview picture use the first, as before, so they always lead to the copy that wrote them.
Two things use the second:

- **`robots.ts`** lets search engines in only where both are equal.
- **The `type` of an error answer** (`ProblemResponses`), which names the kind of problem and opens nothing. One kind of problem has one name, on every copy.

Until the owner has bought the new address, `shop.json` holds `https://polluxkart.example`.
Nobody can own it, so no copy can be listed by accident, and nothing leads to a stranger once `polluxkart.com` has run out.
The ticket had proposed the address of a laptop as today's value. That would have let search engines into any laptop's copy, so it stays the value of `SITE_PUBLIC_URL` alone.

### What takes the name

| Where | How |
|---|---|
| Pages, titles, descriptions, previews, structured data, messages of failures | `SHOP_NAME` from `@/lib/shop` |
| The logo in the header, the footer and admin | `SHOP_NAME_IN_COLOURS`: the second part has the second colour and begins at the last capital letter, "Pollux" and "Kart". A name with no capital after the first letter has one colour. |
| The preview picture | Painted when the website is built, in `web/src/app/opengraph-image.tsx`, with the drawing of `Logo.tsx`. The picture file that it replaces held the old name, and no program could have found it there. |
| The file of a shopper's own data | The name in small letters: `polluxkart-my-data-2026-12-23.json` |
| Emails | `${shop}`, and the two parts of the logo in `parts/layout.html` |
| The sender of emails | `OurShop.NAME` in `Sender` |
| A shopper's copy of their data | `OurShop.NAME` in `DataExport` |
| Order numbers | `OurShop.LETTERS`: the first two capital letters of the name, or its first two letters. "PolluxKart" gives `PK`, as before. |

**The app that shows an admin's codes keeps showing the address that the admin typed,** such as `localhost`, and not the shop's name (#97).
It follows the address without a setting, and somebody who is an admin of staging and of the real shop can tell the two entries apart.

**The database accepts any two capital letters in an order number.**
It asked for `PK` before, so the first order under a new name would have been refused.
`V20261222210000__order_number_letters.sql` changes that one rule. No number changes.

### What a name may look like

Words of letters and digits, with a space, `&` or `-` between them, two letters at least and 16 characters at most.
So the name needs no care in an email's sender or in code, and it fits into the preview picture also in the widest letters.
A name outside of this is refused with a sentence that says so. Whoever needs one looks at those places first.

### The check

`shop-name` in `make ci` runs `tools/shop/shop.py check`. It reads every file of `web/` and of `api/*/src/main/` that git knows, and refuses:

1. a copy that is not what `shop.json` says;
2. today's name or address in any other file;
3. the first name and address, "PolluxKart" and `polluxkart.com`, for ever, so that old text cannot come back with a copied line;
4. "a" before the name, once the name begins with a vowel, because "a Orbit account" is wrong.

Tests, Markdown and names of code are not counted.
It cannot read pictures. One kind with a letter in it is left, the "K" of the icons in `web/src/app/icon.svg` and `apple-icon.png`, and the new logo replaces them (#354).
**Revised 2026-12-24:** the power p replaced them, and its drawing holds no letter of the name ([issue-354-logo.md](issue-354-logo.md)).

## What stays as it was

- Every page and email reads and looks as before.
- The preview picture is painted anew and is now a PNG. Its logo and words stand where they stood, to within a pixel.
- `type` in error answers changes from `https://polluxkart.com/problems/...` to `https://polluxkart.example/problems/...`. The website reads `code` and never `type`.
- The address of the shop on a laptop.

## What this makes possible

The owner's choice is one change. [The runbook](../../platform/runbook.md) has the steps, under "Give the shop its new name and address".

## See also (do not follow recursively)

- [issue-51-logo.md](issue-51-logo.md) - the logo component
- [issue-74-seo-base.md](issue-74-seo-base.md) - titles, robots and the preview of links
- [issue-103-email-templates.md](issue-103-email-templates.md) - how emails are written
