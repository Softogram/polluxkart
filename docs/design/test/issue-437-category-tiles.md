# Test plan: E09-20 Shop by category and the side menu with each category's picture and number

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-30), every row passed.**
Ticket: #437 (E09-20).
Design: [../low-level/issue-437-category-tiles.md](../low-level/issue-437-category-tiles.md)

## Words used below

- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with a stand-in for the API that counts what it is asked (`standInApi()`).
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **axe:** a program that looks for what shuts out people with a disability. `look()` runs it, and also checks that every button and link is large enough for a thumb, and that nothing makes the page too wide.
- **Face of a category:** its picture, its icon until it has a picture, or a parcel when it has neither.
- **Lazy picture:** one that the browser loads only when somebody scrolls near it.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every category, product and picture in the tests is made up, and every picture is painted by the test itself.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Component | `web/src/components/store/CategoryFace.test.tsx` (new), `web/src/lib/counts.test.ts` (new), `web/src/app/(shop)/(store)/page.test.tsx`, `web/src/components/store/ShopFrame.test.tsx` | `pnpm test` in `web/` |
| Browser | `web/e2e/category-tiles.spec.ts` (new), `web/e2e/frame.spec.ts`, `web/e2e/speed.spec.ts` | `make ci-heavy`, on GitHub |
| Photos | a throw-away test in a shop of its own, on a phone and a laptop | by hand, in the laptop's turn |

## The acceptance criteria of the ticket

| Criterion | Rows |
|---|---|
| The tiles and the side menu look as the owner picked, on a phone and on a laptop, also with no picture at all, a very long name, and one or two categories | F1 to F5, T1, M1, E1, E2, the photos |
| Every number of products shown is the real number on sale | N1, T1, M1, E1, E2 |
| The page asks the API as often for 20 categories as for 2, and a test proves it | T3, and the frame's own test of 20 and 2 |
| `make ci` passes on the laptop and `make ci-heavy` on GitHub | the run |

## Component tests

| Row | What it checks |
|---|---|
| F1 | A picture stands whole on sage, also a tall one: it is the sage box itself, each file by its longer side, the largest as `src`, `object-contain` with the sage around it, no other ground, no text, and no icon beside it. |
| F2 | Each of the 24 icons is drawn as Lucide draws it, thin (1.5), in `secondary-foreground` and hidden from screen readers, and the parcel without an icon: the face points at the drawing of its list, and that drawing is Lucide's. |
| F3 | The sizes of the pick: 136 and 236 pixels high in a tile (`h-34`, `lg:h-59`), for a picture and a drawing, with padding that leaves an icon of 56 and 80, and 56 square in the menu, with padding that leaves an icon of 28. |
| F4 | A picture is lazy unless it is told that it is seen first; the first one is eager and "high"; the menu's are lazy, with `sizes` of 48 pixels. |
| F5 | A list draws each icon once, however many of its faces show it, and none for a face with a picture; the menu's drawings have names of their own; the drawings take no room and are hidden from screen readers; a list where every face has a picture draws none. |
| N1 | "1 product", "0 products", "14 products", "1,20,000 products", and a word for many that is given. |
| T1 | A tile shows the picture with its files, `sizes` and no text, and no icon; the icon until there is a picture; the parcel without one; the real number in words for each; and the name and the number keep room at the sides, the tile below them. |
| T2 | The pictures of the first row of three are eager, the first one "high", and the others lazy; none of the new products' pictures is eager any more. |
| T3 | The front page asks the API as often for 20 categories, with pictures, icons and categories inside, and 12 products as for 2 and 1. |
| M1 | A row of the menu is one link with the face, the name and the number ("Audio 14 products", "Laptops 1,20,000 products"); a category with others inside has a closed `<details>` with the name "Inside Audio", outside the link; its links say the bare number, and a screen reader hears its word; a category without any has no button; the panel is `w-85` and `lg:w-100`. |
| Frame | The menu's links, the two openers of the menu, and the same number of questions for 20 categories with pictures and icons as for 2. |

## Browser tests

| Row | What it checks |
|---|---|
| E1 | On a phone, an iPhone and a laptop: a tile with a picture shows it loaded, whole, on the theme's sage, in a box of 136 or 236 pixels; a tile with an icon shows the drawing and no picture, with room for 56 or 80 pixels inside its box; a name of 41 letters takes more than one line and nothing of it stands out; the numbers "2 products" and "1 product"; the categories inside only on a laptop; axe and the thumb's sizes; under the mouse the name's line, where the screen says that a mouse can hover, which a phone does not; and a press on the picture opens the category, because the name's link lies over the whole tile. |
| E2 | The menu is 340 or 400 pixels wide, or eleven twelfths of a small screen; a row shows its loaded picture in a box of 56 by 56 and its number; a category with an icon shows the drawing, with room for 28 pixels inside its box; the categories inside are hidden until the button opens them, by the keyboard and by a press, and close again; axe with the menu open, closed and opened; and a link inside leads to its category and closes the menu. |
| E3 | Without JavaScript, the button opens the categories inside, and a link there leads to its category. |
| Frame | The Tab key stays inside the open menu, now counting its buttons for what is inside. |
| Speed | `speed.spec.ts` counts the middle value of each number and of the score among its three runs, and prints them, the blocking time of each run, the page's elements and its long tasks. Every page stays within the owner's limits in the shop that the other browser tests filled. |

## The photos

In a shop of its own with an empty database, so that the number of categories is known, on a phone and on a laptop:

1. One category with a name of 60 letters and neither picture nor icon, and one with a picture: the two tiles keep their size, the long name takes its lines, and the parcel stands in its box.
2. Six categories, with pictures wide and tall, icons and the parcel: the whole part of the front page, and one tile under the mouse.
3. The menu, closed and with one category opened.
4. On an iPhone, after the drawings were drawn once (Safari's engine draws `<use>` itself): the seven tiles, and the menu with one category opened.

## Planted mistakes

43 mistakes were planted one after another in the website, and a test failed for each.
Without a mistake, none failed.
They are `w437.py`, and the table lists what noticed each.

| Mistake | Noticed by |
|---|---|
| The icon wins over the picture | F1, T1, M1 |
| A phone drawn without an icon, in place of the parcel | F2, T1 |
| Every face points at the parcel; the menu and the tiles share the names of their drawings | F2; F5, T1 |
| A drawing for each face; drawings also for faces with a picture | F5; F5 |
| The drawings take room; the drawings read out; the face read out | F5; F5; F2 |
| No drawings in the menu; no drawings in the tiles | M1; T1 |
| The icon in `foreground`; the icon thick; the icon on white | F2; F2; F2 |
| The picture on white; the picture cut to fill its box; the picture with a text of its own | F1; F1; F1, T1 |
| The laptop's height on a tablet too; no height at all; the menu's face of 40 pixels | F3; F3; F3 |
| The tile's icon too large; the laptop's icon too small; the menu's icon too large | F3; F3; F3 |
| The tile's number against its edge | T1 |
| Every picture lazy; every picture eager; the first one not "high" | F4, T2; F4, T2, M1; F4, T2 |
| A first row of two; the new products' first picture still "high" | T2; T2 |
| The tile's number counts its categories inside | T1 |
| One question to the API for each tile | T3 |
| The number without "s" for many; "1 products" turned around; commas of the United States | N1, T1, M1; N1, T1, M1; N1, T1, M1 |
| No number in the menu; the name and its number run together | M1, Frame; M1, Frame |
| The categories inside open at first; the button named only "Inside"; a button for a category without any inside | M1; M1; M1 |
| The bare number without its word for a screen reader | M1, Frame |
| The menu's faces eager | M1 |
| The menu as narrow as before; as narrow on a laptop as on a phone | M1; M1 |

## What is not tested here, and why

- **The API's answer:** #436 tests its numbers, pictures and icons, and the query count.
- **The colours of the pairs:** `web/tests/contrast.test.ts` reads every class list, and axe checks the real pages.
- **Real S3:** the media service's own tests cover the store (#108).
