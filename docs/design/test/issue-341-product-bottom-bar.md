# Test plan: E09-15 The price and "Add to cart" at the bottom of a product's page on a phone

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-22).**
Ticket: #341 (E09-15).
Design: [../low-level/issue-341-product-bottom-bar.md](../low-level/issue-341-product-bottom-bar.md)

## Words used below

- **Bar:** the price and "Add to cart" at the bottom of a phone's screen.
- **Band:** the strip at the bottom of the screen that holds the bar and the bar of compare.
- **Price block:** the price, the MRP, "In stock" and "Add to cart" of the page itself.
- **Room for the focus:** the CSS variable `--bottom-bars` on `<html>`, which the browser keeps clear when the keyboard moves the page.
- **Stand-in observer:** a test's own `IntersectionObserver` or `ResizeObserver`, because jsdom, the browser of the component tests, has neither. The test says what is in sight and how high the band is.
- **Stand-in API:** `standInApi()` of the website's tests, which answers like the API without one.
- **Axe:** a program that looks for mistakes that keep people with a disability out.

The API does not change, so `make ci-api` runs as it is, and nothing new is planned there.
The checks of `priceSeenPaise` (#127) in the API keep covering what the bar's button sends.

## The band: `web/src/components/store/BottomBars.test.tsx`

| Id | Case | Expected |
|---|---|---|
| T1.1 | The band with the bar of compare in it | The box for a page's bar (`PAGE_BAR`) stands first, the bar of compare after it, both inside the one sticky band |
| T1.2 | The band is 61 pixels high, or 60.4 | `--bottom-bars` on `<html>` is `69px`, its height and 8 pixels for the ring. A part of a pixel counts as a whole one, so the ring is never cut off |
| T1.3 | It grows to 140, then shrinks to 0 | `148px`, then `8px` |
| T1.4 | The band goes, such as on an admin page | `--bottom-bars` is gone from `<html>` |
| T1.5 | Presses where no bar shows | The band lets them through (`pointer-events-none`), and the bar of compare takes them where it shows (`pointer-events-auto`) |
| T1.6 | The band grows over a link of the page that has the focus | The link is moved into sight once, with `block: 'nearest'` |
| T1.7 | The band grows while the focus is above it, inside it, inside an open dialog, or on nothing | Nothing is moved, also not the page itself, which then counts as having the focus |
| T1.8 | The band shrinks | Nothing is moved |
| T1.9 | Something under the band gets the focus, and the browser does not move the page (#385) | It is moved into sight once, a moment later |
| T1.10 | The browser did move the page, somebody pressed with the mouse, or the band is gone | Nothing is moved, and nothing waits any more |

## The bar: `web/src/components/product/PriceBar.test.tsx`

| Id | Case | Expected |
|---|---|---|
| T2.1 | The page as the server makes it | The price block only. No region "Price and cart", and no second button |
| T2.2 | In the browser, while the price block is in sight | The bar stands in the band and is `invisible`, so nobody can see or reach it |
| T2.3 | The price block goes out of sight | The bar is not `invisible` any more |
| T2.4 | It comes back into sight | `invisible` again |
| T2.5 | The focus is on the bar's button, and the price block comes into sight | The bar stays. When the focus leaves the bar, it goes |
| T2.6 | The price ₹29,999 with an MRP of ₹34,999 | "₹29,999" and "MRP ₹34,999", the MRP in `<s>` |
| T2.7 | A price that is the MRP | "MRP ₹32,999", not crossed out |
| T2.8 | Numbers that do not fit together, ₹50 and an MRP of ₹100 | Shown as they came, so the bar worked nothing out |
| T2.9 | In stock, or nobody could check | A button named "Add to cart Samsung Galaxy A56", 44 pixels high (`h-11`) |
| T2.10 | Out of stock | "Out of stock" in red with its dot, as under the price, and no button |
| T2.11 | A press of the bar's button | One `POST /api/v1/cart/items` with the bar's version, 1, and the bar's price as `priceSeenPaise`. "Added to your cart. Go to your cart" in the bar's own status region, and the known cart holds the answer, so the count follows |
| T2.12 | A refused press | The sentence of its code in the bar |
| T2.13 | Another version after a press | The bar shows the new price, and no sentence of the old version |
| T2.14 | Only below `lg`, and where it shows | The bar is `lg:hidden`, and takes presses (`pointer-events-auto`) inside the band that lets them through |
| T2.15 | The page has no band, as in a test of the page alone | Nothing is shown and nothing is watched |
| T2.16 | The page of the server, then the browser takes it over | React finds the same page, and says nothing in the console |
| T2.17 | The page goes | The bar stops watching the price block |

## "Add to cart" in a bar: `web/src/components/cart/AddToCart.test.tsx`

| Id | Case | Expected |
|---|---|---|
| T3.1 | Every test of #125 | Passes unchanged |
| T3.2 | `isInBar` | The parts take the bar's row (`contents`), and the status region its own line (`basis-full`) |

## The page of a product: `web/src/app/(shop)/(store)/p/[slug]/page.test.tsx`

| Id | Case | Expected |
|---|---|---|
| T4.1 | Every test of #113, #116, #121 and #125 | Passes unchanged, with the same two calls to the API |
| T4.2 | The page with the band, and the price block out of sight | The bar has the price of the version of the address, and its button adds that version with that price |
| T4.3 | A version that is out of stock | The bar says "Out of stock", and has no button |
| T4.4 | "Add to cart" of the price block, then another version | No "Added to your cart." under the new version's button |

## The frame: `web/src/components/store/ShopFrame.test.tsx`

| Id | Case | Expected |
|---|---|---|
| T5.1 | Products chosen to compare | The band stands between the page and the footer, and holds the bar of compare. Changed from #115's test, which wanted the bar of compare itself there |

## The size of the website: `web/tests/addresses.test.ts`

| Id | Case | Expected |
|---|---|---|
| T6.1 | Every page for shoppers | At most 180 KB of scripts, as before |
| T6.2 | The page of a product | The same calls to the API as before |

## The whole shop: `web/e2e/price-bar.spec.ts`

On an Android phone and an iPhone, with axe (`look()`) whenever the bar shows. On the laptop the test checks that there is no bar.

| Id | Case | Expected |
|---|---|---|
| T7.1 | A phone opens a product's page, and the page moves to the price block | The bar is not in sight |
| T7.2 | The page moves to the specifications | The bar is in sight, whole, with the price block's price and MRP |
| T7.3 | "Add to cart" in the bar | "Added to your cart." in the bar, and the cart button in the header is named "Cart, 1 item", without a reload |
| T7.4 | One product chosen to compare, then the page moves down | The bar stands above the bar of compare, and their boxes do not overlap |
| T7.5 | The end of the page | The band ends above the footer, and the footer's last link takes a press |
| T7.6 | The keyboard alone, from "Skip to content" to the footer, with a product chosen, then back | At no step is the focus behind something else (`goByKeyboard`), also when the bar appears on the way. Back from the footer, the focus comes to "Clear" of compare, then to the bar's button |
| T7.7 | On a category's page 480 pixels high, the keyboard ticks "Compare" at the very bottom of the screen | The bar of compare appears, and the box is moved above it. This is the case of #115 that the band now mends. A category's page shows it best, because a product's page already keeps the bar's room |
| T7.8 | A version that is out of stock | The bar says "Out of stock", and has no button |
| T7.9 | The laptop, after moving the page down | No region "Price and cart" in sight |
| T7.10 | A phone whose first screen is 480 pixels high opens a product's page | The price block begins below the first screen, and the bar is there from the start, whole, with its price |

## Seen failing

The browser test failed on its first run, in two places, both mistakes of the test and not of the bar:

- **On an iPhone 15 the price block begins below the first screen.** The square of the pictures, the brand and the name fill it, so the bar was there from the start, and T7.1, which wanted the price block in sight when the page opens, failed. The bar did what the design wants. T7.1 now moves to the price block first, and T7.10 checks the first screen of a low phone on purpose. The design no longer says that the price block always stands on a phone's first screen.
- **The keyboard went back from the footer before the bar had come.** The bar comes a moment after the page moved, when the browser says that the price block went out of sight. The test pressed Shift+Tab within a few milliseconds, so the key went past the place of the bar to the page above it, which brought the price block back. Nobody presses keys that fast. T7.6 now waits until the bar can be seen, as a person would.

In the second run, T7.10 failed on the laptop only: there the price stands beside the pictures, on the first screen also of a low window. It now checks the first screen on the phones only, and on the laptop only that there is no bar.

The other 88 runs of the browser tests that touch the bottom of the screen or the page of a product passed: `compare`, `product`, `frame`, `cart-drawer`, `cart`, `availability` and `delivery`, on the two phones and the laptop.

**#115's covered box, seen failing first.** T7.7 was run once more on a website built without the line that moves the focus above the band. It failed on all three devices: the bar of compare stood over the ticked box. With that line, it passes. This is the case of #115 that the band mends.

Photos of a phone, an iPhone and a laptop were looked at by eye. The bar stands above the bar of compare with a line between them, "Added to your cart" takes its own line below the price, and the laptop has no bar. They showed nothing to change.

Then 58 mistakes were planted in the website one after another (`w341.py`), and each was noticed by a named test. A 59th run, which changed nothing, was noticed by none, as it should be. The tests of a part of a pixel (T1.2), of the page itself as the place of the focus (T1.7), of the bar's presses (T2.14), of the red of "Out of stock" (T2.10) and of the end of the watching (T2.17) were added while the mistakes were written, because the first tests would have let those through.

## What a failure of each dependency does

| Dependency | Fails how | The shopper gets |
|---|---|---|
| The API, for the stock | 500 or no answer | The bar has the button, as the page does, and the server decides (T2.9) |
| The API, on the bar's press | Refused, or no answer | The reason in the bar (T2.12) |
| The browser's observers | Missing | Every browser that the shop supports has both. jsdom has neither, so the component tests bring stand-ins, and a test that forgets them fails loudly |

## Reachability

The ticket writes nothing new.
The bar's press is `POST /api/v1/cart/items` of #125, sent in T2.11 and T4.2, and in a real browser in T7.3, which reads the count of the cart back.

## Not covered

- Firefox, as for every page so far: the browser tests run Chromium and WebKit.
- A tablet. The band and the bar are the same below `lg`, and the phones cover them.
- How the bar looks: photos of a phone and a laptop are looked at by eye before the merge.
