# E11-04 The cart drawer and the count of the cart

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22), in `web/src/components/cart/`, `web/src/components/store/` and `web/src/lib/known-cart.ts`.**
Ticket: #128 (E11-04), part of epic #21.
Test plan: [../test/issue-128-mini-cart-drawer.md](../test/issue-128-mini-cart-drawer.md)
Builds on: [the guest cart (#125)](issue-125-guest-cart.md), [the signed-in cart and the merge (#126)](issue-126-signed-in-cart-merge.md) and [the notices in the cart (#127)](issue-127-cart-notices.md).

## Words used below

- **Drawer:** a panel that slides in over the page from one side, and goes away again, so the shopper never leaves the page they are on.
- **Count:** the small number on the cart button in the header, which says how many things are in the cart.
- **Client island:** a small part of a page that runs in the browser, inside a page that the server built. The rest of the page stays the same for everybody.
- **Dialog:** a part of a page that sits over the rest and asks for attention first. A modal dialog keeps the keyboard inside until it closes.
- **Focus:** the one place on a page where the keyboard acts. A screen reader reads what has the focus.
- **Screen reader:** a program that reads a page aloud, for people who cannot see it.
- **Name of a button:** what a screen reader says for it, and what somebody who works the computer by voice says to press it ("click Cart"). The words that the button shows must stand in its name, in the same order (WCAG 2.5.3, "Label in Name").
- **Status region:** a part of a page that a screen reader reads out by itself when its text changes (`role="status"`).
- **First-load JavaScript:** the scripts that a browser must download before a page works. Less is faster on a phone.
- **Lazy loading:** loading a part of the scripts only when somebody needs it, and not with the page.
- **Back-forward cache:** a copy of a whole page that a browser keeps, to show it at once after the back button. Its scripts do not start again.
- **Request:** one question from the browser to the API. Its **answer** comes back later, and two answers can come back in another order than their requests left.

## Why

Until now the cart button in the header was a plain link to `/cart`.
A shopper who added something saw "Added to your cart." beside the button, and nothing else changed: the header did not say that the cart held anything.
To see the cart or change a quantity, they had to leave the page.
The drawer shows the cart over any page, and the count says on every page how much the cart holds.

## What was decided before

- The storefront is Next.js, built on the server, and pages for everybody never read a cookie (owner, 2026-09-13, decisions.md: "Frontend: Next.js with TypeScript, server-rendered"; [polluxkart-frontend skill](../../../.claude/skills/polluxkart-frontend/SKILL.md)).
- The store's colours, fonts and theme are fixed (owner, 2026-09-13).
- Faint colour pairs stay as the first version had them until the owner answers #48 (delegated choice, 2026-12-20, decisions.md: "Text that is hard to read").
- Every amount comes from the server (polluxkart-commerce), and the notices of #127 are those of `web/src/lib/cart.ts`.
- "Add to cart" keeps the shopper on the page, with its own sentence and link (delegated choice, 2026-12-21, decisions.md: "The guest cart").
- A read of the cart never moves the price seen, so the count may read the cart on every page (delegated choice, 2026-12-22, decisions.md: "Notices in the cart").

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-22), in [decisions.md](../../platform/decisions.md), "The cart drawer and the count". None was very important in the sense of the owner's rule. The owner can change each.

1. **The drawer opens only when the shopper presses the cart button.** "Add to cart" keeps its own sentence and its link to the cart.
   Also possible: open it after every add. A drawer that opens by itself takes the focus away from the page that the shopper is on, and covers that page, on a phone most of all.
2. **The drawer shows what `/cart` shows:** for each line its photo, name, version, price of one, the notices of #127, the quantity with minus and plus, the amount and "Remove", and above the lines the subtotal.
   Every amount comes from the server's answer, through the same functions of `web/src/lib/cart.ts`, and the drawer works nothing out.
   Also possible: names and quantities only. Then the shopper would not see a new price or a line out of stock until the cart page.
3. **On a phone the drawer comes in from the side, as on a laptop,** like the menu of categories and the filters do, so the shop has one motion for a panel.
   It comes from the right edge, where the cart button stands. The menu of categories still comes from the left, where its button stands.
   Also possible: up from the bottom on a phone, which would be a second kind of panel.
4. **The drawer offers "View cart", and no "Go to checkout",** because there is no checkout yet (#131). When #131 builds it, the drawer can gain "Go to checkout".

From building it:

5. **The count is the number of things in the cart,** `units` of the answer, the same number as "Subtotal (3 items)".
   Above 9 it shows "9+", as the first version did, and a screen reader hears the real number.
   The number stands over the corner of the icon, beside the button and not inside it, so the button shows only "Cart", which its name "Cart, 3 items" holds.
   Inside the button, it showed "3Cart", which no name holds word for word, and the browser test found that (see the test plan).
   It had the first version's colours, white on teal, one of the five faint pairs that waited for the owner's answer to #48.
   Since 2026-12-23 it has dark text on teal, as the owner chose for the buttons ([issue-48-dark-text-on-teal.md](issue-48-dark-text-on-teal.md)).
6. **The count asks `GET /api/v1/cart` from the browser,** the same request as the page of the cart. The API gets no new address.
   Also possible: an address that answers only the number. It would still have to merge a guest cart (#126) and count only what is on sale, so it would do the same work, and its number could differ from the drawer's.
7. **The answer of the request that left last wins,** wherever it shows: the count, the drawer and the page of the cart.
8. **The drawer asks for the cart anew every time it opens,** so prices and stock are those of now, and shows what the browser knows meanwhile.
9. **In the drawer the subtotal and "View cart" stand above the lines,** so they are in reach without scrolling past 50 lines.
10. **`JoinCarts` of #126 is gone.** The count's request on every page does its work: its answer merges a guest cart and makes the browser forget the cookie.
11. **The bar at the bottom of a product's page on a phone** moved to a ticket of its own, #341, because it shares the bottom of the screen with the bar of compare, and this ticket was full.

## What the shopper sees

### The count

- The cart button in the header shows a small round number on its icon, as soon as the browser knows that the cart holds something.
- An empty cart, and a cart that nobody could read, show no number.
- The number follows every change of the cart in this tab without a reload: "Add to cart" on any page, a press in the drawer, and a press on `/cart`.
- The button's name for a screen reader is "Cart" for an empty cart, and "Cart, 1 item" or "Cart, 12 items" otherwise. The name starts with the word that the button shows.
- The name is not a status region, so a screen reader does not read the count out on every page. It reads it when the shopper comes to the button. After an add, "Added to your cart." beside the button says what happened.
- The number sits over the icon, so the header does not move when it arrives.

### The drawer

The cart button opens a panel from the right edge of the screen, over the page, with a dark area beside it.

| The cart | The drawer shows |
|---|---|
| Not known yet | Grey boxes in the shape of the lines, and "Loading your cart" for a screen reader |
| Not known, and the request failed | "That did not work", the reason in plain words, "Try again" and the reference for support |
| Empty | "Your cart is empty", "What you add to your cart waits here until you order it." and "Go shopping" |
| With lines | The subtotal with "Inclusive of all taxes." and "Delivery is worked out at checkout.", "View cart", the sentences of #126 and #127 above the lines, then the lines |

- The title of the panel is "Your cart". It names the dialog for a screen reader.
- Each line is the line of `/cart`, with a smaller photo, and its presses do what they do there: one request, and the whole cart of the answer.
- After a press, the status region says what the press did, and then every notice that the answer brought, as on `/cart` (#127).
- A refused press says why on its line, and the cart stays as it was.

### The keyboard and screen readers

- The cart button opens the drawer with Enter or Space, and the focus goes to the first button inside, "Close".
  A dialog gives the focus to the first thing inside that can take it, so the title and the prices can take it only at the moment they get it (`focusOn` in `web/src/lib/focus.ts`), and no longer once the focus goes on.
- The keyboard stays inside the drawer while it is open. Tab and Shift+Tab go round inside it.
- Escape closes the drawer, and so do "Close", a press on the dark area, and every link inside it. The focus goes back to the cart button.
- After "Remove", the focus goes to the drawer's title, because the line and its buttons are gone.
- After "OK" on a new price, the focus goes to the line's price, as on `/cart`.
- After minus and plus, the focus stays on the button that was pressed.
- Every button is at least 44 by 44 pixels.
- When the device asks for less motion, the drawer appears without sliding (`prefers-reduced-motion`, built into `globals.css`).

### Without JavaScript

The cart button still opens the panel in browsers that know the `command` attribute, which is every current one.
The panel then says "Your cart opens here with JavaScript." and shows "View cart", a plain link to `/cart`.
A shopper without JavaScript cannot add anything ("Adding to the cart needs JavaScript."), so their cart is empty anyway.

## The cost

- **Pages for everybody stay the same for everybody, and are kept.** The count and the drawer are client islands: the server never reads a cookie for them.
- **One request of the browser on each page that it loads,** and one more each time the drawer opens. Moving between pages of the shop does not ask again, because the header stays, and every change in this tab tells the count by its answer.
- **A stranger without a cart costs the API nothing:** without the cookie of a cart and without a session, the API answers an empty cart without a query (#125).
- A guest with a cart, and a signed-in shopper, cost what the page of the cart costs: one query of the cart's own, one question to catalog and one to inventory, however many lines the cart holds (#127). A signed-in shopper with an empty cart costs one query.
- The request counts against the limit of 600 requests a minute for each address, as every request of a page does.
- **Scripts:** the count and the button come with every page. What the drawer shows, its lines, buttons and sentences, loads only when somebody opens it the first time. `web/tests/addresses.test.ts` checks that the first load of the front page holds no part of the drawer's lines, and that every page stays within 180 KB.

## How it is built

### What the browser knows of the cart: `web/src/lib/known-cart.ts`

One place in the browser holds the newest answer of the cart, as `web/src/lib/visitor.ts` does for who is signed in.

```ts
export interface Known { cart: Cart; asked: number }

export function useKnownCart(): Known | null   // null until an answer came
export async function fromCart(send: () => Promise<Cart>): Promise<Cart>
export function cartOfPage(cart: Cart): void
export const askForCart = () => fromCart(() => unwrap(browserApi.GET('/api/v1/cart')))
export const requestsSoFar = (): number
```

- **Every request of the cart goes through `fromCart`.** `addToCart`, `changeQuantity`, `removeFromCart` and `seePrice` in `web/src/lib/cart.ts` do, so no screen can forget to tell the count.
- **Each request gets the next number when it leaves.** An answer is taken only when no answer of a later request was taken before it.
  So a read that left before a press of plus, and came back after its answer, does not bring back the old quantity.
- **`cartOfPage`** gives the cart that the server read for `/cart` a new number, so the count and the drawer show what the page shows.
- A failed request changes nothing that is known, and throws to its caller.
- Tests begin with `forgetCart()`, because the browser keeps what it knows from one test to the next.

### The count and the button: `CartDrawer` in `web/src/components/cart/CartDrawer.tsx`

A client island in `ShopHeader`, in place of the link `CartLink` and of `JoinCarts`.

- On its first start in a page, it calls `askForCart()`, and again when the back-forward cache shows the page again (`pageshow` with `persisted`), as `AccountLink` asks who is signed in.
  A failure is caught and shows nothing: the next page asks again.
- It renders `SidePanel` with the title "Your cart", from the right, wider than the menu, with the name of the button, the icon with its number, and the word "Cart" beside it on screens from `sm` up.
- On every open it calls `askForCart()` again, and keeps a failure only to show when no cart is known.

### The panel: `SidePanel`

`SidePanel` (`web/src/components/store/SidePanel.tsx`) is the browser's own `<dialog>`, opened with `command="show-modal"`. Six new properties, all optional, so the menu and the filters stay as they are:

| Property | What it does |
|---|---|
| `side` | `'left'` (as before) or `'right'`: the edge it comes from |
| `isWide` | 11 twelfths of a phone's width, at most 24 rem (384 pixels), in place of 4 fifths and 20 rem. Since #437 it is `width="wide"`, beside `width="menu"` for the menu |
| `label` | The name of the button, when its content alone does not say all, as the count does |
| `beside` | Shown over the button and outside it, such as the number of the count |
| `onOpen` | Called when the button opens the panel |
| `titleRef` | Lets the content give the focus to the title with `focusOn`, which the title takes only then |

### What the drawer shows: `CartInDrawer`, loaded at the first open

`web/src/components/cart/CartInDrawer.tsx` is loaded with `React.lazy` inside `Suspense`, only after the first open. Until it has arrived, the drawer shows the same grey boxes as while the cart loads.

### One line, shared with `/cart`: `web/src/components/cart/Lines.tsx`

The line of #125 to #127 moves out of `CartLines` into `Lines.tsx`, so the page and the drawer show and change a line in one way:

- `useCartChanges(cart)` holds what a press needs: which line is busy, the mistake of a line, and the news for the status region. `change(line, work, done, then)` sends one request at a time.
- `LineList` shows the lines of a cart with their presses, and `isCompact` gives them a smaller photo.
- `Notes` shows the sentences above the lines, `Subtotal` the subtotal and its two sentences, and `News` the status region.
- The id of a line's price, where the focus goes after "OK", begins with an id of its list (`useId`), so the page and the drawer never share one.
- `CartLines`, the page, shows `useCartOfPage(first)`: the cart that the server read, until a later answer came, and then that answer. So a press in the drawer over `/cart` changes the page behind it too.
- The status region stays in its place when the last line goes, so a screen reader hears "Galaxy A56 is out of your cart." before "Your cart is empty".

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A stranger opens any page | One `GET /api/v1/cart`, an empty cart without a query, no number |
| A guest adds a phone on its page | "Added to your cart." beside the button, and the count shows 1 without a request more |
| A signed-in shopper with a guest cart loads a page | The count's request merges the guest cart, its answer forgets the cookie, and the number is that of the merged cart (#126) |
| The cart's request fails on loading a page | No number, nothing on the page, no error in the browser's console from us |
| The drawer opens while the API does not answer, and nothing is known | "That did not work", the reason, "Try again" and the reference. "Try again" asks again |
| The drawer opens while the API does not answer, and a cart is known | The drawer shows the known cart. Its presses say on their line when they fail |
| A read leaves, then a press of plus, and the read comes back last | The count and the drawer keep the answer of plus |
| Plus in the drawer, over `/cart` | The line on the page behind shows the new quantity too |
| The last line removed in the drawer | "Your cart is empty" in the drawer, the focus on its title, the count gone |
| The cart changed in another tab | This tab shows the change at its next page load, and when the drawer opens |
| The back button shows a page from the back-forward cache | The count asks again, so it is not the count of before |
| 12 things in the cart | "9+" on the icon, and "Cart, 12 items" for a screen reader |
| A line short of stock or with a new price | The same sentences as on `/cart`, with "OK" |
| A link in the drawer, such as a product's name | The drawer closes, and the next page opens |
| `/cart` with the drawer open, then "View cart" | The drawer closes, and the page of the cart opens again |
| A browser without the `command` attribute and without JavaScript | The button does nothing. Such a shopper cannot add anything either |

## Not covered, on purpose

- **"Go to checkout"** in the drawer comes with checkout (#131).
- **A count that follows other tabs at once.** A change in another tab shows at the next page load or open of the drawer. Telling every tab at once needs a channel between tabs for a case that a reload solves.
- **The bar at the bottom of a product's page on a phone** is #341.
- **Reserving stock** happens only when an order is placed (#133), never from the cart or the drawer.

## What later tickets must do

- **#129 (wishlist):** a count of its own can follow the same pattern as `known-cart.ts`, and a move from the wishlist into the cart goes through `fromCart`.
- **#131 (checkout):** add "Go to checkout" under "View cart" in the drawer, and send every change of the cart through `fromCart`.
- **#341 (the bar on a phone):** its "Add to cart" uses `addToCart`, so the count follows by itself.
