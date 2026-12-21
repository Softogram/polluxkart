# Test plan: E14-03 Couriers and their tracking links

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-22).**
Ticket: #148 (E14-03).
Design: [../low-level/issue-148-couriers-and-tracking-links.md](../low-level/issue-148-couriers-and-tracking-links.md)

## Words used below

- **Template:** the address of a courier's tracking page with `{number}` where the tracking number goes.
- **Tracking link:** the address that a shopper follows, made from the template and a tracking number.
- **Host:** the part of a web address that names the website, such as `courier.example`.
- **Percent-encoding:** writing a sign as `%` and two hex digits, such as `%2F` for `/`.
- **`pk_app`:** the database login of the running shop, with only the rights it needs.
- **Testcontainers:** a library that starts a real PostgreSQL in Docker for the tests.
- **Admin sweep:** `WhoMayCallWhatTest` (#100), which calls every address of the API as every kind of visitor.
- **Stand-in API:** `standInApi()`, a pretend API in the website's tests that answers what the test says and counts every call.
- **Planted mistake:** a small wrong change in the code, made on purpose, to see that a test notices it.

All couriers in the tests are made up, and so are their websites (`courier.example`, which no real company owns).
The tests share one database and the shop may not delete a courier, so each test gives its couriers names of their own and never expects an empty list.

## The tracking page (`make ci-api`)

`TrackingPageTest`, without a database.

| Id | Case | Expected |
|---|---|---|
| T1.1 | `https://courier.example/track/{number}`, `...?awb={number}`, `...#/{number}`, `...?a=1&awb={number}&b=2`, `https://courier.example?{number}`, `https://courier.example#{number}` | Accepted as typed |
| T1.2 | The same with spaces at the ends | Accepted without them |
| T1.3 | Empty, or only spaces | No tracking page |
| T1.4 | `http://...`, `HTTPS://...`, `courier.example/{number}`, `ftp://...`, `javascript:...` | `tracking_page_not_https` |
| T1.5 | A space, a `\`, `<`, `"`, a sign outside ASCII, `https://user@courier.example/{number}`, `https:///{number}`, `https://:443/{number}` | `tracking_page_invalid` |
| T1.6 | No `{number}`, `{number}` twice, `{Number}`, `{awb}`, an extra `{` or `}` | `tracking_page_without_number` |
| T1.7 | `https://{number}.courier.example/`, `https://courier.example{number}`, `https://courier{number}.example/` | `tracking_page_number_too_early` |
| T1.8 | The four codes | Each is about the field `trackingPage` |

## The tracking link (`make ci-api`)

`TrackingPageTest` and `ManualShippingProviderTest`, without a database.

| Id | Case | Expected |
|---|---|---|
| T2.1 | `1234567890` in the path and after `?awb=` | Put in as it is |
| T2.2 | Letters, digits, `-`, `.`, `_` and `~` | Stay as they are |
| T2.3 | `/`, `?`, `#`, `&`, `%`, `+`, `=`, `@`, `:` and a space | `%2F`, `%3F`, `%23`, `%26`, `%25`, `%2B`, `%3D`, `%40`, `%3A` and `%20`, never `+` for the space |
| T2.4 | A number such as `AB/12?x=1#top` | One piece: the path and the query of the template stay the same, and the browser reads the whole number back |
| T2.5 | `é` and a Hindi letter | Their UTF-8 bytes, each as `%XX` |
| T2.6 | Every sign from 0x21 to 0x7E as a number | The host and the scheme of the link stay the template's own |
| T2.7 | A template whose `{number}` stands after the host | The link's host is the template's host |
| T2.8 | The manual provider, a courier with a page | Name, number and link |
| T2.9 | The manual provider, a courier without a page | Name and number, no link |
| T2.10 | The second door, tried on its own with `http://`, another website, a longer website name, a user name, no scheme, a space and a brace | Each refused; a link on the website goes through |

## The tracking number (`make ci-api`)

`TrackingNumberTest`, without a database.

| Id | Case | Expected |
|---|---|---|
| T3.1 | `  EE123456789IN ` | `EE123456789IN` |
| T3.2 | Empty, only spaces, 41 signs, 41 signs that Java counts as two chars each | `tracking_number_invalid` |
| T3.3 | 40 signs, 40 signs that Java counts as two chars each, and `PK/2026 12` | Accepted, the inner space kept as one |

## The courier endpoints (`make ci-api`)

`CouriersTest`, as an admin, over a real database.

| Id | Case | Expected |
|---|---|---|
| T4.1 | Add a courier with a tracking page, and one without | 201, and the list holds both as given, `OFFERED` |
| T4.2 | The list | Offered ones first, each part in order of the name without regard to case |
| T4.3 | Change the name and the tracking page | 204, the version grows by one, and a neighbour stays as it was |
| T4.4 | Take the tracking page away, and give it again | 204 each, the courier has none, then the page again |
| T4.5 | A second courier with the same name in other letters, new or renamed | 409 `courier_exists`, and nothing changes |
| T4.6 | A courier keeps its own name in other letters | 204 |
| T4.7 | An old version | 409 `concurrent_update`, and the newer change stays |
| T4.8 | Two admins add one name at the same moment, ten times | One 201 and one 409 each time |
| T4.9 | Two admins change one courier at the same moment, ten times | One 204 and one 409 `concurrent_update` each time |
| T4.10 | Two couriers get one name at the same moment, ten times | One 204 and one 409 `courier_exists` each time |
| T4.11 | An empty name, 61 letters, a tracking page of 501 signs | 400 `validation_failed` on `name` or `trackingPage`; 60 and 500 are accepted |
| T4.12 | Each refused tracking page of T1.4 to T1.7, new and changed | 400 with its code, and nothing changes |
| T4.13 | Hide, then offer again | 204 each, the status changes, the version does not |
| T4.14 | Hide a hidden courier | 204, and nothing is written |
| T4.15 | A hidden courier's form is saved | It stays hidden |
| T4.16 | Try a number with `/`, `?`, `#`, `&`, `%` and a space | The link of T2.3 |
| T4.17 | Try a number on a hidden courier | The same link |
| T4.18 | Try a number on a courier without a tracking page | `link` is `null` |
| T4.19 | Try an empty number, and one of 41 signs | 400 `tracking_number_invalid` |
| T4.20 | A courier that does not exist, for each address | 404 `courier_not_found` |
| T4.21 | A save that changes nothing | 204, no new version, nothing written |
| T4.22 | Every change of T4.1 to T4.14 | One entry each in the history, with only what changed |
| T4.23 | There is no `DELETE` | 405 |

## What the database refuses (`make ci-api`)

`CouriersTest`, with rows sent straight to the database as `pk_app`.

| Id | Case | Expected |
|---|---|---|
| T5.1 | A name that is empty, of 61 letters, or another courier's in other letters | Refused, each by its own rule |
| T5.2 | A tracking page of `http://`, without `{number}`, with it twice, with another brace, with it in the host, with an `@` in the host, with a space, of 501 signs | Refused, each by its own rule |
| T5.3 | A status `GONE` | Refused |
| T5.4 | The rights of `pk_app` on `shipping.couriers` | `INSERT SELECT UPDATE`, and a `DELETE` is refused |

## Who may call it (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| T6.1 | The admin sweep, each address of the couriers, as a stranger, a shopper, an admin without a code and an admin | Only the admin gets in |
| T6.2 | `RequestRulesTest`: a body one byte above 128 KB to the couriers | 413, as for every address without a larger limit |
| T6.3 | `MigrationsTest`: the schema `shipping` on the list, built from nothing and alone in a database | Its tables stay in `shipping` |
| T6.4 | `ServiceDependenciesTest`, the boundary rules and the contract test | Shipping still uses only `shared` and `audit::api` |

## The screen (`make ci-web`)

Component tests with the stand-in API.

| Id | Case | Expected |
|---|---|---|
| T7.1 | Add a courier with a name and a tracking page | It sends both and opens the courier's page |
| T7.2 | Add one without a tracking page | It sends `trackingPage: null`, never an empty text |
| T7.3 | Change one, and empty its tracking page | It begins with the old values, sends the version, says "Saved.", and sends `trackingPage: null` for the empty field |
| T7.4 | Each of the four codes of the tracking page, and `courier_exists` | Its sentence under its own field, with `aria-invalid`, and nothing else happens |
| T7.5 | `concurrent_update` | An alert above the form, and what was typed stays |
| T7.6 | Hide, and offer again | One press each, the page shows the new status |
| T7.7 | Try a number | The courier's name, the number and the link, which opens in a new tab with `rel="noreferrer"` |
| T7.8 | Try a number on a courier without a tracking page | The name and the number, and a sentence that shoppers get no link |
| T7.9 | Try an empty number | `tracking_number_invalid` under the field |
| T7.10 | The list: couriers, hidden ones, ones without a page, none | Each marked, and the empty state links to adding one |
| T7.11 | The history of changes | Words for each new action and field, and a link to the courier |
| T7.12 | `addresses.test.ts` | The three new pages answer |

## In real browsers (`make ci-e2e`)

`couriers.spec.ts`, on the Android phone, the iPhone and the laptop, against the whole shop in containers.
`look()` checks each page on its way: contrast, axe, the size of what can be pressed, nothing wider than the screen.

| Id | Case | Expected |
|---|---|---|
| T8.1 | An admin types an `http://` page and is refused, adds the courier with an `https://` page, tries a number with `/` and a space, changes the page, hides the courier and offers it again | Each page passes `look()`, the link shows `%2F` and `%20`, and the list shows "Hidden" in between |
| T8.2 | The history of changes after T8.1 | Its four entries, newest first, with a link to the courier |
| T8.3 | An admin adds a courier without a tracking page and tries a number | The name and the number, no link, and "No tracking page" in the list |

## Planted mistakes (`mutate.py` and `mutate_web.py`)

In `m148.py` (the tracking page, the link, the number and the provider, with the tests of `api/shipping` alone), `m148b.py` (changes, rows, the database and the endpoints, with `CouriersTest` and the admin sweep) and `w148.py` (the screen and the history's words).
What they printed is in `r148.txt` and `rw148.txt` beside them.

## Seen failing

91 mistakes were planted one after another: 62 in the API and 29 in the website.
Each run began with "without a mistake", which nothing noticed, as it must.

Before the runs, reading the tests showed three gaps, now closed: a tracking page with `#` straight after the website, a tracking number of signs that Java counts as two chars each, and a tracking page given back after it was taken away.

Seven mistakes went unnoticed the first time.

- **Without the second door's check of the website** (T2.10).
  No tracking page reaches the second door, because the rules before it leave no hole.
  It is now a method of its own, `TrackingPage.onWebsite`, tried directly with links that leave the website, and that test notices both the check without its website and the check without `https`.
- **The list by name alone, without "offered first"** (T4.2).
  The test hid the two couriers that come last by name anyway.
  It now hides the first one by name, and notices.
- **"Saved." left standing when the next save fails, and the same for hiding and offering** (T7.3, T7.6).
  Two tests now save or press once, then fail the next one, and expect the old sentence gone.
- **The couriers' actions in the group "Delivery" of the history** (T7.11).
  A test now expects the four courier actions, and only those, in "Shipping".

Two are no mistake that a test here can see, and are kept for the reason given:

- **The call of the second door left out of `linkFor`.**
  It guards against a hole in the rules, and no hole is known, so no input reaches it; the door itself is tested on its own.
- **The list sorted by `name` instead of `lower(name)`.**
  The test database, the official image `postgres:18`, sorts by language (`en_US.utf8`), in which capitals and small letters already stand together.
  `lower(name)` keeps that order in a database that sorts by bytes.

After that, a test noticed every other mistake.
