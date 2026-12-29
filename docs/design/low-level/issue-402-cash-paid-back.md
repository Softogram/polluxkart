# E14-10 Returns: paying back the cash of a returned order

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-29), in `api/order/`, `api/notification/`, `api/app/` and `web/`.**
Ticket: #402 (E14-10), part of epic #24.
Test plan: [../test/issue-402-cash-paid-back.md](../test/issue-402-cash-paid-back.md)

## Words used below

- **Cash on delivery:** the shopper pays the courier in cash at the door, and the courier pays the shop later (#150).
- **Payback:** the shop sends the cash of a returned order back to its shopper from the shop's bank, by hand, and an admin records it here.
- **UPI:** India's system for paying from one bank account to another at once, by phone.
- **UPI ID:** the short address of a bank account for UPI, such as `name@bank`.
- **Bank transfer:** a payment from one bank account to another by NEFT, RTGS or IMPS, India's three ways of sending money between banks. It needs the account number and the IFSC.
- **IFSC:** the code of a bank's branch, 11 letters and digits, such as `SBIN0001234`.
- **The bank's reference:** the number that the shop's bank gives the payment, such as the UTR (unique transaction reference) of a bank transfer or the 12 digits of a UPI payment. The shopper's bank statement shows the same number.
- **Idempotency key:** a random id that a request carries, so that the same request sent twice, after a double click or a lost answer, is done once.
- **Transaction:** a group of database changes that are saved all together or not at all.
- **Lock:** a row that one transaction holds, so that every other one that wants it waits.
- **Trigger:** a rule in the database that runs by itself when a row is written.
- **Event and listener:** a note that something happened, saved in the transaction of the change, and code that acts on it after the change is saved, tried again until it succeeds (#68).
- **Personal data:** anything that tells who a person is or what they own. A UPI ID and a bank account are personal data.
- **Confirm dialog:** the question that a page asks before an action that cannot be undone or that moves money (`ConfirmDialog`).

## What was already decided before this document

- **Cash on delivery orders are refunded to a UPI ID or bank account that the shopper gives, within 7 working days** (owner decision, 2026-12-22, on #169).
- **The shopper gives the UPI ID or bank account by phone or by email, and the admin types it into the record of the payback** (owner decision, 2026-12-29, answer A on #402). No form on the shopper's order page at launch. The details are kept in one place only, the record of the payback, and an admin checks them with the shopper before any money leaves.
- **A returned cash order owes its cash** (#401): it is `RETURNED` exactly when its payment is `REFUND_PENDING` or `REFUNDED` (`orders_cash_owed_when_returned`), and `REFUNDED` comes only from `REFUND_PENDING` (`orders_cash_owed_as_collected`).
- **A full refund** (owner decision, 2026-12-22, on #169): the whole total that the courier collected, delivery and the fee for cash included.
- **A shopper who is owed money cannot delete the account** (#167): `Unfinished` names a `RETURNED` order at `REFUND_PENDING` as money coming back. So the details exist only for orders whose money went back.
- **Orders stay whole for 8 years after an account is deleted** (#167), with the name and the address of their invoice.
- **Services call each other only through their interfaces, and never while a transaction is open** (owner decision, 2026-09-13).

## Why

A shopper returned a phone that arrived cracked, and paid for it in cash at the door.
The shop accepted the return (#401) and owes the cash.
The shop has no Razorpay payment to refund, so an admin calls or emails the shopper, checks the UPI ID or bank account with them, sends the money from the shop's bank, and records it.
The record must be written once, with the whole amount, also after a double click, a lost answer or two admins pressing at the same moment, because each extra record would be money that the books say left twice.
The shopper's details are personal data, so they stand in that record alone, and nowhere else.

## The request

`POST /api/v1/admin/orders/{number}/cash-payback`, for an admin with the code of their authenticator app, as every address under `/api/v1/admin/`.

- The header `Idempotency-Key` is a new UUID for each confirm dialog that the page opens.
- The body says what the admin sent, after it left the shop's bank:
  `{"amountPaise": 2999900, "way": "UPI", "upiId": "name@bank", "reference": "412345678901"}` or
  `{"amountPaise": 2999900, "way": "BANK_TRANSFER", "accountNumber": "123456789012", "ifsc": "SBIN0001234", "reference": "SBIN526363123456"}`.
- The answer is `200` with `{"number": "...", "paidBackAt": "..."}`. A repeat with the same key and the same details gets the same answer.

### The form of each field

Checked before anything is read, `400 validation_failed` with the field otherwise, and checked again by the database:

| Field | Form |
|---|---|
| `amountPaise` | A whole number above 0 |
| `way` | `UPI` or `BANK_TRANSFER` |
| `upiId` | For `UPI` only, and needed then: 2 to 64 letters, digits, `.`, `_` or `-`, then `@`, then 2 to 64 letters or digits |
| `accountNumber` | For `BANK_TRANSFER` only, and needed then: 9 to 18 digits |
| `ifsc` | For `BANK_TRANSFER` only, and needed then: 4 letters, a `0`, then 6 letters or digits. Small letters are taken as capitals |
| `reference` | 6 to 35 letters or digits. Small letters are taken as capitals |

Spaces at the ends of a field are dropped, so that a copy from a bank's page fits.
A field of the other way is refused rather than ignored: `{"way": "UPI", "accountNumber": ...}` is `400 validation_failed`, because a page that sends both has a mistake.

### What `CashPaybacks.record` does, in this order

1. **The order.** No such number is `404 order_not_found`.
2. **Under the order's lock,** in one transaction: it holds the order's row with `FOR UPDATE`, the same lock as every move, the record of the cash (#150) and the accept of a return (#401), so all of them take turns.
   1. **The key.** A payback that this key recorded before: of this order with the same details, the first answer; with other details, or of another order, `400 payback_key_reused`.
   2. **Paid online:** `409 not_paid_in_cash`. Its money goes back through Razorpay (#145).
   3. **Paid back already, with another key:** `409 cash_paid_back_already`.
   4. **Not owed:** an order that is not `RETURNED` with its payment `REFUND_PENDING` is `409 cash_not_owed`, such as a cash order that is delivered, or waits for its return.
   5. **Not the whole amount:** an amount other than the order's total is `400 payback_amount_wrong`, and the page names the amount that is owed.
   6. **The record.** It writes the payback with the key, the admin and the moment, sets the payment from `REFUND_PENDING` to `REFUNDED` (`OrderBook.markCashPaidBack`), and publishes the audit entry `ORDER_CASH_PAID_BACK`, whose change is the field `ORDER_PAYMENT_STATUS`, and the event `CashPaidBack`.

Nothing changed after a refusal.
So two admins who press at the same moment record the payback once: one gets `200`, the other `409 cash_paid_back_already`, and the page shows who recorded it.
Ten presses with one key make one record, and every answer is the first one.

**Why the amount is typed and must be the whole total:** the admin types what the bank's receipt says.
When it says ₹2,999 for an order of ₹29,999, the shop refuses the record, and the admin sees the mistake before the books hold it.
A payback in parts is cut (below): the owner decided a full refund.

**Why the key is compared with every detail:** a second press after a lost answer sends the same details, and gets the same answer.
The same key with another amount or another UPI ID is a page that changed its mind, and the shop says so rather than answering as if the first were meant.

## The database

`orders.cash_paybacks`: one row for each order whose cash went back.

| Column or rule | Says |
|---|---|
| `order_id` | The primary key and a foreign key to the order: one payback for each order at most |
| `payback_key` | Unique (`cash_paybacks_key_once`) |
| `amount_paise`, `way`, `reference`, `paid_back_by`, `paid_back_at` | What was sent, how, the bank's number of it, the admin and the moment. Never change |
| `upi_id`, `account_number`, `ifsc` | Where it went. Forgotten when the shopper deletes the account (below) |
| `forgotten_at` | When they were forgotten. Null while they are kept |
| `cash_paybacks_way_known` | `way` is `UPI` or `BANK_TRANSFER` |
| `cash_paybacks_go_somewhere` | While kept, a payback by UPI has its UPI ID and no account, and a bank transfer its account number and IFSC and no UPI ID; once forgotten, none of the three |
| `cash_paybacks_in_form` | Every field in the form above, and an amount above 0 |
| `cash_paybacks_of_owed_cash` | Before a row is written: its order is paid in cash, `RETURNED`, and at `REFUND_PENDING` |
| `cash_paybacks_of_the_whole_cash` | Before a row is written: its amount is its order's total |
| `cash_paybacks_only_forget` | A row changes only once, from kept to forgotten: the three details become empty and `forgotten_at` gets its moment, and nothing else of it changes |
| `orders_cash_paid_back_as_recorded` | An order's payment in cash becomes `REFUNDED` only with its payback row |

The running shop (`pk_app`) may add a row and read them, may change only the four columns of forgetting, and never deletes one.
With `orders_cash_owed_as_collected` (#401), cash is paid back only once it is owed, and only once.
`CashPaybackBook` in `order/internal/persistence` holds the order's row and reads, writes and forgets the paybacks.
`OrderBook.markCashPaidBack` is the eighth statement of the shop's code that changes an order (`OneWayToMoveAnOrderTest`).

## What follows the record

One listener of `CashPaidBack`, with no transaction open:

| Listener | Does | A repeat |
|---|---|---|
| `order.cash_paid_back_email` | One email to the shopper, keyed `order.cash_paid_back/<order id>`; none for a shopper who deleted the account since (#167) | The outbox keeps the key once |

The record comes first, and the email follows it.
A listener that fails is not lost: its event stays open and is handed to it again, and the alarm of #177 sees one that gave up.
The event names the order alone, never where the money went, because events are kept for 30 days.

## The email

`CashPaidBackEmail` in `notification.api`, with the templates `email/cash-paid-back.txt` and `.html`:

- **Subject:** "We have paid back the cash of order PK2612-00042".
- "We have paid back ₹29,999, the cash that you paid on delivery for order PK2612-00042, by UPI." or "by bank transfer."
- "The bank's reference of the payment is 412345678901. Your bank's statement shows the same number."
- "See your order".

It names the amount, the way and the bank's reference, which are the shop's, and never the UPI ID or the account, which are the shopper's.
The review of every email before launch (#174) reads it again.

## The shopper's details: where they are, and where they are not

| Place | The UPI ID or bank account |
|---|---|
| `orders.cash_paybacks` | The one place where they are kept, until the shopper deletes the account |
| The admin's page of the order | Shown, with who recorded it and when, so that an admin can answer the shopper |
| The shopper's copy of their data (#166) | Shown, in the part `cashPaybacks`, because they are the shopper's own |
| The email, the event, the audit log, the API's log, the shopper's order page | Never |

**When the shopper deletes the account** (#167), the listener `order.forget_paybacks_of_deleted_account` of identity's `AccountDeleted` forgets the UPI ID, the account number and the IFSC of every payback of that account, in one statement.
It writes the moment of the event as `forgotten_at`, and identity writes the same moment as the account's `deleted_at`, so the two never differ.
The amount, the way, the bank's reference, the admin and the moment stay with the order for its 8 years, as the books need: they show that the money went back, and the bank's own record of the reference shows where.
A second delivery of the event finds nothing more to forget, and changes nothing.
The details are needed no more by then: a shopper who is owed money cannot delete the account, so every payback of a deleted account is done.
The page `/account/delete` names them among what goes.

## What the admin sees

The answer of one order for admins (`GET /api/v1/admin/orders/{number}`) gets two fields:

- `mayRecordPayback`: true exactly when the payback of the order may be recorded now: paid in cash, `RETURNED`, and at `REFUND_PENDING`. `CashPayback.mayRecord` is the one rule, for the answer and the request alike.
- `cashPayback`: what was paid back, how, where, the bank's reference, who recorded it and when, and when the details were forgotten. Null until then.

Reading the order asks the database once more only for a cash order at `REFUNDED`, the only one that can have a payback.

The order's page in admin (`/admin/orders/<number>`) shows, beside "What came back":

- **"Record the cash paid back"** while `mayRecordPayback` is true.
  Its confirm dialog, "Record the cash paid back for order PK2612-00042?", says to send ₹29,999 from the shop's bank first, to the UPI ID or bank account that the shopper gave by phone or email, after checking it with them, and then to record it here once.
  Its fields: "Amount sent, in rupees", "How it was sent" (UPI, or a bank transfer by NEFT, RTGS or IMPS), then "UPI ID", or "Account number" and "IFSC", and "The bank's reference".
  The fields start empty, so that the admin types what the bank's receipt says.
  The dialog checks that each field is filled in its form, and says which is not, before it sends anything; the API checks again.
  It says that the shopper gets an email that names the amount and the bank's reference, never the UPI ID or account, and that it cannot be undone.
  After it, the page reloads its data and says "The cash paid back is recorded." in a status region, which a screen reader reads out.
- **The payback's line,** once recorded: "Paid back ₹29,999 by UPI to name@bank, reference 412345678901.", and under it who recorded it and when.
  Once forgotten: "Paid back ₹29,999 by UPI, reference 412345678901. Where it went was forgotten when the shopper deleted the account."
- **The payment's line** for a cash order paid back: "Paid in cash, and paid back to the shopper".

A refusal shows its sentence from `explain.ts`.
`cash_paid_back_already`, `cash_not_owed` and `not_paid_in_cash` load the page again, so the admin sees where the order stands now.
Without JavaScript the button cannot work, and a line says so.

The history of changes (audit log) has the entry `ORDER_CASH_PAID_BACK`, with the payment from `REFUND_PENDING` to `REFUNDED`.

## What the shopper sees

The order's page says "Paid in cash, and refunded." already (#136), and "Returned" with "We have it back.".
It shows nothing of where the money went: the shopper gave it, and the email names the bank's reference.
The shopper may delete the account once the payback is recorded, because nothing is owed any more.

## Edge cases

| Situation | What happens |
|---|---|
| One key twice, or ten times at once | One payback, one change of the payment, one audit entry, one email; every answer the first one |
| Ten keys at once | One payback; nine `409 cash_paid_back_already` |
| The same key with another amount, way, UPI ID, account, IFSC or reference | `400 payback_key_reused`; nothing changed |
| A key that recorded another order's payback | `400 payback_key_reused` |
| An order paid online | `409 not_paid_in_cash`, also once it is returned |
| A cash order that is delivered, waits for its return, came back undelivered or was cancelled | `409 cash_not_owed` |
| A cash order paid back already | `409 cash_paid_back_already` |
| An amount other than the order's total | `400 payback_amount_wrong` |
| A field of the wrong form, missing, or of the other way | `400 validation_failed`, with the field |
| The email fails | The payback stays recorded; the event is handed to the listener again, which writes one email |
| The shopper deleted the account between the record and its email | No email; the payback stays recorded |
| The shopper deletes the account afterwards | Allowed; the UPI ID, account number and IFSC are forgotten, the rest stays |
| No such number | `404 order_not_found` |
| A shopper, a stranger, or an admin without the code | `403`, `401` and `403`, as for every admin address |

## Questions on the ticket, and how they were settled

The owner answered the one question of the ticket on 2026-12-29: A.
The rest was settled while building it, with the recommended option, and is written in [decisions.md](../../platform/decisions.md), "Paying back the cash of a returned order (2026-12-29)":

1. **One step, after the money left:** the admin records what was sent, how, where and the bank's reference, once.
2. **The admin types the amount, and it must be the whole total.**
3. **Two ways, UPI and bank transfer,** and only what each needs: a UPI ID, or an account number and an IFSC. No name of the account's holder is kept.
4. **The form of each field is checked by the page, the API and the database.**
5. **The details stand only in the record of the payback,** shown to admins and in the shopper's copy, never in the email, an event, the audit log or a log.
6. **They are forgotten when the shopper deletes the account,** and the rest of the record stays with the order. The question for the lawyer is asked on #402; nobody waits.
7. **The email names the amount, the way and the bank's reference,** keyed by the order, because an order is paid back once at most.
8. **The record has a table of its own,** `orders.cash_paybacks`, beside `orders.cash_collections` of #150.

## What later tickets must do

- **#158 (the export for the accountant):** the paybacks stand in `orders.cash_paybacks`, with their moments and the bank's references.
- **#174 (the review before launch):** read the email and the dialog.
- **#177 (alarms):** an alarm when `order.cash_paid_back_email` or `order.forget_paybacks_of_deleted_account` gives up.
- **#394 (deleting after 8 years):** delete the paybacks with their orders.
- **#416 and #424 (the new look of the account and admin pages):** keep the payback's line and the dialog.
- **Later, if wanted:** a form on the shopper's order page for the details (answers B and C of #402), and paying from the site through a bank's interface; neither changes what this ticket records.

## What is cut

- **Paying the money from the site itself.**
- **A form for the shopper's details** (answers B and C were not chosen).
- **A payback in parts,** and undoing a payback.
- **Replacements** (#403), exchanges and partial returns.

## See also (do not follow recursively)

- [issue-401-accept-returns.md](issue-401-accept-returns.md) - accepting a return, and the cash that is owed
- [issue-150-mark-delivered-and-cash-collected.md](issue-150-mark-delivered-and-cash-collected.md) - the record of the cash: the model of this one
- [issue-167-account-deletion.md](issue-167-account-deletion.md) - deleting an account
- [issue-166-account-data-export.md](issue-166-account-data-export.md) - the shopper's copy of their data
