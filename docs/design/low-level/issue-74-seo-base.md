# E04-06 What search engines and link previews show

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/`. Waiting for review.**
Ticket: #74 (E04-06), part of epic #14.
Test plan: [../test/issue-74-seo-base.md](../test/issue-74-seo-base.md)

## Words used below

- **Description:** the sentence below a title in a search result.
- **Canonical address:** the one address that search engines should use for a page that can be reached through several.
- **Link preview:** the picture, title and text that WhatsApp shows for a link.
- **Sitemap:** a list of our pages, made for search engines.
- **`robots.txt`:** a file that tells search engines which addresses they may open.

## What was already decided

- The website builds its pages on the server, so that search engines and WhatsApp see product names, prices and photos (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- One copy of the website serves staging and production, and only settings differ (delegated choice, 2026-12-19).

## The change

| Part | What it does |
|---|---|
| `src/app/layout.tsx` | Adds the shop's name to each title, the canonical address, and the shop's data for previews |
| Each page | Its own title and description |
| `src/app/opengraph-image.jpg` | The picture for links without a product photo: 1200 by 630 pixels, 41 KB |
| `src/app/sitemap.ts` | Lists the pages that search engines should show |
| `src/app/robots.ts` | Lets search engines in, but only at the real shop |
| `next.config.ts` | Marks the pages that search engines should skip |
| `SITE_PUBLIC_URL` | New setting: the address people type. The API has the same one, with the same rule |

### Skipping a page, and forbidding it

The ticket proposed both for account, cart and checkout pages: the mark "do not list this", and an entry in `robots.txt`.
Together they do not work. A search engine that may not open a page never sees the mark, and can still list the address when another page links to it.
So these pages carry the mark only.

### How the website knows that it is the real shop

It compares its own address with `https://polluxkart.com`. A separate switch could be forgotten, on staging or on the launch day.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| An advert adds its own words to an address | The canonical address does not have them |
| The website runs on staging, or on a developer's machine | `robots.txt` forbids everything |
| `SITE_PUBLIC_URL` is missing or not https | The website does not start |
| An address that does not exist | Not listed, see #71 |

## What later tickets must do

- **E09-08 (#112), E09-11 (#115):** filtered category pages are not listed. Search and compare already are not.
- **E09-12 (#116), E09-13 (#117):** product photos in previews, and products, categories and brands in the sitemap.
- **E17-02 (#170):** every legal page joins the sitemap.
- **E19-03 (#185):** `www.polluxkart.com` leads to `polluxkart.com`.

## Questions on the ticket, and how they were settled

All are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "What search engines and link previews show". The owner can change them.

1. **How do titles read?** "About us | PolluxKart".
2. **With or without `www`?** Without.
3. **Which preview picture?** One made from the logo.
4. **Are copies kept out of search engines?** Yes, all.
