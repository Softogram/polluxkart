# Test plan: E02-11 The logo in Razorpay's payment window

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-25). Every row passed.**
Ticket: #378 (E02-11).
Design: [../low-level/issue-378-razorpay-logo.md](../low-level/issue-378-razorpay-logo.md)
It adds the logo to W2, W12 and E1 of [issue-138-create-razorpay-payment.md](issue-138-create-razorpay-payment.md), whose other rows stay as they are.

## How these run

- R1 runs with `pnpm test` in `web/`: `web/src/lib/payments.test.ts`, `web/src/lib/orders.test.ts` and `web/tests/logo-files.test.tsx`.
- R2 runs in `web/tests/addresses.test.ts`, which builds the website and asks it as a browser does.
- B runs with the browser tests in `make ci-e2e`, on the Android phone, the iPhone and the laptop, against the whole shop and its stand-in for Razorpay: `web/e2e/pay.spec.ts` and `web/e2e/razorpay.spec.ts`.

No request to the API and no database write is new.

| Id | Case | Expected |
|---|---|---|
| R1.1 | The options of the window (`windowOptions`) | Exactly the nine of #138 and `image`, which is `LOGO_FOR_RAZORPAY`; the key, the order, the amount, the currency, the name, the description, the time and both callbacks as before, and nothing of the shopper |
| R1.2 | `web/src/lib/logo-for-razorpay.ts` | Byte for byte what the drawing in `Logo.tsx` makes now; "run make logo" when not |
| R1.3 | The picture in it | It begins with `data:image/png;base64,`, holds base64 letters only after that, and is a PNG of 192 by 192: see-through outside the round corners, and the tile, the stem, the ring and the dot in the colours of the theme |
| R1.4 | The address of the page that pays (`payPageOf`, moved to `orders.ts`) | `/orders/PK2612-00043/pay`, and one part of the address whatever the number holds |
| R2.1 | The scripts of the page that pays, of the checkout and of an order's page | Only the page that pays brings the picture |
| R2.2 | The policy (CSP) of the page that pays | Pictures from the shop, from the address of product pictures and from `cdn.razorpay.com`, as before, and no `data:` |
| R2.3 | The scripts of every page for shoppers | At most 180 KB, as before |
| B1 | A shopper pays an order online, closing the window once and opening it again | The window shows the logo both times, really painted (192 dots wide), while the shop's page may show pictures from the shop only; no line in the browser's console, so no policy stopped it |
| B2 | The stand-in's window with a logo inside its own address, with base64 alone, and without a logo | It shows the first; it takes the second for an address on the shop's page and shows nothing, as Razorpay's script would; it shows none for the third |

## What no test can see

**Razorpay's real window.** It opens only with keys that the owner has.
What Razorpay's script does with the option was read in the script itself on 2026-12-25, and the stand-in does the same.
E18-08 looks at the real window with test keys.

## Planted mistakes

Each one was put alone into a copy of the code, after a run without one passed, and the tests named here failed.
None went unnoticed.

| Mistake | Noticed by |
|---|---|
| The window without a logo | R1.1 |
| An empty logo | R1.1, R2.1 |
| The address of a file in place of the picture | R1.1 |
| The base64 without its beginning, in the options | R1.1 |
| A colour for Razorpay's window beside the logo | R1.1 |
| The shopper's email beside the logo | R1.1 |
| Another amount | R1.1, and W2 of #138 |
| The copy without `data:image/png;base64,` | R1.2, R1.3 |
| The copy says that it is a JPEG | R1.2, R1.3 |
| The copy holds the square form | R1.2, R1.3 |
| The copy is 256 by 256 | R1.2, R1.3 |
| The drawing changed and the copy left behind | R1.2, and L2.2 of #354 |
| The number of an order written into the address as it is | R1.4 |
| The checkout brings the module of the payment window again | R2.1 |
| The page that pays may show `data:` pictures | R2.2 |
| The stand-in's script sends no logo to its window | B2 |
| The stand-in puts the missing beginning before base64 alone | B2 |
| The stand-in's window shows an empty place without a logo | B2 |
| The stand-in's window never shows the logo | B2 |
