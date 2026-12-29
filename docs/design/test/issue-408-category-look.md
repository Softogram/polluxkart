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
| The four faint pairs are gone, and the contrast test and axe refuse them | K1 to K6, and `look()` in every browser test |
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

## In real browsers (`frame.spec.ts`, `home.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| B1 | The cart's page on each browser | The first row of the header, the page and the footer each start and end at the same place: 1,280 pixels with 32 at each side on the laptop, and the whole screen with 16 at each side on a phone |
| B2 | A new category | On the laptop it stands in the header's row of categories, which the keyboard scrolls to it, and its link opens it; "Wishlist" leads a stranger to sign in. On a phone the row and "Wishlist" are hidden and the icon is there |
| B3 | A product with a discount on the front page | The picture fills the card's width, the discount stands within the top left quarter of the picture and the heart within its top right one, and a press on the discount opens the product |

The existing tests of the menu (by thumb, by keyboard, without JavaScript, a press beside it), every link of the header and the footer, the skip link, the header in sight on a laptop, and signing in still hold, now with "All categories" on the laptop.
Every browser test runs axe through `look()`, which now lets no faint pair through.

## Seen failing, by planted mistakes

| Mistake | Caught by |
|---|---|
| The focus ring back in `ring` | K6 |
| A link in teal again (`text-primary` in `TextLink`) | K4 |
| The discount before the price | C1 |
| The second button opening nothing (a wrong `id`) | P1, H1 |
| The menu's button wrapper hidden with its dialog | P1 |
| The footer's seller card after its links | W1 |
| No second row of categories | H1, H3 |
| The page width back at 1,024 pixels | B1 |

## Photos

The front page, a category, a product, the cart and the open menu, on a phone and on a laptop, with and without who sells, taken one after another and looked at against the pick's drawings.
