# E09-14 Header and footer

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/src/components/store/` and `api/identity/`.**
Ticket: #118 (E09-14), part of epic #19.
Test plan: [../test/issue-118-header-footer.md](../test/issue-118-header-footer.md)

## Words used below

- **Header and footer:** what stands above and below every page.
- **Side panel:** a part of the page that comes in from the side and covers the rest until somebody closes it.
- **Dialog:** the browser's own window inside a page (`<dialog>`). The browser keeps the keyboard inside it and closes it with Escape.
- **Cookie:** a small note that the browser sends along with every request. Ours says who is signed in.

## Why

Until now, each page stood alone. Somebody who came from Google to one product could not get to the search, to the other products or to their account without typing an address.

In the first version, the links about the law in the footer led nowhere (`#`), and the two logos of a page broke each other's colours ([audit](../../legacy/audit-2026-09.md), section 4).

## The change

```
+--------------------------------------------------------------+
| [=] Categories  PolluxKart   [ search ............ ] Sign in  |   header
+--------------------------------------------------------------+
|                            the page                          |
+--------------------------------------------------------------+
| PolluxKart                 What we sell     Your account      |   footer
| who we are                 Audio, ...       My account, ...   |
+--------------------------------------------------------------+
```

| Part | What it does |
|---|---|
| `ShopFrame` | Puts the header and the footer around a page, and begins with "Skip to content" for people who use a keyboard |
| `ShopHeader` | The menu, the logo, the search and the account |
| `SidePanel` | The button and the panel that it opens |
| `AccountLink` | "Sign in", or the name of whoever is signed in |
| `ShopFooter` | Who we are, the categories and the account |
| `GET /api/v1/auth/session` | Says whether somebody is signed in, and their name |

### One frame for every page for shoppers

All pages for shoppers stand in the folder `web/src/app/(shop)/` now, with one `layout.tsx` that holds the frame. So a page that somebody adds tomorrow has its header and footer without doing anything. A test opens every page of that kind and counts them.

Admin pages have their own frame and stay as they are.

**"We could not find this page" exists twice, with the same words.** For an address without a page, nothing is around it, so it brings the frame (`app/not-found.tsx`). When a page itself finds nothing, such as a product that is gone, the frame is already there (`app/(shop)/not-found.tsx`). With only the first one, header and footer stood there twice.
In the second case Next.js sends an empty page and lets the script fill it, so somebody without JavaScript sees nothing. That was so before, the answer is a real 404 either way, and a link of ours never leads there.

### The menu

It lists **every category that has something on sale**, from A to Z, with the ones inside it. Nobody has to arrange anything, and it never leads to an empty list.

On a phone and on a laptop it is the same panel at the side. A row of categories across the top, which many shops have, needs a list that somebody arranges, and it is full after six or seven.

**The panel works before our JavaScript has arrived, and without it.** Its buttons tell the browser itself what to do (`command="show-modal"`). Browsers from before 2026 do not know that, so the script does the same there. Neither disturbs the other, which we tried with both engines.

The browser's own dialog brings the rest: the keyboard stays inside, Escape closes it, the focus goes back to the button, and a press on the dark area closes it. The page behind it does not move.

Categories have no pages before #112. Until then each one leads to a search for its name, as on `/search` (#110).

### The search

It is always in sight. On a phone it has a row of its own, because a field beside the logo and two buttons would show a few letters.

It holds what was searched on `/search` and is empty everywhere else.

### Who is signed in

The pages of the catalog are the same for everybody and never look at a cookie (#72). So the header arrives without a name, and the browser asks the API a moment later.

| Who | What the header says | Where it leads |
|---|---|---|
| Nobody knows yet, or no JavaScript | Account | `/account`, which leads a stranger to the sign-in page |
| A stranger | Sign in | The sign-in page, and afterwards back to the page they were on |
| A shopper with a name | Their name | `/account` |
| A shopper without a name | Account | `/account` |

- **Why a new address in the API?** `GET /api/v1/me` refuses strangers with 401, and the browser writes each refusal into its list of errors. Being a stranger is no error. The new address always answers 200, and says nothing that the visitor does not know: yes or no, and their own name.
- **An admin without the code of their app counts as a stranger** there, as they do everywhere in the API.
- **It asks again** after somebody confirmed their account or changed their name, and when the back button brings back a page from before they signed out.
- The place for the name is as wide as its longest text, so nothing moves when the name arrives. A longer name is cut, and a screen reader says all of it.
- A sign-in page leads to plain `/login`. Coming back to the sign-in page after signing in would look as if it had failed.

### The footer says only what is true

- It leads only to pages that exist. A test opens every link above and below a page.
- **The seller's legal name, address, GSTIN and contact are not there yet.** The law wants them on every page ([compliance.md](../../product/compliance.md)), and they come with #171, before the shop opens. Nothing stands in their place until then.
- The links to the pages about the law come with #170. `/about` exists, but it only says that it is not written yet, so nothing leads there.
- No social media, no phone number and no WhatsApp: the owner has named none.

### When the API has a problem

The menu is a help and not the page. When the API does not answer, the page comes without the menu and without the list in the footer, and the problem is written into the log. A page that needs the API itself still says so in its own words.

A page that fails keeps its header and footer, so there is a way on.

### What it costs

- **One question to the API for all visitors together.** The answer is kept for five minutes or until an admin changes something (#72). It is the same one question with 2 categories and with 20.
- **The size of a page.** Next.js sends the page "not found" along with every page, so the menu is in there more than once. With 20 categories that is less than 2 KB after compression.
- **JavaScript:** every page stays below 180 KB.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| No category has anything on sale | No menu button, and no heading above an empty list |
| A category with a very long name | Goes on in the next line, in the menu, the footer and the buttons |
| A link in the menu leads to another page | The panel closes, because the header stays |
| 360 pixels, the narrowest phones | The words of the buttons go, and the signs stay. A screen reader still says the words |
| The API cannot say who is there | The header says "Account" |
| `/login?next=https://elsewhere` | Not new: only pages of ours are taken (#71) |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "Header and footer". The owner can change them.

1. **Which categories, in which order?** All with something on sale, from A to Z.
2. **A side panel or a bottom bar on phones?** A side panel.
3. **A phone number or WhatsApp in the header?** None, until the owner names one.
4. **More links in the footer?** Only the categories and the account. Social media when the owner names some.
5. **Does the header stay while scrolling?** On a laptop. On a phone it would cover a sixth of the page.
6. **A thin bar with news above it?** No.

## What later tickets must do

- **#112 (pages of categories):** `CategoryLink` leads there, and with it the menu, the footer and the buttons.
- **#125 (cart):** the sign with the number of things in the cart goes beside the account, and asks like `AccountLink` does. There is no sign before there is a cart.
- **#170 and #171 (law):** the links and the seller's details go into `ShopFooter`.
