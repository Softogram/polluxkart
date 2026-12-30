# E09-20 Shop by category and the side menu with each category's picture and number

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-30), in `web/src/app/(shop)/(store)/page.tsx` and `web/src/components/store/`.**
Ticket: #437, part of epic #19.
Test plan: [../test/issue-437-category-tiles.md](../test/issue-437-category-tiles.md)

## Words used below

- **The pick:** what the owner chose in #407 on 2026-12-29, "go with the shop window, all as recommended".
- **Tile:** the box of one category under "Shop by category" on the front page.
- **Side menu:** the panel that "All categories" opens on a laptop, and the button with three lines opens on a phone.
- **Face of a category:** what stands for it in a tile or in the menu: its picture, its icon until it has a picture, or a parcel when it has neither (#436).
- **Sage:** the theme's soft green ground, `bg-secondary`.
- **Lucide:** the free set of line drawings that the website uses for its icons.
- **Lazy picture:** one that the browser loads only when somebody scrolls near it. An eager one loads at once.
- **LCP (Largest Contentful Paint):** how soon the largest thing on the first screen appears. Google counts it, and the browser loads the picture marked "high" before the others.
- **`<details>` and `<summary>`:** the browser's own button that shows and hides what stands below it. It works without any script of ours.
- **Kept answer:** what the API said once, which the website shows to everybody until the API tells it that the answer is old (#72).

## Why

The owner picked the shop window, whose tiles show each category large, with its picture and the number of its products.
#408 built the frame of the tiles, and #436 taught the API to say each category's picture, icon and number.
This ticket draws them, on the front page and in the side menu.

## What was already decided before this document

- **The pick, word for word in the ticket:** tiles of 3 in a row with `gap-5`, 2 with `gap-3` on a phone, `rounded-xl`, a border, `bg-card`; the picture whole on `bg-secondary`, 236 pixels high (phone 136); the name `text-xl` (phone `text-base`), the real number, and on a laptop the categories inside. Without a picture the icon in `secondary-foreground`, 80 pixels (phone 56), and a parcel without an icon. A menu 400 pixels wide (phone 340), each category with its picture of 56 pixels, its number and a button that opens the categories inside (owner, 2026-12-29).
- **The colours, fonts and theme stay as they are** (owner, 2026-09-13).
- **`GET /api/v1/categories` says it all in one answer,** which the header, the footer and the front page share (#436).
- **The picture has no text of its own,** because the name beside it says the same (#436).

## The change in one paragraph

A new part, `CategoryFace`, draws a category's face in a sage box of a fixed size: the picture whole, or its icon, or the parcel.
Each tile on the front page puts it above the name, the number in words and, on a laptop, the categories inside.
Each row of the side menu puts a small one before the name and the number, and a category with others inside gets a button that shows them.
Nothing new is asked of the API: the pictures, icons and numbers come in the answer that every page reads already.

## A tile

From top to bottom:

1. **The face:** the sage box, 136 pixels high below 1,024 pixels of screen and 236 from there on. The picture fills it whole, as wide or as high as the box allows, with the sage around it. The icon is 56 or 80 pixels, thin (a line of 1.5) and deep teal (`secondary-foreground`).
2. **The name,** `text-base` on a phone and `text-xl` from 640 pixels on, as wide as the tile allows. A long name takes the lines that it needs.
3. **The number in words,** such as "1 product", "14 products" or "1,20,000 products", written as India writes numbers, in `muted-foreground` on white.
4. **On a laptop, the categories inside,** as links of their own, as #408 built them.

The whole tile leads to the category, as it did since #408: the name's link reaches over the tile.
A screen reader hears only the name in the link, and the number after it.
Under the mouse the tile rises by 4 pixels with `shadow-xl`, and the name gets a line in `primary-dark` (#408).
A grid of three keeps its columns, so one or two categories keep the size that they have among six.

### Why a tablet keeps the phone's height

Between 640 and 1,023 pixels there are three tiles in a row, each about as wide as a phone's two.
A box of 236 pixels above a tile of 200 would be a tower, so the height of 236 starts with the laptop, where the categories inside also start.

### The pictures that load at once

The first row of tiles stands on the first screen of every phone and laptop.
Its three pictures load at once, and the first one before anything else, because it is the largest picture of the first screen.
The others are lazy.
The new products below the tiles are no longer first, so none of their pictures is marked "high" any more.

The browser chooses the file by `sizes`: a tile is a third of the page from 640 pixels on, at most 376 pixels, and half of it on a phone.
The three files of a picture are 320, 640 and 1,280 pixels on their longer side (#436), so a phone takes 640 and a laptop 640 or 1,280 by its sharpness.

## A row of the side menu

Each category of the top has one row:

- **One link** with the face (a sage box of 56 pixels with the picture, or an icon of 28), the name, and the number in words below it. A screen reader hears "Audio 14 products".
- **A button beside it,** only for a category with others inside. It shows an arrow to the right, which turns down when open. A screen reader hears "Inside Audio".
- **The categories inside,** hidden until the button is pressed. Each is a link with its name, and its bare number at the right, as the pick draws it. A screen reader hears "Earbuds 6 products".

The panel is 340 pixels wide on a phone and 400 from 1,024 on, but never more than eleven twelfths of the screen.
So a strip beside it always stays, where a press closes it (#408).
Under the mouse a row turns lime, as every menu of the shop does, and its number turns as dark as its name.

### The button is the browser's own

The menu already works without our script: its buttons use the browser's own `command` (#118).
The button for what is inside is the browser's own `<details>` and `<summary>`, so it also works before our script has arrived, or without it.
The keyboard opens it with Enter or Space, as any button.
It starts closed, because the menu shows the top first, and a shopper opens what they look for.

## While the page loads

The pick asks for grey boxes of the same size while the page loads.
Two things could load: the answer of the API, and the files of the pictures.

- **The answer never makes the tiles wait alone.** The frame of every page reads the same kept answer for its header and its menu before anything is shown (#118), so the tiles arrive with the header, from a kept answer, in milliseconds.
  A page of grey boxes first would also break the front page for visitors without a script: Next.js sends people the grey boxes first and the page later, and only a script swaps them.
- **The picture files load after the page,** and there the sage box is what the pick asks for: a box of the final size, so nothing moves when the picture arrives.

So the front page gets no `loading.tsx` (a file that Next.js shows while a page waits), and the sage box plays the grey one.

## The request count

The tiles and the menu use only `shownCategories()` and `categoriesIfAny()`, which share one answer of `GET /api/v1/categories` (#436).
A tile never asks for its own picture or number.
The tests count the questions of the front page and of the frame with 2 categories and with 20, each with pictures, icons and categories inside, and find the same number.

## The weight of the page

Every category stands twice in the front page: once as a tile, and once as a row of the menu, which is in the page even while it is closed.
So what each face adds, the page carries twice for every category.
The browser tests' shop holds more than a hundred categories by the time the speed test opens the front page, made by the tests before it.

A face first carried the whole drawing of its icon, and the page grew from 205 KB of HTML to 467 KB in a shop of 150 categories.
GitHub's speed test of the front page then measured a total blocking time of 208 milliseconds against its limit of 200 ([testing.md](../../platform/testing.md)).
Total blocking time is how long the page keeps the browser too busy to answer a press, while it starts.

So each list draws the icons that it uses once, at its top, as SVG symbols, and a face only points at its own with `<use>`.
SVG is the format of line drawings in a page, and a symbol is a drawing kept to be shown elsewhere.
The menu and the tiles each keep their own, so either can stand alone on a page.
The menu's button takes only the classes that it needs, because it stands in every row.
With both, the page of 150 categories was 345 KB, and the speed test measured 145 milliseconds once and 204 the next time, with the same website.
So the page still stood too close to the limit.

So the face has no box of its own either: the picture or the drawing is the sage box, and its padding leaves the sage around it.
A drawing of 56 pixels in a tile of 136 is the box less twice 40; 80 in 236 is less twice 78; 28 in the menu's 56 is less twice 14.
The tile's name, number and categories inside keep their room at the sides themselves, and the menu's number stands on its own line inside the name's box, so neither needs a box around its text.
The front page of 150 categories now has 3,417 elements and 326 KB of HTML, against 2,087 and 205 KB before this ticket.

The speed test now writes into the log of every run what it measured: the middle values, the blocking time of each of its three runs, how many elements the page has, and its long tasks.
So the margin can be seen before it runs out.

A branch of `development` with only that printing ran on GitHub beside this one, and showed two things.
The front page of `development` measured 190 milliseconds already, 10 short of the limit, from runs of 190, 102 and 56.
And the test took Lighthouse's middle run, which is the middle one by its first paint and by when it answers, not by its blocking time, so the worst of three runs could count.
Its comment always said that the middle one of three counts, so now the middle value of each number counts, and the limits are unchanged.

Measured that way on the same day, in milliseconds of blocking time:

| Page | `development` | With this ticket |
|---|---|---|
| Front page | 102 | 148 |
| A category | 144 | 180 |
| A brand | 105.5 | 123 |
| A product | 90 | 96.5 |

Every page is heavier, because the menu stands in every page with a face and a number for each of the shop's categories, about 140 in the shop of the browser tests.
A category page stands closest to the limit.
A later ticket that adds to each row of the menu, or to each tile, must look at these numbers in the log first.

## Edge cases and failure behaviour

| Case | What happens |
|---|---|
| A picture, but no icon | The picture. |
| An icon and a picture | The picture: it wins, and the icon comes back when the picture is taken away (#436). |
| Neither | The parcel, in the same box. |
| A tall picture | Whole, as high as the box, with sage at its sides. |
| A picture that does not load | The sage box stays, of the same size, without text, because the name says what it was. |
| A name of 60 letters, the longest that admin takes | Takes three or four lines, and the tiles of its row grow with it. |
| One or two categories | They keep the width of a third, or a half on a phone. |
| No product on sale | No tiles: the front page says "Our first products are coming" (#111). |
| A category with nothing on sale | Not in the answer, so neither a tile nor a row (#112). |
| 1,20,000 products | "1,20,000 products", as India writes it. |
| The API does not answer | The front page shows its last good copy, as before (#72); the menu is left out, as before (#118). |

## Questions on the ticket, and how they were settled

These were settled with the recommended option, and are recorded in [decisions.md](../../platform/decisions.md) as delegated choices of 2026-12-30.

1. **Grey boxes while loading?** The sage box of a fixed size is the grey box, for the only part that loads after the page; no `loading.tsx`, for the reasons above.
2. **What is the button that opens the categories inside?** The browser's own `<details>` and `<summary>`, closed at first.
3. **Which height between a phone and a laptop?** The phone's, until 1,024 pixels.
4. **Which pictures load at once?** The three of the first row, and the first one first.
5. **How is the number written?** In words under the name, "1 product" and "14 products"; inside the menu's list the bare number, which a screen reader hears with its word.
6. **How wide is the menu on a small phone?** 340 pixels, but at most eleven twelfths of the screen.

## What later tickets must do

- **#438 (the news bar):** stands above the header, so it changes nothing here.
- **A ticket that gives a category inside another a face** passes it on in `inside` of the answer. `CategoryFace` already takes any category with an `icon` and a `picture`.

## What is cut

- **A face for a category inside another:** the API gives one only to the top (#436).
- **Sorting the tiles by hand:** they stand in the order of the API, as before.
- **A count that changes while somebody looks:** the number is as fresh as the kept answer, which the API renews after every change of a product (#72).
