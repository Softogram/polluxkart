# E09-21 The bar with news above the header

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-31), in `api/catalog/`, `api/app/`, `api/audit/`, `web/src/components/store/` and `web/src/app/admin/news-bar/`.**
Ticket: #438 (E09-21), part of epic #19.
Test plan: [../test/issue-438-news-bar.md](../test/issue-438-news-bar.md)

## Words used below

- **News bar:** a thin dark bar above the header of every page for shoppers, with one sentence of news.
- **Header:** what stands at the top of every page: the logo, the search, the account and the cart (`ShopHeader`, #118, #408).
- **Frame:** what stands around every page for shoppers: the header, the footer and now this bar (`ShopFrame`).
- **Kept answer:** an answer of the API that the website's server keeps and shows to everybody, under a name called a tag (#72).
- **Audit entry:** a line in the history of changes that says who changed what, from what, to what (#104).
- **Version:** a number that counts the changes of something, so that the shop notices when two admins change it at once.

## What was already decided before this document

- **The owner picked the bar on 2026-12-29** (#407, [decisions.md](../../platform/decisions.md), "The look of the shop: the shop window").
  The words beside the drawing were: "Only for real news, such as a holiday without deliveries. An admin writes one sentence, and without one there is no bar. It is never used for "Hurry" or a countdown."
- **The drawing that the owner saw** shows a dark bar (`foreground`) with white text (`background`), a small megaphone before the sentence, 44 pixels high, above the first row of the header.
- **The theme is fixed** (owner decision, 2026-09-13), so the bar takes colours that the theme has.
- **Shoppers see a change at once** (delegated choice, 2026-12-20, #72), and pages that are the same for everybody read no cookie.

## The change

```
+--------------------------------------------------------------------------+
|   (megaphone) No deliveries on 26 January. Orders placed before go ...   |   the news bar
+--------------------------------------------------------------------------+
| PolluxKart      [ search ...................... ]     Account  Cart      |   the header
+--------------------------------------------------------------------------+
```

| Part | What it does |
|---|---|
| `catalog.news_bar` | One row: the sentence, or nothing, and its version |
| `GET /api/v1/news-bar` | The sentence for everybody, or `null` |
| `GET` and `PUT /api/v1/admin/catalog/news-bar` | An admin reads the sentence with its version, and changes it |
| The tag `news-bar` | The website's kept answer, forgotten after a change |
| `newsIfAny()` | The website's server asks for the sentence once for all visitors |
| `NewsBar` | The bar itself, in `ShopFrame` |
| `/admin/news-bar` | The page "News bar" of admin |

### Where the sentence is kept

In the catalog service, in a table of one row, like the shop's other single settings.

- **Why catalog:** it is the one service that tells the website about a change (Rule 7 of the [service boundaries](../high-level/service-boundaries.md)).
  So the news needs no way round through another service, as the seller of the footer does (#171).
- **The sentence is null when there is no bar.** The database refuses an empty one and one of more than 120 letters (`news_bar_sentence_length`).
- **One row, always:** the database refuses a second one, and the running shop may neither add a row nor delete one.

### The API

| Address | Who | Answers |
|---|---|---|
| `GET /api/v1/news-bar` | Everybody | `{"sentence": "..."}`, or `{"sentence": null}`, always with 200 |
| `GET /api/v1/admin/catalog/news-bar` | An admin with the code | The sentence and its version |
| `PUT /api/v1/admin/catalog/news-bar?version=N` with `{"sentence": "..."}` | An admin with the code | 204. An old version is 409 `concurrent_update`, and nothing changes |

- **Null, or only spaces, takes the bar away.** So one address writes, changes and removes the sentence.
- **Spaces at the ends, double spaces and line breaks are put right,** as in every text that an admin types (`Tidy.text`), because the bar is one sentence.
- **More than 120 letters is refused** with 400 `validation_failed` at the field `sentence`, with `invalid_length`.
- **The sentence is plain text.** What looks like a link or like code is kept as it is, and the website draws it as letters.
- **Everybody reads the sentence only,** never the version: no page for shoppers needs it.
- **Each change writes one audit entry,** `NEWS_BAR_CHANGED`, with the sentence before and after, in the same transaction.
  The sentence may stand in the history, because every page shows it.
- **A save that changes nothing leaves no trace:** no new version, no entry and no news to the website.
- **One query,** of one row.

### A change reaches every page at once

The website keeps the answer for everybody under the tag `news-bar`, so no page waits for it and no page asks for it again.
A change publishes `WebsiteOutdated` with this one tag in its transaction, and `TellWebsite` reports it, as for a new price.
So a new sentence makes no list of products and no search old.
Without any news the website asks again after five minutes (#72).

### The bar

- **It stands in `ShopFrame`, before the header,** so every page for shoppers has it, also signing in, the cart, the checkout and the page "not found".
  Admin has a frame of its own, and only its page "News bar" shows the bar, as a picture of what shoppers see.
- **Without a sentence nothing is drawn at all,** not even an empty box.
- **It comes with the page from the server,** so nothing jumps when it appears, and it shows without JavaScript.
- **It scrolls away with the page.** On a laptop the header stays at the top (#408), and the bar does not, so it never takes room from what somebody reads.
- **44 pixels high with one line,** and higher when a long sentence goes on in more lines on a phone.
  A word longer than the screen breaks.
  The megaphone stands in the text, right before the first word, also when the sentence takes more than one line.
- **It is a named region, "News",** so a screen reader finds it. The megaphone is decoration, and hidden from it.
  It is no alert: an alert would interrupt a screen reader on every page.
- **It never moves or blinks, and nothing in it can be pressed.**
- **The link "Skip to content" still comes first,** and leads past the bar and the header.
- **A page opens without the bar when the API does not answer,** as it does without the categories and the seller, and the problem is written into the log.
  A page whose answer was kept goes on showing what was kept.
- **Three elements,** besides the lines of the drawing, because it stands in every page and the speed test counts them.

### What admins see

`/admin/news-bar`, "News bar" in the menu of admin, has two parts:

- **"The bar now"** shows the bar as shoppers see it, or says that there is none.
- **"Change the bar"** has one field for the sentence and the button "Save".
  The hint says the limit of 120 letters, that it is for real news and never to hurry anybody, and that an empty field takes the bar away.
  After 409 the form says that somebody else was faster, and what was typed stays.

The history of changes shows "News bar changed" in the group "Catalog", with the sentence before and after, and leads to the page.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A new shop | No bar, until an admin writes a sentence |
| The API does not answer | The page opens without the bar, or shows what was kept |
| The news of a change gets lost | The website asks again after five minutes |
| Two admins save at once | Exactly one wins. The other gets 409, and their typing stays in the form |
| An admin forgets to take old news away | It stays. A time when it goes by itself is cut from this ticket, see below |
| The new website runs beside the old API during a release | The old API does not know the address and refuses it. Pages open without the bar |
| The old website runs beside the new API during a release | It does not know the tag `news-bar`, refuses that news with 400, and the news is tried again until the new website runs |

## Questions on the ticket, and how they were settled

All as delegated choices (2026-12-31) in [decisions.md](../../platform/decisions.md), "The bar with news above the header".

## What later tickets must do

- **#181 (the guide for the owner's family):** when to write a sentence, and to take it away afterwards.
- **A new page for shoppers** gets the bar by itself, because it stands in the frame. A new frame would have to bring it.

## What is cut

As the ticket says: more than one sentence, a link in it, colours of its own, and a time when it appears or goes by itself.
Also cut: a button that lets a shopper close it, because it would have to be remembered for each visitor, and the bar scrolls away.
