# Test plan: E09-19 A category's icon and picture, and its number of products on sale

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-30), every row passed.**
Ticket: #436 (E09-19).
Design: [../low-level/issue-436-category-picture.md](../low-level/issue-436-category-picture.md)

## Words used below

- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with a stand-in for the API.
- **Build test:** a test that builds the whole website, starts it, and asks its pages over HTTP, with a stand-in for the API that counts what it is asked (`web/tests/addresses.test.ts`).
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **axe:** a program that looks for what shuts out people with a disability.
- **Look:** a category's icon and picture together.
- **Query count:** how many questions one request asks the database, counted by `Statements` in the tests of `api/app`.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every category, product and picture in the tests is made up, and every picture is painted by the test itself.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Integration | `catalog/CategoryLookTest` (new), `catalog/CategoriesTest` (its rules of the table and its answer for everybody), `catalog/WebsiteNewsTest`, and the sweep of `WhoMayCallWhatTest`, all in `api/app/` | `./mvnw -B test -pl app -am`, on GitHub |
| Component | `web/src/app/admin/categories/CategoryLookForm.test.tsx` (new), `web/src/lib/category-icons.test.ts` (new), the history's `words.test.ts` | `pnpm test` in `web/` |
| Build | `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/category-look.spec.ts` (new) | `make ci-heavy`, on GitHub |

## The acceptance criteria of the ticket

| Criterion | Rows |
|---|---|
| An admin sets, changes and removes a category's icon and picture, and two admins at once get 409 | I1, I2, I3, I9, I10, W2, W3, W4, W5, E1 |
| `GET /api/v1/categories` names each category's icon, picture and real number of products on sale, with the same number of queries for 2 categories as for 20 | I13, I14, I15 |
| A category without an icon or picture still answers, with neither | I4, I13 |
| Every change is in the history of changes | I11, W7 |
| A change tells the website the tags of the category and `home` | N1 |

## Integration tests

`CategoryLookTest` holds I1 to I15, `CategoriesTest` holds T1 to T3, and `WebsiteNewsTest` holds N1.

| Id | What | Expected |
|---|---|---|
| I1 | A category at the top gets the icon `PHONE` and an uploaded picture | 204. The admin's read has `look` with `PHONE`, the picture's id and its three files, the smallest first, and a version one higher |
| I2 | Only the icon changes, then only the picture, then both go | Each read back as saved. A second category with a look of its own stays as it was through all three |
| I3 | The picture goes, the icon stays | The icon is still there, so the tile can show it again |
| I4 | A new category | `look` has neither icon nor picture |
| I5 | A picture id that media does not know | `400 category_picture_unknown`; the version and the look stay |
| I6 | An icon that is not one of the 24, such as `PHONES` | `400 malformed_body`; nothing changes |
| I7 | A look for a category inside another | `409 category_look_only_at_the_top`; nothing changes. An empty look for it is no change, 204 |
| I8 | A category with a look moves into another | `409 category_look_only_at_the_top`, and it stays at the top. Without its look, the same move passes |
| I9 | A save of the look with an old version, after the name changed; and a save of the name with an old version, after the look changed | `409 concurrent_update` both times; the newer one stays |
| I10 | Two admins save two looks of one category at the same moment, ten rounds | One 204 and one 409 in each round, and the look is the one of the 204 |
| I11 | The history: icon and picture set, the same saved again, the picture changed, the category deleted | `CATEGORY_CHANGED CATEGORY_ICON null->PHONE, CATEGORY_PICTURE null-><id>`, nothing for the save that changed nothing (and no new version), `CATEGORY_PICTURE <id>-><id>`, and the deletion names both that went |
| I12 | Each of the 24 names | The database takes each, written straight into the table |
| I13 | The answer for everybody: a top category with an icon, a picture and products of its own and of one inside it; a second top category without a look; a draft and a product no longer sold | The exact body: icon, picture files, `products` counting the products on sale of the top and of the one inside it, each once, the draft and the archived product left out, and the inside category's own number |
| I14 | The number of a category | Equals the total of the category's own list without a filter (`/api/v1/categories/{slug}/products`) |
| I15 | The answer for 2 categories with pictures and those inside, then for 20 | One query in `catalog` and one in `media` both times |

| Id | What | Expected |
|---|---|---|
| T1 | A row with an icon that is not one of the 24, straight into the table | Refused by `categories_icon_known` |
| T2 | A row inside another category with an icon, and one with a picture | Both refused by `categories_look_only_at_the_top` |
| T3 | The answer for everybody without any look (`everybodySeesTheCategoriesInOrder`) | `icon` and `picture` null, and the numbers |
| N1 | A change of the look; the same look saved again | The news names `category:<slug>`, `home` and `search`; the second save tells nothing |

The new admin address is reached by the sweep of `WhoMayCallWhatTest` by itself: a stranger, a shopper and an admin without the code are refused.

## Component and build tests

| Id | What | Expected |
|---|---|---|
| W1 | The form of a category with the icon `TELEVISION` and no picture | 25 choices in a group named "Icon", each with its words; "Televisions" is chosen; no "Remove the picture"; the field says "Upload a picture" |
| W2 | Another icon, then "Save" | One `PUT .../look?version=<the category's>` with that icon and no picture, "Saved.", and the page reads itself again |
| W3 | A file is chosen | A JPEG goes to `POST /api/v1/admin/media/pictures`, the picture shows, the field says "Change the picture", and "Save" sends its id with the icon |
| W4 | "Remove the picture", then "Save" | The picture is gone from the form, and "Save" sends `picture: null` with the icon that stays |
| W5 | The API answers `409 concurrent_update` | The sentence of `explain` in the form's alert, and the choices stay as chosen |
| W6 | A file that is no picture | Its name and the reason, and nothing is sent |
| W7 | The history's words for `CATEGORY_ICON` and `CATEGORY_PICTURE` | "from none to Phones" for the icon, and "the picture" with the end of its id, which tells two pictures apart because the id begins with the moment of the upload; an unknown name stands as it is |
| W8 | `category-icons.ts` | 24 names, each with a drawing and words of its own, `iconOf(null)` is the parcel, and the order is the design's (since #437 the parcel is tested in `CategoryFace.test.tsx`) |
| W9 | The page of a category inside another (build test) | The sentence "Only a category at the top has a picture and an icon.", and no form of the look |
| W10 | The page of a top category (build test) | The part "On the front page" with the form, from one `GET` of the category |
| W11 | The API answers `400 category_picture_unknown` | The sentence of `explain` beside the picture's field, which is marked as wrong |

## Browser tests

On the phone, the iPhone and the laptop, with `look()` (axe and the shop's own checks) on each page on the way.

| Id | What | Expected |
|---|---|---|
| E1 | An admin adds a category with a name of its own letters, chooses "Phones", saves; uploads a painted picture, saves; removes it, saves | Each save says "Saved.", the admin's read through the API has what the page shows, and after the removal the icon is still "Phones" |
| E2 | The same admin opens a category inside it | The sentence, and no form of the look |

## Planted mistakes

39 mistakes were planted one after another in a throw-away copy, 23 in the API and 16 in the website, and a test failed for each.
Without a mistake, none failed.

| Mistake | Noticed by |
|---|---|
| No check of the version; the row not held while it changes | I9, I10; I10 |
| A look for a category inside another passes our code; a category with a look moves into another | I7; I8 (the database's own refusal answers 500, not 409) |
| A save without a change counts up the version, writes and tells | I11, N1 |
| The history without the picture; a deletion that forgets the look | I2, I11; I11 |
| No news of the look; news without the category's tag | N1; N1 |
| A picture that media does not know passes | I5 |
| One of the 24 names missing in our code | I12 |
| No icon written; no picture written; the version not counted up | I1, I2, I8 and more; I1, I2, I11 and more; I1, I9, N1 and more |
| Drafts and archived products counted; a top that counts only its own; categories with nothing on sale shown | I13; I13, T3; `ProductsTest` (what shoppers see since #109) |
| One question to media for each category | I15 |
| No picture for everybody; an inside category without its number; the admin without the picture's files | I13; I13, T3; I1, I13 |
| The database takes any icon; the database takes half a look inside another | T1; T2 |
| An old version sent; the parcel sent as an empty name; the picture never sent; the page not read again | W2; W2; W3; W2 |
| The chosen icon not chosen; the parcel not first | W1; W1 |
| An uploaded picture not shown; "Remove the picture" that keeps it | W3; W4 |
| A refused file not named; the picture's field never marked; the unknown picture belonging to no field | W6; W11; W11 |
| A category inside another gets the form | W9 |
| Two icons with one drawing; a parcel that draws a phone | W8; W8 |
| An icon's words that are its name; two pictures that read the same in the history | W7; W7 |

The planted mistakes are `m436.py` and `m436b.py` for the API and `w436.py` for the website.

## What is not tested here, and why

- **The tiles and the menu:** #437 draws them and tests them.
- **Real S3:** the media service's own tests cover the store (#108); this ticket only keeps an id.
- **A picture's files after a category is deleted:** pictures are never deleted, which #108 tests.
