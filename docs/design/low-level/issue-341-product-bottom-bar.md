# E09-15 The price and "Add to cart" at the bottom of a product's page on a phone

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22), in `web/src/components/product/PriceBar.tsx`, `web/src/components/store/BottomBars.tsx` and the page of a product.**
Ticket: #341 (E09-15), part of epic #19.
Test plan: [../test/issue-341-product-bottom-bar.md](../test/issue-341-product-bottom-bar.md)
Builds on: [the page of a product (#113)](issue-113-product-page.md), [compare (#115)](issue-115-compare-products.md), [in stock on the page (#121)](issue-121-product-availability.md), [the guest cart (#125)](issue-125-guest-cart.md) and [the cart drawer and the count (#128)](issue-128-mini-cart-drawer.md).

## Words used below

- **Price block:** the part of a product's page with the price, the MRP, "In stock" and "Add to cart" (#113, #121, #125).
- **MRP:** the highest price that the law allows, with all taxes. It is printed on the box.
- **Version:** one thing that somebody can buy, such as the black phone with 128 GB. The address of the page says which one is chosen.
- **Band:** the strip at the bottom of the screen that holds what stays there while the page moves: this ticket's bar and the bar of compare (#115).
- **Sticky:** a part of the page that stays at an edge of the screen while the page moves under it, but only as far as its own place in the page allows. So the band never moves past the end of the page into the footer.
- **Focus:** the one place on a page where the keyboard acts. A screen reader reads what has the focus.
- **Ring:** the line that the shop draws around what has the focus. It stands 2 pixels outside it and is 2 pixels wide.
- **Room for the focus (`scroll-padding`):** a strip at an edge of the screen that the browser treats as covered. When the keyboard moves the focus to something outside the screen, the browser moves the page until that thing stands clear of the strip.
- **Client island:** a small part of a page that runs in the browser, inside a page that the server built. The rest of the page stays the same for everybody.
- **Portal:** a way for a part of a page to show its content in another place of the page, here in the band. React calls it `createPortal`.
- **Screen reader:** a program that reads a page aloud, for people who cannot see it.
- **Region:** a named part of a page that a screen reader can jump to, such as "Compare".
- **`lg`:** the width from which the shop shows its laptop layout, 1024 pixels.

## Why

On a phone, the price and "Add to cart" stand under the pictures (#113), on or just below the first screen.
On an iPhone 15 the square of the pictures, the brand and the name fill the first screen, and the price begins below it (seen in the browser tests of this ticket).
Then come the delivery check, the choices of a version, the description, the specifications and the details that the law wants.
A shopper who reads all that and then wants the phone has to scroll back up to the button.
A bar at the bottom of the screen keeps the chosen version's price and its button in reach, as the design skill plans ("Mobile product page: a sticky bottom bar with the price and add to cart").

## What was decided before

- The store's colours, fonts and theme are fixed (owner, 2026-09-13, decisions.md: "The store's colours, fonts and theme are fixed").
- Every amount comes from the server, and the website works none out (polluxkart-commerce, polluxkart-frontend).
- Catalog pages read no cookie and are the same for everybody. What differs for one shopper runs in the browser (owner, 2026-09-13, decisions.md: "Frontend: Next.js with TypeScript, server-rendered"; #121, #128).
- "Add to cart" keeps the shopper on the page, with its own sentence and a link to the cart (delegated choice, 2026-12-21, decisions.md: "The guest cart").
- Shoppers never see a number of units left (delegated choice, 2026-12-21, decisions.md: "In stock on the page of a product").
- The bar of compare stands at the bottom of every page with products, as a part of the page that stays there until the footer comes (delegated choice, 2026-12-21, decisions.md: "Comparing products").

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-22), in [decisions.md](../../platform/decisions.md), "The price and Add to cart at the bottom of a phone".
None was very important in the sense of the owner's rule. The owner can change each.

1. **The bar shows only once the price block has gone out of sight,** above or below the screen.
   Where the price block stands on the first screen, a bar there would say the same price twice, and two buttons with the same words would stand on one screen.
   Where it begins below the first screen, as on an iPhone 15, the bar is there from the start and brings the price onto the first screen.
   Also possible: always on a phone. That costs a strip of about 60 pixels of the first screen for something that is already there.
2. **The two bars stand one above the other, in one band:** the price and "Add to cart" on top, and the bar of compare at the very bottom, where it stands on every page.
   The band is one sticky part of the page, so neither bar can cover the other, and neither can cover the footer.
   Also possible: one bar with both. On a phone 360 pixels wide, the price, "Add to cart", the sentence of compare, "Clear" and "Compare" do not fit in one line.
   The design of #115 thought two bars at the bottom of a phone one too many. Both show only while a shopper has chosen products to compare and has scrolled away from the price block, and together they are about 120 pixels of a screen of 780.
3. **Only on screens narrower than `lg`:** phones, and tablets held upright.
   On a laptop the price block stands beside the pictures, and the header with the cart stays at the top of the screen. A bar would take a strip of the screen while somebody reads.
   Also possible: on every screen.

From building it:

4. **The room for the focus is measured, not guessed.** It is the height of the band, plus 8 pixels for the ring.
   Before, the main layout kept a fixed 128 pixels while the bar of compare stood there (`has-[#compare-bar]:scroll-pb-32`). That was too little for the bar of compare with a long sentence on a phone and this bar above it, and it was nothing for this bar alone.
5. **While the bar is hidden, it keeps its place in the band, invisible.** Presses and taps go through it to the page behind.
   So the room for the focus is the same whether the bar shows or not.
   Otherwise the keyboard could move the page down to the next link, which moves the price block out of sight, and the bar that then appears would stand over that link.
6. **When the band grows over what has the focus, the page moves that thing above the band.**
   This happens when a shopper ticks "Compare" with the keyboard near the bottom of the screen, and the bar of compare appears over the box that they just ticked. It was so since #115.
7. **The bar stays while the focus is inside it,** also when the price block comes back into sight. Otherwise the button would vanish under the keyboard.
8. **For a version that is out of stock, the bar says "Out of stock" and has no button,** from the same answer as the line under the price (#121).
   When nobody could check the stock, the bar has the button, as the page does, and the server decides.
9. **The bar shows the price and the MRP, as the price block does,** with the MRP crossed out only when the price is lower.
   The percentage and "Inclusive of all taxes" stay in the price block, because a phone has no room for them in one line.
10. **Its "Add to cart" says the product's name to a screen reader:** "Add to cart Samsung Galaxy A56".
    After a press, its sentence stands on a line of its own in the bar, under the price and the button.
11. **Another version starts without the sentence of the one before,** in the bar and in the price block.
    Before, "Added to your cart." of the black phone stayed under the button of the green one after a choice.

## What the shopper sees

### On a phone

| Where the shopper is | At the bottom of the screen |
|---|---|
| The price block is in sight | Nothing new. The bar of compare, when products are chosen |
| The price block has gone out of sight, above or below | The bar: the price of the chosen version, its MRP, and "Add to cart" |
| The same, with products chosen to compare | The bar, and under it the bar of compare |
| The end of the page | The band stands above the footer, and the page goes on to the footer |
| The version is out of stock | The bar: the price, its MRP, and "Out of stock" with a red dot, without a button |
| Nobody could check the stock | The bar with "Add to cart" |

- The bar's price is the price block's: the same version from the address (`versionFor`), the same numbers of the API, written by `formatPaise`.
- A press of its "Add to cart" sends the price that the bar shows as `priceSeenPaise` (#127), and the count on the cart button in the header follows by itself (#128).
- After the press, a line under the price says "Added to your cart. Go to your cart", or why it did not work, as beside the button of the price block.
- Choosing another version changes the bar's price and what its button adds.
- The bar has the background and the line along its top of the bar of compare, from the fixed theme.

### On a laptop

Nothing changes. The price block stands beside the pictures.

### The keyboard and screen readers

- The bar is a region named "Price and cart", between the page and the bar of compare, so the keyboard reaches it after the page and before the footer.
- Its button is 44 pixels high, and is named "Add to cart Samsung Galaxy A56". The name starts with the words that the button shows, as WCAG 2.5.3 ("Label in Name") wants.
- While the bar is hidden, the keyboard and screen readers pass over it, as over anything that cannot be seen.
- The bar stays while the focus is inside it.
- Its price is no status region, so a screen reader does not read it out each time it appears. The price block's own status region says a new price after a choice (#113).
- Its button's sentence after a press is a status region of its own, as for every "Add to cart" (#125).
- What the keyboard leads to never stands behind the band: the room for the focus is the band's height, and grows and shrinks with it.

### Without JavaScript

There is no bar, because its button would do nothing.
The price block says "Adding to the cart needs JavaScript.", as before.

## The cost

- **The page stays the same for everybody, and is kept.** The bar is a client island, and the server sends no new part for it. It reads no cookie.
- **No request.** The bar has the numbers that the page has already.
- **Two observers in the browser:** one that says when the price block leaves or comes into sight (`IntersectionObserver`), and one that says when the band changes its height (`ResizeObserver`). Neither does any work while nothing moves in or out of sight.
- **Scripts:** a few kilobytes on the page of a product, and the band on every page. Every page stays within its 180 KB, which `web/tests/addresses.test.ts` checks.

## How it is built

### The band: `BottomBars` in `web/src/components/store/BottomBars.tsx`

A client island in `ShopFrame`, between the page and the footer, in place of the bar of compare alone.

```tsx
<BottomBars>
  <CompareBar />
</BottomBars>
```

- It is the one sticky part at the bottom: `sticky bottom-0 z-10`. The bar of compare is no longer sticky itself.
- It holds an empty box with the id `page-bar` (`PAGE_BAR`) above the bar of compare. A page puts its own bar there with a portal.
- It lets presses through (`pointer-events-none`), and each bar takes them again where it shows (`pointer-events-auto`). So an invisible bar covers nothing.
- It measures its own height with a `ResizeObserver`, and writes it with 8 pixels more into the CSS variable `--bottom-bars` of the page (`<html>`). The main layout says `scroll-pb-(--bottom-bars)`.
  When it is gone, such as on the admin pages, the variable goes too.
- When it grows while the focus is on something of the page that it now covers, it moves that thing into sight with `scrollIntoView({ block: 'nearest' })`. The browser then keeps the room for the focus. It leaves alone what is inside the band, what is inside an open dialog, and what is out of sight anyway.
- It does the same 100 milliseconds after something of the page got the focus, when that thing is still under the band (#385). Safari moves the page a moment after the focus, and not at all when the page moves in between.
  After a press with the mouse it does nothing (`:focus-visible`), because the page would move away under the pointer.

### The bar: `PriceBar` in `web/src/components/product/PriceBar.tsx`

A client island that the page of a product puts around its price block:

```tsx
<PriceBar sku={version.id} pricePaise={version.pricePaise} mrpPaise={version.mrpPaise} inStock={inStock} name={fullName(product)}>
  <div className="space-y-3"><Price /><Availability /></div>
  {inStock === false ? <p>…</p> : <AddToCart key={version.id} … />}
</PriceBar>
```

- Around what it gets, it puts a box, and watches that box with an `IntersectionObserver`. The bar shows while no part of the box is in sight, or while the focus is inside the bar.
- It puts the bar into `PAGE_BAR` with `createPortal`. It finds that box in the browser only (`useSyncExternalStore`), so the server's page holds no bar, and the browser's first picture of the page is the server's.
- The bar is `lg:hidden`, and `invisible` while it does not show.
- It renders its "Add to cart" with `key={sku}`, so another version starts without the old sentence.

### "Add to cart" in a bar: `AddToCart` with `isInBar`

- The button stands in the bar's row, beside the price, and the status region takes a line of its own below the row. The parts of `AddToCart` take their places in the bar's row directly (`display: contents`), so one component still makes every "Add to cart".
- Everything else is as on the page: one press, one request, `addToCart` from `web/src/lib/cart.ts` through `fromCart`, and the sentences of `explain`.

### The page of a product

- The price block and its button stand inside `PriceBar`, with the same space between them as before.
- The price block's own `AddToCart` gets `key={version.id}` too.
- Nothing else changes, also not the calls to the API.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A phone opens the page at the top | The price block is in sight, so there is no bar |
| The shopper scrolls down past the button | The bar appears, with the price block's price |
| The shopper scrolls back up to the price block | The bar goes, unless the focus is inside it |
| The back button opens the page scrolled down | The bar is there at once |
| A phone whose first screen ends above the price block, such as an iPhone 15 or a phone held sideways | The bar is there from the start, because the price block is not in sight. When the shopper reaches the price block, the bar goes |
| Another version is chosen | The bar shows its price, and its button adds it. No sentence of the old version stays |
| The version is out of stock | "Out of stock" in the bar, and no button |
| Nobody could check the stock | The bar has the button, and the server decides, as on the page |
| The bar's "Add to cart" is refused, or the API does not answer | The reason in the bar, on its own line. The bar grows, and the room for the focus with it |
| The bar's "Add to cart" works | "Added to your cart. Go to your cart" in the bar, and the count in the header follows |
| Products are chosen to compare | The bar stands above the bar of compare, and neither covers the other |
| The shopper ticks "Compare" with the keyboard near the bottom of the screen | The bar of compare appears, and the page moves the box above the band |
| The end of the page | The band stands above the footer, and covers nothing of it |
| A picture opens as large as the screen, or the cart drawer opens | They stand over the band, as over the rest of the page |
| A laptop, or a tablet held sideways | No bar |
| JavaScript is off | No bar. The price block says that adding needs JavaScript |

## Not covered, on purpose

- **Cards in lists** get no bar. Each card has its own "Add to cart" (#125).
- **The percentage, "Inclusive of all taxes" and the name of the version** do not stand in the bar. The price block says them, and a phone has no room for them beside the button.
- **A slide or a fade when the bar appears.** It appears at once, as the bar of compare does, so nothing waits for it.
- **A bar on a laptop** (question 3).

## What later tickets must do

- **Anything else that stays at the bottom of the screen** joins the band in `BottomBars`, or a page puts it into `PAGE_BAR` with a portal, as `PriceBar` does. It is never sticky on its own, or it can cover the other bars and the focus.
- **#129 (wishlist):** when the page of a product gets a button for the wishlist, it stays in the price block. The bar keeps one button.
- **#160 (reviews):** the stars stay in the price block too.
