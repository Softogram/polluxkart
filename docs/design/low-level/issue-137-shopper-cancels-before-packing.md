# E12-08 A shopper cancels an order before it is packed

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-24), in `api/order/`, `api/notification/` and `web/`.**
Ticket: #137 (E12-08), part of epic #22.
Test plan: [../test/issue-137-shopper-cancels-before-packing.md](../test/issue-137-shopper-cancels-before-packing.md)

## Words used below

- **Move:** one change of an order's status, made only by `OrderStates.move` (#146), with a row of the order's history, its event and an audit entry.
- **Idempotency key:** a random id that a request carries, so that the same request sent twice, after a double click or a lost answer, is done once.
- **Reservation:** the units of stock that an order holds (#123). It is `ACTIVE` while the order waits for its payment, `COMMITTED` once the order is confirmed, `RELEASED` when the units go back on the shelf, and `CONSUMED` when the parcel leaves.
- **Attempt:** one try to pay one order online, a row of `payment.payments` (#138). It is **captured** when Razorpay took exactly the order's total for it (#139).
- **Refund:** money that the shop sends back for a captured attempt, through Razorpay, once and never more than was taken (#145).
- **Event and listener:** a note that something happened, saved in the transaction of the change, and code that acts on it after the change is saved, tried again until it succeeds (#68).
- **Transaction:** a group of database changes that are saved all together or not at all.
- **Confirm dialog:** the question that the page asks before an action that cannot be undone or that moves money (`ConfirmDialog`).

## What was already decided before this document

- **A shopper may cancel until the order is packed, an admin until it is shipped** ([decisions.md](../../platform/decisions.md), "The states of an order (2026-12-22)", a delegated choice, asked on #146).
  The table of moves has `PENDING_PAYMENT` to `CANCELLED` and `CONFIRMED` to `CANCELLED` by the shopper since #146.
- **A refund of an online payment starts within 2 working days of cancelling** (owner decision, 2026-12-22, on #169; decisions.md, "Refunds").
- **A cancelled order gives its coupon's use back** (delegated choice of #162), and that is built: `CouponsOfOrders` listens to `OrderCancelled`.
- **A caller of refunds moves the order first, and then, in a listener with no transaction open, asks for a refund of each captured attempt with a key made from the move and the attempt** (#145, "What later tickets must do").
- **No call to another service while a transaction is open,** and payment never calls order (#145, Rule 7 of [service-boundaries.md](../high-level/service-boundaries.md)).

## Why

A shopper who changes their mind before the parcel is packed should not have to write to the shop, and should get their money and the shop's stock back at once.
The first version released stock that had already been used when a paid order was cancelled, and gave no money back at all ([legacy audit](../../legacy/audit-2026-09.md), section 3.2).
So the cancel must happen once, give the stock back once, and start each refund once, also after a double click, a lost answer, a restart of the server, or an admin who packs the order at the same moment.

## The change

### The request

`POST /api/v1/orders/{number}/cancellation`, for the signed-in shopper whose order it is.

- The header `Idempotency-Key` is a new UUID for each confirm dialog that the page opens, so that two presses of one dialog cancel once.
- The body says the status that the page showed: `{"from": "CONFIRMED"}`.
  That is the move's `from`: the cancel succeeds only while the order is still where the shopper saw it.
- The answer is `200` with the order's number and when it was cancelled.
  A repeat with the same key gets the same answer, also after the order moved on.

It does this, in this order (`Cancellations.cancel` in `order.internal`):

1. **The table.** A `from` that the shopper may not cancel from, such as `PACKED` or `SHIPPED`, is `409 illegal_transition`, before anything is read.
2. **The order.** It reads the shopper's own order by its number.
   Another shopper's order is `404 order_not_found`, exactly as a number that no order has.
3. **Money on its way.** While the order waits for its payment, payment is asked whether money of it is with Razorpay and being checked (`PaymentApi.nextAttempt`, #141).
   If so, `409 payment_being_checked`: the shopper waits a few minutes, and then the order is either paid or still waiting.
   This keeps a cancel from racing a payment that is about to be taken.
4. **The move,** in one transaction:
   - For an order that waits for its payment, its payment becomes `FAILED` first (`OrderBook.markFailed`, as the job of #142 does), which holds the order's row.
   - Then `OrderStates.move` from `from` to `CANCELLED`, by the shopper, with the key.
   - A refusal of the move (`order_status_changed` when somebody moved the order since, `move_key_reused` for a key of another move) rolls both back.

So two presses at once with one key make one move, and the second gets the first one's answer; ten keys at once make one move, and nine get `409 order_status_changed`.
A shopper's cancel and an admin's "Pack" at the same moment both ask for the order's row: exactly one wins, and the other changes nothing.

**Why the page sends `from`.**
Without it the server would read the status itself, and a repeat after the cancel would read `CANCELLED` and be refused, where it must get the first answer.
And a shopper who saw an unpaid order should not cancel a paid one without seeing it first: the page shows the new state and asks again.

**Why `FAILED` for an order that was not paid.**
The lifecycle's row says "`FAILED` or none" for this move.
`FAILED` is the payment status that #145 follows to `REFUND_PENDING` and `REFUNDED` for a cancelled order, so if money of the order was taken in the moment before the cancel, its refund is shown truly.
With `AWAITING` the page would say "not paid yet" of a cancelled order whose money is on its way back.

### What follows the move

Three listeners of `OrderCancelled` in `CancelledOrders` (`order.internal`), each with no transaction open, because each calls another service.
Each acts only on **a shopper's own cancel**: the shop's own cancel of an unpaid order gives its stock back and writes its email through `PaymentRanOut` (#142), and an admin's cancel is #153's.
The listener of the coupon's use (#162) acts on every cancel, as before.

| Listener | Does | A repeat |
|---|---|---|
| `order.release_cancelled_order` | `InventoryApi.release` of the order's reservation, `ACTIVE` or `COMMITTED` | A released reservation is released already, and nothing changes |
| `order.refund_cancelled_order` | For each attempt in `PaymentApi.taken(order)`, `PaymentApi.refund` of its whole amount, with the reason `CANCELLED` and the key below | The same key gets the same refund, and Razorpay is asked once |
| `order.order_cancelled_email` | One email to the shopper, "Your order PK2612-00042 is cancelled" | The outbox keeps the key `order.order_cancelled/<move id>` once |

**The stock.**
A confirmed order's reservation is `COMMITTED`: its units are still on hand and held, because only shipping consumes them (#123, #149).
`release` is allowed for an active and for a committed reservation, and takes the held units back, so they can be sold again at once.
Inventory refuses `release` only for a reservation that was consumed, which a cancel before packing never meets; then the line `cancelled_order_stock_kept` at `ERROR` tells a person.

**The refund.**
The key of each refund is a name-based UUID of `order.refund_cancelled_order`, the move's id and the attempt's id.
So a repeated event asks for the same refunds, and a later cancel of the same order (possible once #144 lets a late payment confirm a cancelled order) asks for new ones.
An order paid twice has two captured attempts, and both are refunded, each once.
Payment writes the refund first and asks Razorpay with no transaction open (#145); if Razorpay does not answer, payment's job finishes it, so the listener never asks twice.
Payment then publishes `RefundRequested`, and order's listener of #145 makes the order `REFUND_PENDING`; `RefundProcessed` makes it `REFUNDED` and writes "Your refund ... is on its way".
An answer other than `ASKED` means that the money of that attempt went back already, or a mistake: the line `cancelled_order_refund_not_asked` at `WARN` names it.

**The email** says one of three things, from how the order was paid:

- Paid online: the refund of the whole amount has started, back to the account or card that paid it, and a second email follows when it is on its way.
- Online and not paid yet: if money left the shopper's account for it, it goes back, and they need to do nothing (as the email of #142 says).
- Cash on delivery: there is nothing to pay.

It names the order and its page, and the amount that goes back, which is the sum of the order's captured attempts.

### Why the event names the move and its mover

`OrderCancelled` had the order, its number, its shopper, the time and the status that it left.
It now also carries `move`, the id of the move's history row, and `by`, who made it (`SHOPPER`, `ADMIN` or `SYSTEM`).
The refund's key needs the move's id, and the listeners need to know whose cancel it was, without reading the history again.
`Transitions.Announcement` gets both, and the other events keep their fields.

### What the shopper sees

The answer of one order (`GET /api/v1/orders/{number}`) gets `cancellable`: true while the table lets the shopper cancel it from its status, and no payment of it is being checked.
The order's page (`/account/orders/<number>`) then shows a button "Cancel order" under "Buy again", the last of what the shopper can do with the order.

- It opens a confirm dialog titled "Cancel order PK2612-00042?", which says what happens to the money: the amount that goes back for an order paid online, nothing to pay for cash, and the sentence of an unpaid order otherwise.
  Its buttons are "Go back" and "Cancel the order".
- "Cancel the order" sends the request with the dialog's key and the status that the page showed.
  The page then reloads its data and says "Your order is cancelled." in a status region, which a screen reader reads out.
- A refusal shows its sentence from `explain.ts` above the button.
  `order_status_changed` and `illegal_transition` also reload the page, so the shopper sees where the order stands now.
- Without JavaScript the button cannot work, and a line says so, as "Buy again" does.

The payment's words of a cancelled order that was not paid become "Online, not paid." (they said "the payment did not go through", which is not true of a shopper who cancelled).
The email of a placed cash order and of a confirmed payment now say that the order can be cancelled on its page until it is packed.

## Edge cases

| Situation | What happens |
|---|---|
| The same key twice, or ten times at once | One move, one release, each refund once, one email; every answer is the first one |
| Ten keys at once | One move; nine `409 order_status_changed` |
| `from` is `PACKED`, `SHIPPED`, `DELIVERED`, `CANCELLED` | `409 illegal_transition`, nothing read |
| `from` is `CONFIRMED`, and an admin packed it meanwhile | `409 order_status_changed`; the page reloads and shows no button |
| Another shopper's order, or no such number | `404 order_not_found` |
| A stranger | `401`, as for every address of a shopper's orders |
| A payment of the waiting order is being checked | `409 payment_being_checked`; nothing changes |
| The order was paid while the page showed it unpaid | `409 order_status_changed`; the page shows it paid, and the shopper may cancel it again, now with a refund |
| Razorpay takes a payment of the order after its cancel | The refund listener did not see it, and `PaidOrders` logs `captured_payment_without_order`, as it does today; #144 refunds it |
| The order's stock went back already, by the sweeper of #124 | `release` finds it released, and nothing changes |
| Razorpay answers a refund late, or not at all | The refund stays `REQUESTED`, payment's job finds or asks it, and the order still ends `REFUNDED` |
| The refund listener fails, such as when the database is away | Its event stays open and is tried again; the key makes the retry the same refund |
| The order took a coupon | Its use is given back by `order.give_back_coupon` |
| A cash order | Released, no refund, and the shopper's count of open cash orders goes down, because a cancelled order is not open |
| A cash order cancelled before its own commit | The commit of `CommitCashOrders` then finds the reservation released, and writes no error, because the order is cancelled |

## Questions on the ticket, and how they were settled

The ticket asked seven questions.
Two were settled before ([decisions.md](../../platform/decisions.md), "The states of an order (2026-12-22)" and "Coupons (2026-12-22)"), and the owner's answer of 2026-12-22 on #169 settles the third.
The rest are delegated choices, "A shopper cancels an order (2026-12-24)" in decisions.md.
None touches money beyond what the owner already decided, so nothing was asked.

1. **Until when?** Until the order is packed, as the table has it.
2. **A reason?** None is asked. The shopper can cancel in one question, and the shop keeps no free text about a person. Also possible: a short list of reasons, which a later ticket can add as the move's note.
3. **The refund at once, or after an admin's approval?** At once, by itself. That keeps the owner's promise of 2 working days without anybody pressing a button.
4. **The time it promises?** Razorpay's own: the bank shows a refund within 7 working days, the same as the email of #145.
5. **The coupon's use?** Given back, as decided in #162.
6. **Is the shop told?** No email. The order shows `CANCELLED` in the list and on the dashboard for admins, and the history of changes has the entry. Also possible: an email to the owner for each cancel.
7. **The email's words?** As above, one of three cases. The review of #174 reads them before launch.

Settled while building it, also delegated:

8. **The page sends the status that it showed,** so a repeat gets the first answer and a shopper never cancels what they did not see.
9. **No cancel while a payment of a waiting order is being checked.**
10. **An unpaid order's payment becomes `FAILED` when the shopper cancels it.**
11. **The listeners act on a shopper's own cancel only.** An admin's cancel (#153) decides its own, and the shop's cancel of an unpaid order has its own (#142).

## What later tickets must do

- **#144 (payments that come late):** a capture of an order that the shopper cancelled is refunded with `PAID_LATE`, and never confirms the order again, because the shopper asked for it to be cancelled. Tell it apart from an order that the shop cancelled when its time to pay ran out by the mover of its move to `CANCELLED`.
- **#153 (an admin cancels):** widen `order.release_cancelled_order` and `order.refund_cancelled_order` to `ADMIN`, and write its own email with the admin's reason. `Refunding.cancelled()` in the tests of #145 cancels by an admin and asks for refunds itself, so it then has to take the listener's refund instead.
- **#151 (returns):** the order's page shows "Ask for a return" in the same place, for a delivered order.
- **#170 (the legal pages):** `/cancellation` says the same as this: until the order is packed, on the order's page, the money back within 7 working days to the way it was paid.
- **#174 (the review before launch):** read the email of a cancel, and the dialog.
- **#177 (alarms):** `cancelled_order_stock_kept` and `cancelled_order_refund_not_asked`.

## What is cut

- **Cancelling part of an order,** or after it is packed.
- **An admin's cancel** (#153), and an admin's button for it.
- **A payment that Razorpay takes after the cancel** (#144).
- **A reason, and an email to the shop.**

## See also (do not follow recursively)

- [issue-146-order-state-machine.md](issue-146-order-state-machine.md) - the moves and `OrderStates.move`
- [issue-145-refunds.md](issue-145-refunds.md) - refunds, and what a caller does
- [issue-142-payment-expiry-job.md](issue-142-payment-expiry-job.md) - the shop's own cancel of an unpaid order
- [../high-level/order-lifecycle.md](../high-level/order-lifecycle.md) - the rows to `CANCELLED`
