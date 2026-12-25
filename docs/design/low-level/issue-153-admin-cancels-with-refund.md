# E14-08 An admin cancels an order, with a refund

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-25), in `api/order/`, `api/notification/` and `web/`.**
Ticket: #153 (E14-08), part of epic #24.
Test plan: [../test/issue-153-admin-cancels-with-refund.md](../test/issue-153-admin-cancels-with-refund.md)

## Words used below

- **Move:** one change of an order's status, made only by `OrderStates.move` (#146), with a row of the order's history, its event and an audit entry.
- **Idempotency key:** a random id that a request carries, so that the same request sent twice, after a double click or a lost answer, is done once.
- **Reservation:** the units of stock that an order holds (#123). It is `COMMITTED` once the order is confirmed, `RELEASED` when the units go back on the shelf, and `CONSUMED` when the parcel leaves (#149).
- **Attempt:** one try to pay one order online (#138). It is **captured** when Razorpay took the order's total for it (#139).
- **Refund:** money that the shop sends back for a captured attempt, through Razorpay, once and never more than was taken (#145).
- **Event and listener:** a note that something happened, saved in the transaction of the change, and code that acts on it after the change is saved, tried again until it succeeds (#68).
- **Transaction:** a group of database changes that are saved all together or not at all.
- **Confirm dialog:** the question that a page asks before an action that cannot be undone or that moves money (`ConfirmDialog`).
- **Audit log:** the shop's list of who changed what and when (#165), at `/admin/audit`.

## What was already decided before this document

- **An admin may cancel until the order is shipped, and nobody after** ([decisions.md](../../platform/decisions.md), "The states of an order (2026-12-22)").
  The table of moves has `CONFIRMED` to `CANCELLED` and `PACKED` to `CANCELLED` by an admin since #146, each with a note required of the admin, and no move from `SHIPPED` to `CANCELLED`.
- **A refund of an online payment starts within 2 working days of the cancel** (owner decision, 2026-12-22, on #169).
- **A cancelled order gives its coupon's use back, whoever cancelled it** (delegated choice of #162, built in `CouponsOfOrders`).
- **A caller of refunds moves the order first, and then, in a listener with no transaction open, asks for a refund of each captured attempt with a key made from the move and the attempt** (#145, "What later tickets must do").
- **A cancel leaves out a second payment of an order that was paid already,** because that one goes back by itself (#144): `toGiveBack` is the taken attempts less those of `LatePaymentBook.paidTwice`.
- **A payment that comes after a person's cancel goes back in full and never brings the order back** (#144, `CANCELLED_FIRST`).

## Why

The shop sometimes cannot keep an order: the unit on the shelf turns out damaged, the courier cannot reach the address, the order looks like fraud, or the shopper phones after packing.
Until now nothing let an admin cancel an order, and the first version cancelled without giving the money back ([legacy audit](../../legacy/audit-2026-09.md), section 3.2).
So an admin's cancel must happen once, give the stock back once, and start each refund once, also after a double click, a lost answer, a restart of the server, or a second admin who ships the order at the same moment.

## The change

### The request

`POST /api/v1/admin/orders/{number}/cancellation`, for an admin with the code of their authenticator app, as every address under `/api/v1/admin/`.

- The header `Idempotency-Key` is a new UUID for each confirm dialog that the page opens, so two presses of one dialog cancel once.
- The body names the status that the page showed, why, and a note for the shop:
  `{"from": "PACKED", "reason": "OUT_OF_STOCK", "note": "The screen of the unit on the shelf is cracked."}`.
- The answer is `200` with the order's number and when it was cancelled, `{"number": "...", "cancelledAt": "..."}`.
  A repeat with the same key gets the same answer, also after the order moved on.

It does this, in this order (`AdminCancellations.cancel` in `order.internal`):

1. **The table.** A `from` that an admin may not cancel from (`PENDING_PAYMENT`, `SHIPPED` and every later status, `CANCELLED`) is `409 illegal_transition`, before anything is read.
2. **The order.** It finds the order's id by its number (`OrderBook.idOf`). No such number is `404 order_not_found`.
3. **The move.** `OrderStates.move` from `from` to `CANCELLED`, by the admin, with the note, the reason and the key.
   It holds the order's row until the move is written, so another move of the same order waits for it and then sees what it did.
   `order_status_changed` when somebody moved the order since, `move_key_reused` for a key of another move, and nothing changed then.

So two presses at once with one key make one move, and the second gets the first one's answer; ten keys at once make one move, and nine get `409 order_status_changed`.
An admin's cancel and another admin's "ship" at the same moment both ask for the order's row: exactly one wins, and the other changes nothing.

The body is checked before anything else: no `from`, no `reason`, a reason that nobody knows, no note, a note of spaces or one over 500 characters is `400`, and so is a request without the key.

### Why and the note

Every admin's cancel has both, and they are for different readers.

- **The reason** is one of five, `CancelReason` in `order.internal`: `OUT_OF_STOCK` (out of stock or damaged), `SHOPPER_ASKED`, `ADDRESS_NOT_REACHABLE`, `SUSPECTED_FRAUD` and `OTHER`.
  The shopper is told it in their email, in plain words of their own.
- **The note** is the admin's own words, for the shop: the history on the order's page in admin shows it, and so does the shopper's copy of their data (#166), which holds everything that the shop keeps about them.
  The order's page and the email never show it, because a note may name a suspicion.

The reason is a column of the order's history, `orders.order_status_history.reason`, written by the move itself.
`Move` carries it, so a repeat with the same key and another reason is `move_key_reused`, as one with another note is.
`Move` refuses a reason for any other move, and `OrderStates.move` refuses an admin's cancel without one with `cancel_reason_needed`, before the database's own rule, which says the same:

- `order_status_history_reason_known`: one of the five, or none.
- `order_status_history_reason_of_an_admins_cancel`: a reason exactly for an admin's move to `CANCELLED`.

The migration first gives every admin's cancel that some database holds already the reason `OTHER`, because the rule would refuse them otherwise.
No real shop holds one: no address let an admin cancel before this ticket.

### What follows the move

The three listeners of `OrderCancelled` in `CancelledOrders` (#137) now act on **a person's cancel**: the shopper's, or an admin's.
They keep their ids, because a waiting publication of an event names its listener, and an id that changed would leave it waiting for ever.
The shop's own cancel of an unpaid order still has its own (`ExpiredOrders`, #142), and the listener of the coupon's use acts on every cancel, as before.

| Listener | Does | A repeat |
|---|---|---|
| `order.release_cancelled_order` | `InventoryApi.release` of the order's reservation, which is `COMMITTED` for a confirmed or a packed order | A released reservation is released already, and nothing changes |
| `order.refund_cancelled_order` | For each attempt of `toGiveBack`, `PaymentApi.refund` of its whole amount, with the reason `CANCELLED` and the key `keyOf(move, attempt)` | The same key gets the same refund, and Razorpay is asked once |
| `order.order_cancelled_email` | One email to the shopper, "Your order PK2612-00042 is cancelled", with the reason's words for an admin's cancel | The outbox keeps the key `order.order_cancelled/<move id>` once |

**The stock.**
A packed order has not left the shop: its units are on hand and held, because only shipping consumes them (#149).
So `release` gives them back for a packed order exactly as for a confirmed one, and they can be sold again at once.
Whoever packs the parcel again puts the units back on the shelf; nothing in the shop tracks a box.

**The refund.**
The same as a shopper's cancel: payment writes each refund before it asks Razorpay, finishes it with its own job if Razorpay does not answer (#145), and publishes `RefundRequested` and `RefundProcessed`, which make the order `REFUND_PENDING` and then `REFUNDED`.
A refund that fails after the move is not lost: its listener's event stays open and is handed to it again (`EventRetry`), and its key makes the second try the same refund.
A cash order has nothing to give back: nobody paid it yet.

**The email** has the shopper's three cases of #137 for the money, and its first line says who cancelled and why:

| Reason | The first line |
|---|---|
| The shopper cancelled | Order PK2612-00042 is cancelled, as you asked. |
| `SHOPPER_ASKED` | We have cancelled order PK2612-00042, as you asked us to. |
| `OUT_OF_STOCK` | We are sorry: we have cancelled order PK2612-00042, because we cannot send it. The item is out of stock, or the one we have is damaged. |
| `ADDRESS_NOT_REACHABLE` | We are sorry: we have cancelled order PK2612-00042, because we cannot deliver to its address. |
| `SUSPECTED_FRAUD` | We are sorry: we have cancelled order PK2612-00042, because we could not confirm it. |
| `OTHER` | We are sorry: we have cancelled order PK2612-00042. |

The email's own record says what the shopper is told, `OrderCancelledEmail.Why`, so the notification service never reads the word fraud: order turns `SUSPECTED_FRAUD` into `COULD_NOT_CONFIRM`.
The listener reads the reason of the move from the history (`OrderBook.reasonOf(move)`), so the event `OrderCancelled` stays as it was.

### What the admin sees

The answer of one order for admins (`GET /api/v1/admin/orders/{number}`) gets two fields:

- `allowedMoves`: the statuses that an admin may move the order to now, from `Transitions`, such as `["PACKED", "CANCELLED"]` for a confirmed order.
  The page decides nothing from its own rules: it shows "Cancel this order" only while `CANCELLED` is in the list.
  #149 shows its own buttons from the same list.
- `refundIfCancelledPaise`: what a cancel now would give back, the sum of `toGiveBack`, the same as the listener refunds. `0` for an order in cash.

Each move in `history` gets its `reason`, so the page shows why an admin cancelled, with the note under it.
Reading the order asks the database of orders four times now, one more for the payments that went back as paid twice, however many lines and moves the order has.

The order's page in admin (`/admin/orders/<number>`) shows "Cancel this order" under the details at the top, where #149's buttons will join it.

- It opens a confirm dialog titled "Cancel order PK2612-00042?", which says that the order will not be packed or sent and that a cancel cannot be undone, and names the money: "₹29,999 goes back to the shopper, to the account or card that paid it." for an order paid online, and "It was to be paid in cash on delivery, so nothing goes back." for cash.
- Inside, the admin picks why, from the five, and writes a note for the shop; the page says that the shopper is told the reason in an email and never sees the note.
  Without both, "Cancel the order" sends nothing and says what is missing.
- "Cancel the order" sends the request with the dialog's key and the status that the page showed.
  The page then reloads its data and says "The order is cancelled." in a status region, which a screen reader reads out.
- A refusal shows its sentence from `explain.ts` above the button. `order_status_changed` and `illegal_transition` also reload the page, so the admin sees where the order stands now.
- Without JavaScript the button cannot work, and a line says so.

The history of changes (audit log) has the move's entry already, `ORDER_STATUS_CHANGED` by the admin, from `OrderStates.move`.

## Edge cases

| Situation | What happens |
|---|---|
| The same key twice, or ten times at once | One move, one release, each refund once, one email; every answer is the first one |
| Ten keys at once | One move; nine `409 order_status_changed` |
| `from` is `PENDING_PAYMENT`, `SHIPPED`, `DELIVERED`, `RTO`, `RETURN_REQUESTED`, `RETURNED` or `CANCELLED` | `409 illegal_transition`, nothing read |
| `from` is `PACKED`, and another admin shipped it meanwhile | `409 order_status_changed`; the page reloads and shows no button |
| A cancel and a "ship" at the same moment | Exactly one of the two |
| The same key with another reason or another note | `400 move_key_reused`, and nothing changes |
| No such number | `404 order_not_found` |
| A shopper, a stranger, or an admin without the code | `403`, `401` and `403`, as for every admin address |
| An order paid twice | Only the payment that the order kept goes back by the cancel, and the email names that amount; the second one went back by itself (#144) |
| Razorpay takes another payment of the order after the cancel | #144 gives it back with `PAID_LATE`, and never brings the order back |
| The refund listener fails, such as when the database is away | Its event stays open and is handed to it again; the key makes the retry the same refund |
| Razorpay answers a refund late, or not at all | The refund stays `REQUESTED`, payment's job finds or asks it, and the order still ends `REFUNDED` |
| A refund that Razorpay refuses | The order stays `REFUND_PENDING`, and a person sees `refund_refused` (#145) |
| The order took a coupon | Its use is given back by `order.give_back_coupon` |
| A cash order | Released, no refund, and the shopper's count of open cash orders goes down |

## Questions on the ticket, and how they were settled

The ticket asked six questions.
Three touch money or what the shop is, so they were asked on #153 on 2026-12-25 with the recommended option, which is built; nobody waits for the answer.
The other three are delegated choices, "An admin cancels an order (2026-12-25)" in [decisions.md](../../platform/decisions.md).

1. **A reason?** From a short list with "other", and a note that is required, as the table of moves asked since #146. The shopper is told the reason in their own words and never the note. Also possible: free text only, which the email could not show safely.
2. **An order that waits for its payment?** No (asked). The shop ends it within its 30 minutes, and the shopper can cancel it.
3. **Always a full refund?** Yes (asked). A smaller refund is a return's or a goodwill matter.
4. **The coupon's use?** Given back, as decided in #162.
5. **The email's words?** As above. The review of #174 reads them before launch.
6. **Which admins?** Any admin (asked), named in the history and the audit log.

Settled while building it, also delegated:

7. **The page sends the status that it showed,** as the shopper's does, so a repeat gets the first answer and an admin never cancels a shipped order that their page showed as packed.
8. **The listeners of #137 act on a person's cancel,** keeping their ids, rather than three new listeners of an admin's cancel.
9. **The answer of one order says which moves an admin may make** (`allowedMoves`), from the table, for #149 too.
10. **The reason is a column of the history,** written by the move, not a part of the note.

## What later tickets must do

- **#149 (packing and shipping):** show "Mark as packed" and "Mark as shipped" from `allowedMoves`, beside "Cancel this order", and keep the race of a cancel against a ship in its own tests: the move decides, so its invoice must be asked only after the ship's move can no longer be refused, or a cancel that wins leaves an invoice behind.
- **#151 (returns):** a return's refund is its own listener, with its own key from its own move; it does not use `CancelReason`.
- **#170 (the legal pages):** `/cancellation` says that the shop may cancel an order before it ships, and gives all the money back.
- **#174 (the review before launch):** read the email of each reason, and the dialog.
- **E20-11 (staff roles):** if the owner wants only some admins to cancel with a refund, this address gets its own rule.
- **Later, if wanted:** the shopper's order page could say why the shop cancelled, from the same reason; today only the email says it.

## What is cut

- **Cancelling part of an order,** or after it is shipped.
- **A smaller refund,** and a refund of cash on delivery, which nobody has paid before the parcel comes.
- **An admin's cancel of an order that waits for its payment.**
- **The reason on the shopper's own order page.**

## See also (do not follow recursively)

- [issue-137-shopper-cancels-before-packing.md](issue-137-shopper-cancels-before-packing.md) - the shopper's cancel and the listeners that this widens
- [issue-146-order-state-machine.md](issue-146-order-state-machine.md) - the moves and `OrderStates.move`
- [issue-145-refunds.md](issue-145-refunds.md) - refunds, and what a caller does
- [issue-144-late-payment-capture.md](issue-144-late-payment-capture.md) - a payment after the cancel, and an order paid twice
- [issue-147-admin-order-list-and-detail.md](issue-147-admin-order-list-and-detail.md) - the order's page in admin
