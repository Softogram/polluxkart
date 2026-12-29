# E09-16 The shared look, the front page, the header and the footer, as the owner picked

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-29), in `web/` only: the API does not change.**
Ticket: #408, part of epic #19.
Test plan: [../test/issue-408-category-look.md](../test/issue-408-category-look.md)

## Words used below

- **The pick:** what the owner chose in #407 on 2026-12-29 from three drawn options: "go with the shop window, all as recommended". Option B is called "the shop window".
- **Shared look:** the parts that every page for shoppers uses, such as the width of a page, links, buttons, cards, the header and the footer. The designs of every later page (#409 to #427) follow it.
- **Pair:** a colour of text (or of a ring) on a colour of background.
- **Contrast:** how much a text stands out from its background, from 1 to 1 (invisible) to 21 to 1 (black on white). WCAG AA, the rule for readable websites that the shop follows, asks 4.5 to 1 for text and 3 to 1 for large text and for rings.
- **Faint pair:** one of the first version's pairs whose contrast is below that rule.
- **Focus ring:** the line around what the keyboard has reached, for somebody who uses the Tab key and not a mouse.
- **Tile:** the box of one category under "Shop by category" on the front page.
- **Side menu:** the panel with every category that comes in from the left.
- **Sage:** the soft green-grey of the theme, `secondary`.
- **axe:** a program that the browser tests run on every page, which finds what shuts out people with a disability, contrast among it.
- **Tailwind:** the tool that turns short names in the code, such as `px-8`, into the page's styles.

## Why

The owner tried the shop on 2026-12-29 and found its pages plain (#407).
The pages were built to work, but nobody had drawn them first.
So the owner asked for designs, looked at three, and picked the shop window: large pictures of the categories, a two-row header, a sage footer.
The same answer settled the four faint pairs that waited since September, which the shop needed before launch anyway.

## What was already decided before this document

- The colours, the fonts and the theme do not change (owner, 2026-09-13). No value of `globals.css` changes here.
- Dark text on the teal buttons (owner, 2026-12-23, #48).
- "Who sells" stands whole in the footer of every page for shoppers, readable without a click, and nothing of it before an admin has typed all of it in (#171).
- A page's requests must not grow with the categories (the skill `polluxkart-frontend`).
- The owner said on 2026-12-19 and 2026-12-20 to settle smaller questions with the recommended option.

## The owner's pick, 2026-12-29

The whole answer is the comment "The owner's pick, 2026-12-29" on #407, written into [decisions.md](../../platform/decisions.md) as an owner decision.
In short:

1. **The look: B, the shop window.**
2. **The four faint pairs**, each with a colour the theme already has:

| Pair | From now on | Contrast |
|---|---|---|
| Links in text, teal on white (2.15) | `secondary-foreground` with a line under them | 7.93 on white |
| A second line on a `muted` panel, `muted-foreground` (4.30) | `foreground` | 13.72 |
| Success: white on green, or green text (2.60) | a word in `foreground` beside a `success` sign | 14.89 for the word |
| The focus ring, teal (2.15) | `primary-dark`, with the gap of 2 pixels that it has today | 3.49 on white, 3.22 on `muted`, 3.16 on sage |

3. **The new parts:** a picture or an icon for each category, yes; a thin bar with news, yes; a large banner, products picked by an admin and a dark look, no; real facts about the shop, WhatsApp in the header and social media in the footer, only once the owner gives them, and nothing is shown until then.
4. **The width:** pages are 1,280 pixels wide on a laptop, with 32 at each side, and have 16 at each side on a phone.

## The split (delegated choice, 2026-12-29)

All of it is more than one session.
A category's picture needs storage, an upload and a page in admin, and the number of products on sale is not in the API yet.
The bar with news needs a sentence kept by the API and a page in admin.
So #408 builds what does not need the API, and what every later page uses, first:

| Ticket | Builds |
|---|---|
| **#408 (this one)** | The width, the four pairs, the header, the footer, the cards of products, the front page's first part and the frame of the tiles |
| #436 | A category's icon (one of 24) and picture, and its number of products on sale, in the API and in admin |
| #437 | The tiles and the side menu filled with them |
| #438 | The thin bar with news |

The designs of the other pages (#409 to #427) need only the shared look, so they need not wait for #436 to #438.

## The change in one paragraph

Every page for shoppers is now as wide as the pick says, through one class list, `PAGE_WIDTH`.
On a laptop the header has two rows: the logo, a large search, "Sign in", "Wishlist" and "Cart" with their words, and below them "All categories" and the categories by name.
The footer is sage, with "Who sells" first on a white card.
A product's picture reaches the edges of its card, with the discount in lime on its top left corner and the heart on its top right one.
The front page begins with a soft gradient that holds the title and "Shop by category", whose tiles have the frame of the pick and wait for #436 and #437 to show a picture and a number.
The four faint pairs are gone everywhere, and the build and the browser tests refuse them.

## The shared pieces

### The width of a page

`PAGE_WIDTH` in `web/src/components/ui/page-width.ts` is `mx-auto w-full max-w-7xl px-4 sm:px-8`: at most 1,280 pixels with 32 at each side, and 16 at each side on a phone.
Every part that lines up with the header takes it: the two rows of the header, the footer, the bars at the bottom (`PriceBar`, `CompareBar`), and the pages that were `max-w-5xl` (the front page, the lists of products, the search, a product, compare, the cart and the checkout, and the page "not found").
Pages that are narrow on purpose, for reading, stay narrow: the orders, the confirmation and the page that pays (`max-w-3xl`). Their own designs (#413, #415) look at them.
32 pixels begin at `sm` (640 pixels), because a tablet has the room (delegated choice).

### Links

`LINK` in `web/src/components/ui/TextLink.tsx` is the one look of a link in a text: `secondary-foreground` with a line under it, and `foreground` under the mouse.
`TextLink` uses it, and so do the email and phone of "Who sells", the order number on an order's page and the tracking link in admin, which had written teal themselves.
A link that stands alone in a list, such as in the footer or the header's row of categories, has no line until the mouse is on it, as before: its place says that it is a link.

### The focus ring

`globals.css` draws one ring for everything that the keyboard reaches.
It now takes `primary-dark` in place of the theme's `ring`, 2 pixels wide and 2 pixels away from what it marks, so it stands on the page's background and not on a teal button.
`--ring` keeps its value, because no value of the theme changes; nothing uses it any more.
In a list that scrolls, the ring stands inside (`-outline-offset-2`), so the list does not cut it off.

### A second line on a quiet panel, and success

The badges and "In stock" already show a word in `foreground` beside a green dot (#53, #121), and nothing wrote white on green or green text.
Only the round sign of a message (`Message`, such as "Our first products are coming") and of the order's confirmation drew its icon in `muted-foreground` on `muted`; both take `foreground`.
These two answers make the pairs refused, so that nobody can bring them back.

### The contrast tests

- `web/tests/colours.ts` has no list `KEPT_FOR_NOW` any more. All five faint pairs of the first version join `REFUSED`, beside white on teal.
- `web/tests/contrast.test.ts` measures the new pairs (`foreground` on `muted`, `secondary-foreground` on white, and the ring in `primary-dark` on white, `muted`, sage and `card`), refuses the five in any class list of `web/src`, and checks that the focus rule of `globals.css` draws `primary-dark` with its gap.
- `look()` in `web/e2e/shop.ts` lets axe find every faint pair on a real page: nothing is let through any more.
  **The one exception is the shop's name in the logo**, whose second part is teal: WCAG does not ask contrast of a logo.
  `look()` lets through the teal half of the name only where it stands right beside the logo's picture: beside its drawing in `Logo` (`web/src/components/brand/Logo.tsx`), and beside its picture in the layout of the emails (`api/notification/src/main/resources/email/parts/layout.html`).
  The same words anywhere else, and every other faint pair, are refused.
  The `Logo` component itself does not change, because its words must stay those of the first version (#354).

### Buttons, badges and cards

- `Button` and `buttonStyle` have one more size, `wide`: as wide as the place, 44 pixels high, with less room at the sides, so "Choose a version" fits a card on a phone.
- `Badge` has one more kind, `accent`: dark text on lime (8.83), for the discount on a card's picture.
- **A card of a product** (`ProductCard`): white, a thin border, corners of 10 pixels, and nothing around the picture, which reaches the card's edges.
  The picture stays on white, as `ProductPicture` draws it, because every picture is a JPEG without see-through parts: the drawing's sage ground would show a white box on it (delegated choice).
  The discount stands in lime on the picture's top left corner, and the heart on its top right one.
  The discount comes after the price in the page, so a screen reader still says the price first, and only its place on the screen moves: `Price` with `isOnCard`.
  It lets every press through to the link of the card.
  "Add to cart" and "Choose a version" are as wide as the card.
  The cards stand 12 pixels apart on a phone and 20 on a laptop, in every list.

### The side panel opened by two buttons

On a laptop the button of the side menu stands in the header's second row as "All categories"; on a phone it is the icon in the first row.
One menu has two buttons, so `SidePanel` takes an `id` and `buttonOnPhoneOnly`, and `PanelButton` is a second button that opens a panel by its `id`.
Like the first, it works without JavaScript (`command` and `commandfor`), and the focus comes back to it when the panel closes.
The menu itself stays as it is until #437.

## The header

| Place | Laptop (from 1,024 pixels) | Phone |
|---|---|---|
| First row | The logo, the search taking the free room, "Sign in", "Wishlist" and "Cart" with their words | The menu's icon, the logo, the account and the cart |
| Second row | "All categories" (a `secondary` button) and the top categories by name | The search |

- **"Wishlist" is new.** It leads to `/account/wishlist`, which leads a stranger to sign in first. On a phone it stays in the footer, as the pick drew it.
- **The categories by name** are the top ones, in the order of the API, in one row. When they do not fit, the row scrolls sideways inside itself, and the page never gets wider; each link stays reachable by the keyboard, which scrolls it into sight (delegated choice). An empty shop has no second row at all, as it has no menu.
- **The whole header stays in sight on a laptop,** as since #118, and the browser keeps room for it above what the keyboard reaches (`lg:scroll-pt-36` on the page, for about 130 pixels of header).

## The footer

- Sage, `bg-secondary`, with its text and links in `secondary-foreground` (7.18).
- **"Who sells" first**, whole, on a white card (`rounded-xl`, `shadow-sm`), in three columns from `sm` and one on a phone. Its quiet words stay `muted-foreground` on white (4.67).
- Then the logo with one sentence about the shop, "What we sell" in two columns, and "Your account", as five columns of two, two and one.
- **On a phone the logo stands above the card.** The card comes first on a laptop through its place in the grid; nothing that the keyboard reaches stands between the two, so the order of Tab is the same.
- **Before an admin has typed who sells, there is no card at all**, as since #171.

## The front page

- **A soft gradient** (`gradient-hero`) across the whole width holds the title, "Electronics online in India" (`text-4xl`, `text-3xl` on a phone), the sentence about the shop, and "Shop by category" (`text-2xl`).
- **"See what is new"** on a laptop leads down to "New in the shop", when there is something new.
- **The tiles** have the frame of the pick: 3 in a row 20 pixels apart, 2 on a phone 12 apart, `rounded-xl`, a border, `bg-card`, the name as a heading (`text-xl`, `text-base` on a phone) that the whole tile leads with, and on a laptop the categories inside as links.
  Under the mouse a tile rises by 4 pixels with `shadow-xl`, and its name gets a line in `primary-dark`.
  A long name takes the lines it needs.
  The picture or icon above the name, and the number of products, come with #437.
- **"New in the shop"** shows 4 cards in a row (2 on a phone), and "What you can count on" stays as it was.
- An empty shop still says "Our first products are coming", and shows no tiles.

## The new parts that wait for the owner

Real facts about the shop, a WhatsApp number in the header and social media in the footer are not built, and nothing stands in their place: no empty box, no sample number, no "coming soon".
They come when the owner gives them, each with a ticket of its own.

## What later tickets must do

- **Every later page** takes `PAGE_WIDTH` for its width and `LINK` (or `TextLink`) for a link in a text, and never writes teal text, `muted-foreground` on `muted`, white on green or green text: the build and the browser tests refuse them.
- **#436:** the icon, the picture and the number of each category, in `GET /api/v1/categories` with one query whatever the number of categories.
- **#437:** the picture or icon in the tiles' box, 236 pixels high on a laptop and 136 on a phone, on `bg-secondary`; the number under the name; the side menu at 400 pixels (340 on a phone) with a picture of 56 pixels and a button for the categories inside; grey boxes of the same size while loading.
- **#438:** the bar with news above the first row of the header, inside `ShopFrame`.
- **#409 to #427:** draw with these pieces; a new shared piece joins this document's list and [design-system.md](../high-level/design-system.md).
- **The admin pages** keep their own frame (`max-w-5xl`) until #423 and #425.

## What is cut

- **A banner and products picked by an admin:** the owner said not at launch.
- **A dark look:** the owner said no.
- **A sticky first row alone:** the header stays in sight whole, as before. Only its first row could be kept in sight by moving the second out of the header, which would split one landmark in two.
- **The menu of the pick** (pictures, numbers, a button for what is inside): #437, because it needs #436.

## Risks

- **A shop with many categories** makes the header's second row scroll sideways. A family shop has about ten, which fit on a laptop.
- **A long name of the shop** still fits the first row of a phone up to about 14 characters (#352); the first row lost nothing on a phone.
