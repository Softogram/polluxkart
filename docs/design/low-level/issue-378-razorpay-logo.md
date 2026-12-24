# E02-11 The logo in Razorpay's payment window

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-25).**
Ticket: #378 (E02-11), part of epic #12.
Test plan: [../test/issue-378-razorpay-logo.md](../test/issue-378-razorpay-logo.md)
It finishes what [issue-354-logo.md](issue-354-logo.md) (#354) left to a ticket of its own, and adds one option to the window of [issue-138-create-razorpay-payment.md](issue-138-create-razorpay-payment.md) (#138).

## Words used below

- **Razorpay's window (Checkout):** the payment form that a script of Razorpay's opens over the shop's page, where a shopper types a card or picks UPI.
  It is a page of Razorpay's inside a frame, so the shop's page cannot look into it.
- **Option:** one of the values that the shop's page gives the window when it opens, such as the amount or the shop's name.
- **Base64:** a way to write any file, such as a picture, with letters, digits, `+`, `/` and `=` only.
- **Data address:** an address that holds the file itself in place of saying where it lies, such as `data:image/png;base64,iVBOR...`.
  Whoever has the address has the picture, and asks no server for it.
- **CSP (Content Security Policy):** a header that tells the browser what a page may load.
- **Stand-in:** the small server that answers as Razorpay would, in the local shop and in tests (`infra/razorpay-stand-in/`, #78).

## What it does

When a shopper pays online, Razorpay's window shows the power p on its tile beside the shop's name.
Before, it showed the name alone.

Nothing else about paying changes: the amount, the key, the order, the time limit, the colour of the window, and what happens after.

## How Razorpay reads the option `image`

Found out on 2026-12-25, and not guessed:

- **Razorpay's documentation of Checkout** says of `image`: "Link to an image (usually your business logo) shown on the Checkout form. Can also be a **base64** string if you are not loading the image from a network." ([Checkout options](https://razorpay.com/docs/payments/payment-gateway/web-integration/standard/integration-steps/)).
  It names no size, no shape and no kind of file.
  The page about the window's look in Razorpay's dashboard calls a logo beside the name "best for square logos" ([Checkout styling](https://razorpay.com/docs/payments/dashboard/account-settings/checkout-styling.md)).
- **Razorpay's script** (`https://checkout.razorpay.com/v1/checkout.js`) says how the base64 must be written.
  It leaves a value alone that begins with `data:image/...;base64` or with `http`.
  It takes any other text for an address on the shop's own page, so base64 without that beginning would become a broken address, and the window would show no logo.
- **The script hands the options to the frame as a message,** and shows the picture nowhere on the shop's page.

## How it is built

- `windowOptions` in `web/src/lib/payments.ts` gives the window one option more: `image`, which is `LOGO_FOR_RAZORPAY`.
- `web/src/lib/logo-for-razorpay.ts` holds that constant: the tile, painted 192 by 192 as a PNG, as a data address of about 5,700 letters.
  `make logo` writes the file from the one drawing in `Logo.tsx`, and `make ci` refuses it when it differs from the drawing, like every other copy of the logo (#354).
- **192 dots** keep it sharp up to 64 wide on a phone with three dots for each point.
  Razorpay names no size, so it is larger than the 108 of the emails, whose size we choose ourselves.
- **Only the page that pays brings the picture.**
  It adds about 4 KB to the scripts of `/orders/<number>/pay`.
  The checkout only leads there, but took the address of that page from `payments.ts`, and so would have brought the picture too, near its limit of 180 KB.
  So `payPageOf` now stands in `web/src/lib/orders.ts`, beside the addresses of an order's other pages, and the checkout loads nothing of `payments.ts` any more.

### The shop's rules for its pages do not change

The picture is shown inside Razorpay's window, which is a page of Razorpay's with rules of its own.
The shop's page never shows it, so its CSP needs no `data:` for pictures, and gets none.
A browser test sees the window show the logo while the shop's policy says `img-src 'self'`.

### The stand-in shows it too

The stand-in's window shows the logo above the amount, by the same three rules as Razorpay's script, and gets it as a message too.
So a browser test sees a picture that arrived in a page of another address and was really painted, not only a value in an object.
A picture that Razorpay would not show is not shown there either.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| Razorpay's window cannot show the picture | Paying does not depend on it: the picture is no part of the payment, and the shop's name stands there as before. What stands in the picture's place, Razorpay decides |
| The shopper closes the window and opens it again | The same options, so the logo is there again |
| The drawing changes and nobody runs `make logo` | `make ci` fails and names the file |
| Somebody writes the base64 without `data:image/png;base64,` | A test fails, and the stand-in's window shows no logo |
| Razorpay's dashboard has a logo of its own one day | Both would be the shop's. Which one wins, E18-08 sees with real test keys |

## What Razorpay learns

The picture, which is public, and nothing of the shopper.
Because the picture travels inside the options, the shopper's browser never asks the shop's server for it from inside Razorpay's page, so the window works the same on a laptop, on staging and on the shop's real address.

## Questions on the ticket, and how they were settled

All three are delegated choices (2026-12-25), in [decisions.md](../../platform/decisions.md), "The logo in Razorpay's window".

1. **Which form?** The tile, as in the header.
   It brings its own dark ground, so it can be seen on whatever colour Razorpay puts behind it.
   Also possible: `onWhite`, whose dark p would vanish on a dark window; or `square`, whose corners Razorpay might round, or might not.
2. **How does Razorpay get the picture?** Inside the options, as a data address.
   Also possible: the address of a file on the shop's server.
   The shopper's browser would then fetch it from inside Razorpay's page for each window, one more thing that can fail there, and Chrome refuses it for a shop that runs on a laptop, because only a page from the same computer may load from `localhost` (#78).
3. **Does the shop's CSP change?** No, see above.

## What later tickets must do

- **E18-08 (staging with Razorpay's test keys):** look at the logo in Razorpay's real window, on a phone and a laptop.
  **Nobody has seen it there yet:** the real window opens only with keys that the owner has, so this ticket saw it in the stand-in's window only.
  If the tile looks wrong there, another form is one word in `logoForRazorpay()` of `web/tests/logo-files.test.tsx`, and `make logo`.

## What is cut

- **The colour of Razorpay's window** (`theme.color`), and everything else about its look.
- **A logo in Razorpay's dashboard,** which belongs to the owner's account.
