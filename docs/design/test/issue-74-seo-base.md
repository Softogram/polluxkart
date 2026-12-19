# Test plan: E04-06 What search engines and link previews show

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #74 (E04-06).
Design: [../low-level/issue-74-seo-base.md](../low-level/issue-74-seo-base.md)

## How these run

`pnpm test` in `web/` builds and starts the real website and asks for its pages.

| Id | Case | Expected |
|---|---|---|
| G1.1 | Every page built so far | Its own title and description, 40 to 160 characters, without an em dash. The preview has the same title |
| G1.2 | An address with words that an advert added | The canonical address is without them |
| G1.3 | The preview picture | A JPEG below 100 KB |
| G2.1 | Account, cart, checkout, sign-in, search and admin addresses, also deeper ones | Marked "noindex" |
| G2.2 | Front page, about, category, product and brand addresses | Not marked |
| G3.1 | `robots.txt` and the sitemap of the real shop | Only `/api/` is forbidden. The sitemap lists exactly the pages to show |
| G3.2 | `robots.txt` on staging | Everything is forbidden |
| G4.1 | The address is missing, without https, or has something after the name | The website does not start, and says why |
