# Test plan: E09-16 The shared look, the front page, the header and the footer, as the owner picked

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-29).**
Ticket: #408.
Design: [../low-level/issue-408-category-look.md](../low-level/issue-408-category-look.md)

## Words used below

- **Pair:** a colour of text (or of a ring) on a colour of background. **Contrast** is how much one stands out from the other; text needs 4.5 to 1, and large text and rings 3 to 1.
- **Refused pair:** one that the build and the browser tests do not let through.
- **Stand-in API:** a pretend API in the website's tests that answers what the test says and notes every call.
- **axe:** a program that the browser tests run on every page, which finds what shuts out people with a disability.
- **Planted mistake:** a small wrong change in the code, made on purpose, to see that a test notices it.
- **Laptop, phone, iPhone:** the three browsers of the browser tests: Chrome at 1,366 by 768 pixels, a Galaxy S24 and an iPhone 15.

## The acceptance criteria of the ticket

The split of 2026-12-29 moved two of them to #436 and #437: a category's picture or icon, and the real number of products on sale.

| Criterion | Proven by |
|---|---|
| The front page, the menu, the header and the footer look as the owner picked, on a phone and on a laptop | F1, F2, F3, H1, H2, P1, W1, C1, B1, B2, B3, the photos |
| The four faint pairs are gone, and the contrast test and axe refuse them | K1 to K6, A1 to A3, and `look()` in every browser test |
| A page's requests do not grow with the categories | H3, and the existing count of the front page |
| `make ci` on the laptop and `make ci-heavy` on GitHub pass | The pull request |

## The colours (`tests/contrast.test.ts`)

| Id | Case | Expected |
|---|---|---|
| K1 | The new pairs: deep teal text on white, the colour of text on `muted`, and the ring in `primary-dark` on white, `card`, `muted` and sage; the quiet words of who sells on its white card | Each at least 4.5, or 3 for a ring; 7.93, 13.72, 3.22 and 3.16 as measured for the pick |
| K2 | The six refused pairs: white on teal, teal text, `muted-foreground` on `muted`, white on green, green text, and the teal ring | Each below what it needs, and none of them in the list of good pairs |
| K3 | Every class list of `src`, outside the tests | No refused pair, and no pair that is not listed |
| K4 | Every `.ts`, `.tsx` and `.css` file of `src`, without its comments | No teal or green text and no teal ring, but the teal half of the shop's name in `Logo.tsx` |
| K5 | A made-up class list with `text-primary`, `hover:text-success`, `focus-visible:ring-ring`, `outline-ring`, and the classes that only begin the same way, and a comment | The four, and nothing else |
| K6 | The focus rule of `globals.css` | `outline: 2px solid hsl(var(--primary-dark))` with `outline-offset: 2px` |

## The front page (`page.test.tsx`)

| Id | Case | Expected |
|---|---|---|
| F1 | Two categories, the first with two inside | Each tile is named by a heading, its link leads to the category, the first lists the two inside as links, the second lists nothing, and no number of products is there |
| F2 | A shop with products | "See what is new" leads to `#newest`, the heading "New in the shop" |
| F3 | An empty shop | No "See what is new", no "Shop by category", and the headings as before |

The existing tests still hold: the newest products in the API's order, their stars from one question, and as many requests for 20 categories and 12 products as for 2 and 1.

## The header and the footer (`ShopFrame.test.tsx`, `SidePanel.test.tsx`)

| Id | Case | Expected |
|---|---|---|
| H1 | Two categories | The header's "Categories" row links to the two top ones; the icon and "All categories" both name the one menu's dialog |
| H2 | Any visitor | The header's "Wishlist" leads to `/account/wishlist` |
| H3 | 2 and 20 categories | The second row has 2 and 20 links, and the requests are the same four |
| H4 | No category, and the API failing | Neither button, nor the row |
| P1 | A panel with a second button somewhere else | The second button opens it and its Close closes it; both tell the browser `show-modal` for the same `id`; only the first button's wrapper hides on a laptop, never the dialog's |
| W1 | Who sells is typed in | The first thing in the footer that the keyboard reaches is in who sells, and the footer reads the sentence about the shop, who sells, what we sell and your account, in this order |

The existing tests of who sells, the logo and the skip link still hold.

## The cards (`ProductList.test.tsx`)

| Id | Case | Expected |
|---|---|---|
| C1 | A product with 14% off | The price comes before "14% off" in the page; the discount is dark on lime, over the card and letting a press through; the picture is the card's own first part, with nothing around it |

## What `look()` refuses (`shop.spec.ts`)

Each mistake is put into a page that has none, the page "About".

| Id | Case | Expected |
|---|---|---|
| A1 | Teal text on white, a second line in grey on a `muted` panel, and green text on white | Each is noticed by axe |
| A2 | The teal half of the shop's name in a sentence, away from the logo | Noticed |
| A3 | A link in deep teal with its line, and the page's own logo | Nothing |

The test of the emails (`emails.spec.ts`) shows the email of a new account as an email app does, with its logo and the name beside it, and finds nothing either.

## In real browsers (`frame.spec.ts`, `home.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| B1 | The cart's page on each browser | The first row of the header, the page and the footer each start and end at the same place: 1,280 pixels with 32 at each side on the laptop, and the whole screen with 16 at each side on a phone |
| B2 | A new category | On the laptop it stands in the header's row of categories, which the keyboard scrolls to it, and its link opens it; "Wishlist" leads a stranger to sign in. On a phone the row and "Wishlist" are hidden and the icon is there |
| B3 | A product with a discount on the front page | The picture fills the card's width; the discount stands within 16 pixels of the picture's top left corner and the heart of its top right one, side by side in the upper half of the picture; and a press of the mouse on the discount opens the product, because the card's link lies over it |

The existing tests of the menu (by thumb, by keyboard, without JavaScript, a press beside it), every link of the header and the footer, the skip link, the header in sight on a laptop, and signing in still hold, now with "All categories" on the laptop.
Every browser test runs axe through `look()`, which now lets no faint pair through.

**Changed beside them:** `goByKeyboard` in `web/e2e/keyboard.ts` pressed Tab at most 40 times.
On a laptop the header now names every category, and the shop of the tests keeps all categories of earlier runs, so two tests of the price bar ran out of presses on the way (seen in the first run on the laptop).
It now presses at most as often as the page has places where the key can stop, and never fewer than 40.
A shopper with a keyboard skips the header with "Skip to content", the first press of Tab.

## Seen failing, by planted mistakes

20 mistakes were planted one after another in a throw-away copy (`build/w408.py`), and each was noticed by the test named here.
The same tests found nothing without a mistake.

| Mistake | Noticed by |
|---|---|
| The focus ring back in `ring` | K6 |
| The focus ring without its gap | K6 |
| Links in teal again (`TextLink`) | K4 |
| The email of who sells in teal | K4 |
| The order number in teal | K4 |
| The confirmation's icon in `muted-foreground` on `muted` | K3 |
| The second button opening nothing | P1 |
| The second button naming another panel | H1 |
| The phone's button staying on a laptop | P1 |
| The menu's dialog inside something hidden on a laptop | H1 |
| No row of categories | H1, H3 |
| The row in an empty shop too | H4 |
| "Wishlist" leading to the account | H2 |
| "See what is new" leading elsewhere | F2 |
| "See what is new" in an empty shop | F3 |
| No list of what is inside a tile's category | F1 |
| What is inside leading to the tile's own category | F1 |
| The discount beside the price, not on the picture | C1 |
| The discount stopping a press | C1 |
| The discount on sage, not lime | C1 |

The width (B1), the corners of a card's picture (B3) and the order of the footer on a laptop are drawn by the browser alone, so the browser tests and the photos look at them.

## Photos

The front page, a category, a product, the cart and the open menu, on a phone and on a laptop, with and without who sells, taken one after another and looked at against the pick's drawings.
