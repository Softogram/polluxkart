# Test plan: E11-04 The cart drawer and the count of the cart

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-22). Every row passed.**
Ticket: #128 (E11-04).
Design: [../low-level/issue-128-mini-cart-drawer.md](../low-level/issue-128-mini-cart-drawer.md)

## Words used below

- **Drawer:** the panel that the cart button opens over the page.
- **Count:** the number on the cart button.
- **Stand-in API:** `standInApi()` of the website's tests, which answers like the API without one.
- **Known cart:** the newest answer of the cart in the browser, in `web/src/lib/known-cart.ts`.
- **Status region:** a part of a page that a screen reader reads out by itself when its text changes.
- **Axe:** a program that looks for mistakes that keep people with a disability out.
- **Back-forward cache:** the copy of a page that a browser shows after the back button, without starting its scripts again.

The API does not change, so `make ci-api` runs as it is, and nothing new is planned there.
The checks of the merge (#126) and of the notices (#127) in the API keep covering what the count's request does there.

## What the browser knows: `web/src/lib/known-cart.test.ts`

| Id | Case | Expected |
|---|---|---|
| T1.1 | Nothing asked yet | `useKnownCart()` gives null |
| T1.2 | `askForCart()` | One `GET /api/v1/cart`, and its answer is known |
| T1.3 | A read leaves, then a change, and the read's answer comes back last | The change's answer stays known, and the read's is dropped |
| T1.4 | Two reads, the first one's answer comes back last | The second one's stays |
| T1.5 | `cartOfPage` after a read left, before its answer | The page's cart stays, and the read's answer is dropped |
| T1.6 | A read that fails | It throws `ApiError` to its caller, and the known cart stays as it was |
| T1.7 | `addToCart`, `changeQuantity`, `removeFromCart` and `seePrice` | Each one's answer becomes known |

## The count and the drawer: `web/src/components/cart/CartDrawer.test.tsx`

### The count

| Id | Case | Expected |
|---|---|---|
| T2.1 | The header starts, for a stranger | One `GET /api/v1/cart`, and nothing else of the cart |
| T2.2 | The header starts, for a signed-in shopper | One `GET /api/v1/cart`, which merges a guest cart (T4.1 of #126). No question who is signed in is needed for it |
| T2.3 | The request refuses (503), or cannot reach the API | No number, the button is named "Cart", no error goes unhandled, and nothing else shows (T4.3 of #126) |
| T2.4 | An answer with 1, 3, 9 and 12 units | The number beside the button shows 1, 3, 9 and "9+", and the button itself shows only "Cart". It is named "Cart, 1 item", "Cart, 3 items", "Cart, 9 items", "Cart, 12 items" |
| T2.5 | An empty cart | No number, and the button is named "Cart" |
| T2.6 | The number is not a status region | No element around the count has `role="status"` or `aria-live`. The number is hidden from screen readers, whose name of the button says it, and a press on it reaches the button |
| T2.7 | "Add to cart" on the same page, whose answer has 4 units | The count shows 4, with no `GET /api/v1/cart` more |
| T2.8 | The back-forward cache shows the page again, then a page that is shown without it | One request more after the first, and none more after the second |
| T2.9 | The button's name holds the words that it shows, in order | The button shows "Cart", and every name starts with "Cart," |

### The drawer

| Id | Case | Expected |
|---|---|---|
| T3.1 | A press of the button | A dialog named "Your cart" opens, and one `GET /api/v1/cart` more leaves |
| T3.2 | Open while no cart is known yet | Grey boxes with "Loading your cart", until the answer shows the lines |
| T3.3 | Open, the read fails, and no cart is known | "That did not work", the sentence of the code, "Try again" and the reference. "Try again" asks again, and its answer shows the lines. Closed and opened again, it shows the grey boxes and not the old reason while it asks |
| T3.4 | Open, the read fails, and a cart is known | The known cart, with no error |
| T3.5 | An empty cart | "Your cart is empty" and "Go shopping" to `/` |
| T3.6 | A cart of two lines with a new price, a line short of stock and lines left out at a merge | The subtotal of the answer, "View cart" to `/cart`, the sentences above the lines, both lines with their notices and buttons. The subtotal and "View cart" stand before the lines. The photo asks for 64 pixels, not the 96 of the page |
| T3.7 | Plus in the drawer | One `PATCH`, the line and the count show the answer, the status region says what it did, the focus stays on plus |
| T3.8 | "Remove" of the last line | One `DELETE`, "Your cart is empty", the focus on the title, the count gone, the status region says what went |
| T3.9 | "OK" on a new price | One `PUT …/price-seen`, the notice goes, the focus is on the line's price |
| T3.10 | A refused press | The reason on its line, the cart as it was |
| T3.11 | A link in the drawer | The drawer closes |
| T3.12 | Every button in the drawer | At least 44 pixels (`h-11` or `size-11`), and a name that says which line |
| T3.13 | The drawer's content before the first open | Not loaded: the dialog holds only the sentence for a browser without JavaScript and "View cart" |
| T3.14 | What a dialog that opens gives the focus to: the first thing inside that can take it | "Close", before the lines came and after. After "Remove" and Tab, "Close" again, and after "OK" and Tab nothing in the drawer can take the focus that could not before |

## The panel: `web/src/components/store/SidePanel.test.tsx`

| Id | Case | Expected |
|---|---|---|
| T4.1 | `side="right"` and `isWide` | The dialog comes from the right edge and is wider. Without them, as before |
| T4.2 | `label` | The button has that name |
| T4.3 | `onOpen` | Called once for each press of the button that opens it |
| T4.4 | `titleRef` | The title takes no focus of its own, with it or without it, and `focusOn` gives it the focus |
| T4.6 | `beside` | Shown after the button, outside it, in a box that places it (`relative`) |
| T4.5 | The tests of before | Pass unchanged: open, close, a link closes it, the dark area closes it, `command` and `commandfor` |

## Focus for a moment: `web/src/lib/focus.test.ts`

| Id | Case | Expected |
|---|---|---|
| T8.1 | `focusOn` a heading, then the focus goes on | The heading had the focus, and cannot take it any more |
| T8.2 | `focusOn` something that could take the focus anyway | It keeps what it had |
| T8.3 | `focusOn` of nothing | Nothing happens |

## The page of the cart: `CartLines.test.tsx`

| Id | Case | Expected |
|---|---|---|
| T5.1 | Every test of #125 to #127 | Passes unchanged |
| T5.2 | An answer of the cart that came from elsewhere after the page started, such as the drawer | The page shows it |
| T5.3 | An answer that was known before the page started | The page shows the server's cart, not the older one |
| T5.4 | The page starts | The count knows the page's cart, without a request |
| T5.5 | The last line removed | The status region that was there before says "Clear Case is out of your cart." |
| T5.6 | The page and the drawer at once | No id is used twice |

## The size of the website: `web/tests/addresses.test.ts`

| Id | Case | Expected |
|---|---|---|
| T6.1 | Every page for shoppers | At most 180 KB of scripts, as before |
| T6.2 | The scripts of the first load of the front page | Hold none of the drawer's lines, such as "One fewer" |
| T6.3 | The header of every page for shoppers | Holds the cart button with its dialog, and no link to `/cart` there |

## The whole shop: `web/e2e/cart-drawer.spec.ts`

On an Android phone, an iPhone and a laptop, with axe (`look()`) on the page and with the drawer open.

| Id | Case | Expected |
|---|---|---|
| T7.1 | A stranger opens a product's page | The cart button is named "Cart" and shows no number |
| T7.2 | "Add to cart" there | "Added to your cart.", and the button is named "Cart, 1 item" with 1 over the corner of its icon, without a reload. On a laptop the number does not cover the word "Cart" |
| T7.3 | The keyboard alone goes to the cart button and presses Enter | The drawer "Your cart" opens, "Close" has the focus, and Tab stays inside it |
| T7.4 | The drawer with the line | Its photo, name and version, the price of one, the quantity, the amount, the subtotal of the server, "View cart" |
| T7.5 | Plus with the keyboard | The quantity and the subtotal follow, the focus stays on plus, the count says 2 |
| T7.6 | An admin raises the price, and the drawer opens again | The notice with both prices and "OK". "OK" takes the notice away |
| T7.7 | Escape | The drawer closes, and the focus is on the cart button again |
| T7.8 | "View cart" | `/cart` opens, the drawer is closed, and the page shows what the drawer showed |
| T7.9 | "Remove" in the drawer | "Your cart is empty", the focus on the title, no number on the button |
| T7.10 | Less motion asked for (`reducedMotion: 'reduce'`) | The drawer's transition takes no time |
| T7.11 | The drawer on the Android phone (360 pixels wide) | Nothing is wider than the screen, every target is 44 pixels |

`cart.spec.ts` goes to the cart through the drawer's "View cart" now, and `cart-merge.spec.ts` must still pass: the count's request makes the browser forget the guest cookie, as `JoinCarts` did.

## What a failure of each dependency does

| Dependency | Fails how | The shopper gets |
|---|---|---|
| The API, on loading a page | 503, or no answer | No number. The page works as always (T2.3) |
| The API, when the drawer opens | 503, or no answer | The known cart, or "That did not work" with "Try again" and the reference (T3.3, T3.4) |
| The API, on a press | Refused | The reason on its line, the cart as it was (T3.10) |
| Inventory, behind the API | Does not answer | The drawer says "We could not check the stock just now", as the page does (#127, T4.1 there) |
| The script of the drawer's content | Does not load | Suspense keeps the grey boxes. "View cart" stays: covered by the browser test, which loads it for real |

## Seen failing

The browser test failed on its first run, on every device, and found two mistakes that no test in jsdom could see:

- **The name of the cart button did not hold what it showed.** The number stood inside the button, so on a laptop the button showed "1Cart", and its name was "Cart, 1 item". axe (`label-content-name-mismatch`) refused it: somebody who works the computer by voice and says what they see would not reach the button. The number now stands beside the button, over the corner of its icon, and the button shows only "Cart". T2.4, T2.9 and T4.6 check it.
- **Opening the drawer gave the focus to its title, not to "Close".** A dialog gives the focus to the first thing inside that can take it, and the title could always take it, so that it could get the focus after "Remove". Now the title and the prices take the focus only at the moment they get it (`focusOn`), and lose that once the focus goes on. T3.14, T4.4 and T8.1 to T8.3 check it.

The same run failed `cart.spec.ts` and `cart-merge.spec.ts` on the laptop for the first reason, because axe looks at the header of every page.

A look by eye at photos of a phone and a laptop then found the number touching the word "Cart" on a laptop, and "9+" covering its first letter. The word now stands 8 pixels further from the icon, and T7.2 checks that the two do not overlap.

Then 50 mistakes were planted in the website one after another, each in a copy of the code (`w128.py`). 46 were noticed at once. The other four:

- The back button's read the other way round: a read for every page shown anew, and none for a page from the back-forward cache. The test sent both kinds of event and counted only the reads, which came out the same. T2.8 now sends one kind first and counts after each.
- The reason of an old failure staying while the drawer asks again after it is opened again. "Try again" does not show it, because the button waits in a React transition, which keeps the screen as it was. A new case of T3.3 closes the drawer after a failure and opens it again.
- The photo of the drawer as big as that of the page. T3.6 now checks the size that the photo asks for.
- Two planted mistakes were not valid code, so their run failed for that and noticed nothing. Planted again as valid code, both are noticed.

A failed read when the page starts, left unhandled, does not fail its own test, but it fails the run, which reports each unhandled rejection.

## Reachability

The ticket writes nothing new. Every write that the drawer causes is an address of #125 to #127, sent by the drawer in T3.7 to T3.9 and in the browser in T7.5, T7.6 and T7.9, which read the cart back.

## Not covered

- Another tab that changes the cart while this one is open. The design leaves that to the next page load.
- Firefox, as for every page so far: the browser tests run Chromium and WebKit.
- A browser without the `command` attribute. Every current browser has it, and jsdom tests the attributes (T4.5).
