# Test plan: E12-08 A shopper cancels an order before it is packed

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-24).**
Ticket: #137 (E12-08).
Design: [../low-level/issue-137-shopper-cancels-before-packing.md](../low-level/issue-137-shopper-cancels-before-packing.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Stand-in:** the fake Razorpay of #78. In the API's tests it sends no message by itself, so a test posts each message to the shop when it wants.
- **Component test:** a test of one part of a page in a made-up browser (jsdom), with a stand-in for the API.
- **Browser test:** Playwright drives real Chrome and Safari on a phone and a laptop against the whole shop in containers (`make up`).
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every order here is placed as a shopper places one, with real stock: a cash order through the checkout (`Checkout`), or an online order that holds a real reservation and is paid at the stand-in (`Paying`).
A test of many requests at once sends them with `Browser.atOnce`.
The listeners run after the cancel is saved, so every check of what follows waits for them (`Paying.awaitListeners`).

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `TransitionsTest` and `CancellationsRuleTest` in `api/order/src/test/java/com/polluxkart/order/internal/` | `./mvnw -B verify` in `api/` |
| Integration | `ShopperCancelsTest`, `ShopperCancelRacesTest` and `ShopperCancelFailuresTest` in `api/app/src/test/java/com/polluxkart/order/internal/`, with the helper `Cancelling` there | the same |
| Shared rules | `WhoMayCallWhatTest`, `OrderMovesTest`, `OrderConfirmationTest` (the fields of the answer), `CouponCheckoutTest` (K9, the coupon's use), and `EmailTemplatesTest` in `api/notification/` | the same |
| Website | `CancelOrder.test.tsx` and `OrderDetail.test.tsx` in `web/src/app/(shop)/(account)/account/orders/[number]/`, `web/src/lib/cancel-order.test.ts`, `web/src/lib/orders.test.ts`, and `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/cancel.spec.ts` | `make ci-e2e` |

## The rule and the event (unit)

| Id | Case | Expected |
|---|---|---|
| U1 | `cancellable` for every status, with each answer of "Pay now" (`CancellationsRuleTest`) | True for `PENDING_PAYMENT` and `CONFIRMED`, except while a payment is being checked; false for every other status |
| U2 | Each row of the table announces its event (`TransitionsTest`) | `OrderCancelled` names the move's id and its mover, besides the order, number, shopper, time and the status it left |
| U2b | A cancel by each mover (`TransitionsTest`) | `byTheShopper()` is true for the shopper's only |
| U3 | The key of a refund (`CancellationsRuleTest`) | The same for one move and one payment; another for another move or another payment |
| U4 | What the email says of the money (`CancellationsRuleTest`) | Online and paid: the sum of every payment; online and not paid: no amount; cash: no amount |

## A shopper cancels (`ShopperCancelsTest`)

| Id | Case | Expected |
|---|---|---|
| C1 | A confirmed cash order | `200`; the order `CANCELLED`, its payment `COD_PENDING`; one history row "CONFIRMED CANCELLED SHOPPER"; one audit entry by the customer; its reservation `RELEASED`, and the version's held units back; no refund; one email, which says there is nothing to pay |
| C2 | A confirmed order paid online | As C1, and one refund of the whole amount with the reason `CANCELLED`, asked of the stand-in once; the order `REFUND_PENDING`, and `REFUNDED` once Razorpay's `refund.processed` is posted; the email names the amount and the refund; the refund's own email follows |
| C3 | An order that waits for its payment | `CANCELLED`, its payment `FAILED`; its reservation `RELEASED`; no refund; the email says that money that left goes back; "Pay now" answers `NOT_WAITING`, a new payment is refused with `409 order_not_awaiting_payment`, and the job of #142 no longer looks at it |
| C4 | A cash order with a coupon, cancelled by its shopper (K9 of `CouponCheckoutTest`) | Its coupon's use is given back |
| C5 | A shopper at the most of open cash orders cancels one | They can place a new cash order |
| C6 | `from` is `PACKED`, `SHIPPED`, `DELIVERED` or `CANCELLED`, also of another shopper's order or a number that no order has | `409 illegal_transition`, the same for every number, because it is refused before anything is read; the order, its history, its stock, its refunds and its emails as before |
| C7 | `from` is `CONFIRMED` of an order that an admin packed | `409 order_status_changed`; nothing changes |
| C8 | Shopper B cancels shopper A's order, and a number that no order has | `404 order_not_found` for both, with the same body; A's order read back unchanged |
| C9 | A stranger | `401` |
| C10 | No `Idempotency-Key`, no `from`, an unknown status | `400`; nothing changes |
| C11 | A waiting order whose payment is being checked | `409 payment_being_checked`; nothing changes; `cancellable` is false |
| C12 | The order's answer (in C1, C3, C6 and C11, and `OrderConfirmationTest`) | `cancellable` true before, false after; the order's page answers it in its exact fields |
| C13 | The same key again, after the cancel | `200` with the first answer; one move, one refund, one email |
| C14 | The same key with another `from` | `400 move_key_reused`, and nothing changes |
| C15 | An order paid twice: two captured attempts | Both refunded, each once and in full, each with its own key; `REFUNDED` once both are processed |
| C17 | The shop's cancel of an unpaid order that ran out (an admin's cancel left this row on 2026-12-25: since #153 the same steps follow it, `AdminCancelsTest`) | Neither the release, the refund nor the email of #137 acts on it: it is given back once, by #142, with its own email |
| C18 | A cash order cancelled before its reservation was committed | No `cash_order_lost_its_stock` |

## At the same moment (`ShopperCancelRacesTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | Ten requests at once with one key, paid online, five rounds | One move, every answer `200` with the same time; the reservation released once (the held units fall once); one refund at the stand-in; one email |
| R2 | Ten requests at once with ten keys, five rounds | One `200`, nine `409 order_status_changed`; one move, one refund |
| R3 | The shopper cancels while an admin packs, ten rounds | Exactly one of the two moves; when the cancel won, the stock is back and the money refunded; when the pack won, the cancel is `409 order_status_changed`, and nothing is released or refunded |
| R4 | The shopper cancels while the payment of the waiting order is confirmed, ten rounds | Exactly one of the two moves; never a cancelled order that keeps its stock, and never a confirmed order whose stock went back |

## When something fails (`ShopperCancelFailuresTest`)

| Id | Case | Expected |
|---|---|---|
| F1 | Payment refuses the refund listener's call once, after the cancel is saved | The order stays `CANCELLED`; the event stays open, and when it is tried again one refund is made |
| F2 | The refund listener's event comes twice | One refund, the same key |
| F3 | The email listener's event comes twice | One email |
| F4 | The release listener's event comes twice | The reservation `RELEASED`, the held units fall once |
| F5 | The stand-in answers the refund after the shop stopped waiting (C16 before) | The refund `REQUESTED`; payment's job finds it by its receipt and asks no second one; the order ends `REFUNDED` |
| F6 | The move fails after a waiting order was marked `FAILED`, as when the database goes away between the two | The mark is rolled back with it: the order waits for its payment, `AWAITING`, and the shopper's cancel sent again goes through |

## The emails (`EmailTemplatesTest`)

| Id | Case | Expected |
|---|---|---|
| E1 | Cancelled, paid online | The order's number, the amount that goes back, the way it goes back, 7 working days, a second email to come, and the link |
| E2 | Cancelled, not paid yet | Money that left goes back, nothing to do, no amount |
| E3 | Cancelled, cash on delivery | Nothing to pay, no amount |
| E4 | The emails of a placed cash order and of a confirmed payment | They say that the order can be cancelled on its page until it is packed |

## The website

| Id | Case | Expected |
|---|---|---|
| W1 | An order that may be cancelled, one that may not, and one that the page loaded again after its cancel | The button for the first only; after the cancel, "Your order is cancelled." stays and no button comes back |
| W2 | The dialog of an order paid online, of a cash order, and of a waiting order | Its title names the order; it says the amount that goes back, nothing to pay, or the sentence of an unpaid order |
| W3 | "Cancel the order" | One request with the dialog's key and the status that the page showed; then the page reloads and says "Your order is cancelled." |
| W4 | Two presses of "Cancel the order", a press after no answer, and a second question after a refusal | One request at a time, because the dialog switches its button off; the same key after no answer; a new key for a new question |
| W5 | "Go back", and the Escape key | No request; the dialog closes |
| W6 | The API refuses: `order_status_changed`, `illegal_transition`, `payment_being_checked`, and no answer | The sentence of `explain.ts`, and for `payment_being_checked` one that says to look again later; the first two reload the page; with no answer the question stays open |
| W7 | The payment's words of a cancelled order that was not paid | "Online, not paid." |
| W8 | The page's address list (`addresses.test.ts`) | The page asks the API what it asked before, with `cancellable` in its answer |

## In a real browser (`web/e2e/cancel.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| B1 | A shopper places a cash order and cancels it on the order's page, with the keyboard only | The dialog names the order, and its focus starts on "Go back"; after "Cancel the order" the page says "Cancelled" and has no button, also loaded anew; the email is in the fake inbox and links to the order's page; `look()` passes on each page |
| B2 | A shopper pays an order at the stand-in and cancels it | "Cancelled", then "Paid online, and refunded." once the stand-in processed the refund, and the refund's email in the inbox |

## Planted mistakes

Planned, at least:

- the table's check skipped, so a packed order is cancelled;
- the shopper left out of the read, so another shopper's order is cancelled;
- the check of a payment being checked left out;
- `markFailed` left out, or made for a confirmed order;
- the move outside the transaction of `markFailed`;
- each listener acting on every mover, or on none;
- the release of another order's reservation, or none;
- the refund of a part, of one attempt only, with a random key, or with another reason;
- the email's key from the order and not from the move, its three cases swapped, its amount of one attempt only;
- `cancellable` true for a packed order, or while a payment is being checked;
- the page sending a new key for each press, or not the status that it showed, or not reloading after `order_status_changed`.

## Seen failing

Each mistake was planted alone in a throw-away copy of the branch, after a run without one passed.
The texts and the results stay on the laptop that ran them, outside the repository.

- **API: 32 planted, all noticed in the end.**
  They were in the request's checks (5), the move's event (4), the release (2), the refund (6), the email (8), the order's `cancellable` (3), the controller (2), the cash order's commit (1) and the unpaid mark's transaction (1).
- **Two went unnoticed at first:**
  - Skipping the request's own check of the status: the move refuses a packed order anyway. The check comes before anything is read, so it answers the same for every number; C6 now checks that for another shopper's order and for a number that no order has.
  - The unpaid mark in a transaction of its own: no race reaches it, because the mark changes only an order that the move then cancels. Only a failure between the two leaves a waiting order `FAILED`, which would keep a later payment from confirming it. F6 makes the move fail.
- **Website: 22 planted, all noticed in the end, after one change of the code.**
  - The guard against a second press while the first is worked on could not be reached, because the dialog switches its button off until the answer comes. It is taken out.
  - One key for every question, and a button for an order that the page loaded again after its cancel, were noticed after two new component tests (W1 and W4).
- **In the running shop** (`make up`, the browser tests on a phone, an iPhone and a laptop): the cash order was cancelled with the keyboard only, its email came, and the page loaded anew offered no second cancel.
  The order paid at the stand-in was cancelled, one refund was asked for and processed, the page said "Paid online, and refunded.", and both emails came.
  The first try found two mistakes of the browser tests themselves: Safari reaches a button only with Alt and Tab, and the test of "Buy again" read every status line of the page, which has two now.
