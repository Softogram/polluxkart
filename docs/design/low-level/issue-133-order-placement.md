# E12-04 Placing an order, once for each attempt, with its stock held first

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22), in `api/order/`, `api/cart/` and `web/src/app/(shop)/(store)/checkout/`.**
Ticket: #133 (E12-04), part of epic #22.
Test plan: [../test/issue-133-order-placement.md](../test/issue-133-order-placement.md)

## Words used below

- **Quote:** the server's calculation of every amount of a checkout from today's data (#131).
  It saves nothing.
- **Paise:** hundredths of a rupee.
  Every amount here is a whole number of paise.
- **Idempotency key:** a random id that the page makes once for one attempt to order, and sends in the header `Idempotency-Key`.
  When the same request comes again with it, after a double click or a lost answer, the shop places the order once and answers with that order.
- **Attempt:** one press of "Place order" with one address, one way to pay and one total, together with every repeat of that press.
- **Fingerprint:** a short number worked out from the body of a request (SHA-256, a standard way to turn any text into 64 letters and digits).
  Two bodies with the same fingerprint are the same body.
- **Reservation:** units that inventory holds for one order, so nobody else can buy them (#123).
  It is `ACTIVE` while it waits, `COMMITTED` for a confirmed order, `RELEASED` when given back.
- **Sweeper:** inventory's job that gives back `ACTIVE` reservations 15 minutes after their hold ends (#124).
- **Snapshot:** a copy of something as it was at one moment, kept with the order, so later changes do not reach it.
- **Sequence:** a counter in the database that gives each caller the next number, also when many ask at once.
- **Deferred check:** a rule of the database that is checked when the transaction ends, not after each row, so that it can look at an order and all its lines together.
- **Transaction:** a group of database changes that are saved all together or not at all.
- **Rate limit:** a limit on how often one shopper may do something, after which the shop answers 429 ("too many requests") with `Retry-After`, the seconds to wait.
- **Event and listener:** a note that something happened, saved in the same transaction as the change, and a piece of code that acts on it after the change is saved, tried again until it succeeds (#68).
- **IDOR (insecure direct object reference):** reading or using somebody else's data by sending its id.
- **CSRF (cross-site request forgery):** another website making a shopper's browser send a change to the shop.
  Every change from the browser repeats a token that other websites cannot read.

## What was already decided before this document

- **The order service orchestrates, and inventory and order never share a transaction** (owner decisions, 2026-09-13 and 2026-12-19, [service-boundaries.md](../high-level/service-boundaries.md), "Placing an order across services").
  Stock is reserved first in inventory's own transaction, then the order is saved, a failed save releases it, and the sweeper is the safety net.
- **The quote is the one source of every amount** (#131), and the order stores what a fresh quote says.
- **The delivery fee is one rule, read anew for every quote** (#132), so a change between the page and the press shows as a changed total.
- **Reservations** (#123): `InventoryApi.reserve` with a key and an order id, all lines or none, a refusal saves nothing, at most one live reservation of an order, and moves that change nothing when repeated.
- **Pictures are never changed and never deleted** ([media](../../services/media/README.md)), so an order can keep a picture's addresses.
- **Finished work is merged without the owner** once `make ci` passes, and smaller questions are delegated choices (owner decisions, 2026-12-19 and 2026-12-20).

## Why

The first version could sell the last phone twice, and a double click made two orders ([legacy audit](../../legacy/audit-2026-09.md), sections 3.1 and 3.3).
It also showed a past order with today's product, so a renamed product or a new photo changed what an old order seemed to hold, and an archived product left the order without a picture.

So the shop places exactly one order for each attempt, holds its stock before it saves it, never charges a total that the shopper did not see, and copies everything that the order shows.

## The change

### The address and what it asks

`POST /api/v1/orders`, for a signed-in shopper, with the CSRF token like every change from the browser.

```http
POST /api/v1/orders
Idempotency-Key: <a new UUID for each attempt>

{ "addressId": "0b6f...", "paymentMethod": "ONLINE", "expectedTotalPaise": 3000000 }
```

- `addressId` and `paymentMethod` are the same as the quote's (#131): one of the shopper's own addresses, and `ONLINE` or `CASH_ON_DELIVERY`.
- `expectedTotalPaise` is the total that the page showed when the shopper pressed.
- The cart is not in the request: it is the account's own, as for the quote.
- The key is required and must be a UUID (a random id in a fixed form), or the answer is 400 `validation_failed` that names the header.

### What it answers

201, and the same answer for every repeat of the attempt:

```json
{ "number": "PK2612-00042", "status": "PENDING_PAYMENT", "paymentMethod": "ONLINE", "totalPaise": 3000000, "placedAt": "2026-12-22T10:15:00Z" }
```

A new order is `PENDING_PAYMENT` with payment status `AWAITING` when the shopper pays online, and `CONFIRMED` with `COD_PENDING` for cash on delivery ([order-lifecycle.md](../high-level/order-lifecycle.md)).
The answer of a repeat is read from the saved order, which never changes its amounts.

### Refusals

| Status and code | When | What was kept |
|---|---|---|
| 400 `validation_failed` | No key, a key that is no UUID, or a field missing | Nothing |
| 400 `malformed_body` | An unknown way to pay, an id that is no id, a total that is no whole number | Nothing |
| 400 `order_key_reused` | The key came before with another address, way to pay or total | Nothing new |
| 401 `unauthenticated` | No session | Nothing |
| 404 `delivery_address_not_found` | The address is not in the shopper's book, also when it is somebody else's | A stopped attempt |
| 409 `order_not_ready` | The fresh quote lists a problem (#131), such as a line out of stock or an area not delivered to | A stopped attempt |
| 409 `price_changed` | The fresh quote's total is not `expectedTotalPaise` | A stopped attempt |
| 409 `not_enough_stock` | Inventory refused to hold a line, because other shoppers took the units since the quote | A stopped attempt |
| 409 `order_being_placed` | Another request of the same attempt is still at work after 10 seconds | Nothing new |
| 429 `rate_limited` | More than 10 new runs of attempts of one shopper in 15 minutes, with `Retry-After` | Nothing new |
| 503 `service_unavailable` | The database did not answer | A stopped attempt, or stock held that is given back |

A stopped attempt holds no stock and no order.
It is the row that remembers the key and its body, so that the same key with another body is refused, and the same key with the same body may try again.

`price_changed`, `order_not_ready` and `not_enough_stock` say only what happened.
The page then asks for a fresh quote, as it does after every choice, and shows it with a sentence.
The documents had planned the fresh quote inside the answer of `price_changed`.
A second request costs little, and it keeps one shape for every error ("Delegated choice", below).

### The steps, and what each leaves behind

`Placements.place` opens no transaction of its own, because no service may be called inside one (`ServiceCallGuard`).

1. **A repeat is answered at once.**
   When the shopper has an attempt with this key, and its fingerprint differs, the answer is `order_key_reused`.
   When it is placed, the answer is its order.
2. **The attempt is claimed,** in its own short transaction, as one row of `orders.attempts`.
   The row names the order id and the key of the reservation that this run of the attempt will use.
   A new attempt, and a new run of a stopped one, count toward the rate limit in that same transaction, so a refusal of the limit writes nothing.
   Two requests of one attempt meet at its row: the second waits for the first, so a double click counts once.
3. **A fresh quote,** with `Quotes.quote`, exactly as the page asked for it.
   It refuses with `order_not_ready` unless the quote can be placed, and with `price_changed` unless its total is the expected one.
   A refusal stops the run, and nothing is held yet.
4. **Inventory holds the stock,** with `InventoryApi.reserve`: that key, that order id, every line of the quote, and 30 minutes.
   A refusal stops the run and answers `not_enough_stock`.
5. **The order is saved,** in one transaction: the attempt becomes `PLACED`, and the order, its lines, the first row of its history and the event `OrderPlaced` are written.
6. **The ordered versions leave the cart,** with `CartApi.takeOut`, after the save.
   A failure there is written into the log and changes nothing else, because the order stands.
7. **For cash on delivery, the reservation is committed** by order's own listener of `OrderPlaced` (`order.commit_cash_order`), so a confirmed order keeps its stock past the 30 minutes.
   An online order's reservation stays active until its payment (E13).

The claim comes before the quote so that two requests of one attempt meet at one row before either of them counts or reads anything.
A first draft quoted first and claimed after, and the rate limit then counted every request of a double click.

### One attempt, one order: the attempt row decides

`orders.attempts` has one row for each shopper and key, with the fingerprint, a state, the order id of the run, the key of its reservation, and when the run began.

| State | Meaning | A request with the same key and body |
|---|---|---|
| `PLACING` | A run is at work, or died | Waits up to 10 seconds for it to end, and then answers as below. A run older than 1 minute counts as dead, and the request takes it over with the same order id and the same reservation key |
| `PLACED` | The order is saved | Answers with the order |
| `STOPPED` | The run was refused or failed, and holds no stock it knows of | Starts a new run, with a new order id and a new reservation key |

The two steps that end a run, the save and the stop, each change the row only while it is `PLACING` with this run's order id, under the row's lock.
So exactly one of them wins, and the loser knows it:

- **A save that comes second** changes nothing, rolls back, and answers with the order that the first saved.
- **A stop that comes second** finds the order placed, gives nothing back, and answers with that order.
  This is the rule of the documents that "a duplicate key is not a failure": the reservation belongs to the saved order.
- **Stock is given back only after a stop that won.**
  Without that rule, a run whose save failed could give back the stock of another run of the same attempt that saved its order a moment later.

What two runs of one attempt can never do:

- **Hold stock twice.** A run that takes over uses the same order id and the same reservation key, so inventory answers with the same reservation. And inventory never holds a second live reservation of one order (`order_holds_stock`).
- **Save two orders.** The attempt row turns `PLACED` once, a trigger refuses any change of it after that, and the order id is the primary key of `orders.orders`.

**A refusal keeps no stock.**
An attempt refused at step 3 or 4 ends `STOPPED`, holding nothing.
The same key with the same body may try again, as inventory's reservations allow (#123), and that new run counts toward the limit.
The page makes a new key anyway when the shopper's choices or the total change.

### A crash between two services leaks nothing

| The process dies, or a step fails | What stays | Who frees it |
|---|---|---|
| After step 2 or 3 | An attempt `PLACING`, nothing held | A repeat after 1 minute takes the run over |
| In step 4, or right after it | An active reservation, no order | The sweeper, after 30 minutes and 15 of grace. A repeat takes the run over and finds the same reservation |
| The save fails | Nothing: the stop wins, and the reservation is released | The run itself |
| The save fails, and the release fails too | An active reservation, no order | The sweeper |
| The save fails, and the stop fails too | An attempt `PLACING` and an active reservation | A repeat after 1 minute takes the run over and saves the order, or the sweeper frees the stock |
| After the save, before the cart | The order, the lines still in the cart | Nobody: the shopper takes them out. It is written into the log |
| The listener of a cash order fails | An active reservation of a confirmed order | The listener is tried again eight times in about two hours, long before the sweeper's 45 minutes end in most failures; if the sweeper still wins, the log says `cash_order_lost_its_stock` |

No order exists without the stock held for it at the moment it is saved.
No stock stays held for longer than the hold and the grace without an order, whatever fails.

### Fifty shoppers for the last five

The quote of each of them sees five units, because nothing is held yet.
Then inventory decides, with one conditional change of the stock row for each line, so exactly five reservations succeed (#123).
The other 45 are refused with `not_enough_stock`, or with `order_not_ready` when their quote came after the five were held.
Both leave only a stopped attempt, which holds nothing.

### The tables

All in the schema `orders`, created by one migration.

| Table | What it holds |
|---|---|
| `attempts` | One row for each shopper and key: `fingerprint`, `state`, `order_id` and `reservation_key` of the run (each unique), `started_at`. A row that is `PLACED` never changes again (trigger `attempts_placed_stays`) |
| `orders` | One row for each order: `number` (unique), `user_id`, `status`, `payment_method`, `payment_status`, `reservation_id`, `units`, the sums, the delivery fee with its taxes, `supply`, `place_of_supply`, `shop_state`, the address, the promised days, `placed_at`, `version` |
| `order_items` | One row for each line, in the order of the cart: `position`, `sku_id`, the product's `slug`, `name`, `brand`, `choices`, the `picture` (its files and words), `hsn_code`, `gst_rate_bps`, `mrp_paise`, `unit_price_paise`, `quantity`, `amount_paise`, `discount_paise`, `taxable_paise`, `cgst_paise`, `sgst_paise`, `igst_paise` |
| `order_status_history` | One row for each status an order took, the first one with no `from_status`: `to_status`, `actor` (`SHOPPER`, `ADMIN` or `SYSTEM`), `actor_id`, `at` |
| `order_numbers` | The sequence of order numbers |

**The database refuses an order whose sums do not add up.**

- Each line: `amount = unit price * quantity`, the price at most the MRP, the discount at most the amount, `taxable + CGST + SGST + IGST = amount - discount`, and IGST or CGST and SGST, never both.
- The order: `total = goods - discount + delivery fee`, `total = taxable + CGST + SGST + IGST`, the delivery fee equal to its own taxable value and taxes, and its taxes those of its `supply`.
- Together, checked when the transaction ends (the deferred check `orders_add_up`): the order has at least one line, and its units, goods, discount, taxable value and each tax are its lines' plus the delivery fee's.

`pk_app`, the database login of the running shop, may add orders, lines and history, and read them.
It may change only `status`, `payment_status` and `version` of an order, which #146 needs, and never a line, an amount or a row of history.
Since #146 it may change only `payment_status`: a new row of the history changes the status.
It may never delete any of them.

### Order numbers

`PK`, the year and month of India's time when the order was placed, a dash, and the next number of the sequence with at least five digits: `PK2612-00042`.
The number never starts again, so it alone is unique, and it may skip a number when a save fails after taking one.
An order number is not an invoice number: GST numbers its invoices without gaps for each financial year, and that is the invoice service's (#155).

### Snapshots

Each line keeps what the shopper saw and paid: the product's name, brand, slug and choices, the picture that the quote showed (the addresses of its files and its words), the HSN code, the rate, the MRP, the price, the quantity, and every amount of the tax engine.
The order keeps the address as it was, the district that the directory names for its pincode, the days that the checkout promised, the place of supply, the shop's state and whether the GST is within one state or between two.
None of them is read from catalog or identity again, so a renamed product, a new price, a new photo, an archived product or a deleted address changes nothing that the order shows.

### The rate limit

Ten new runs of attempts of one shopper in 15 minutes.
A new key starts a run, and so does the same key after a refusal.
A repeat of a run, after a double click or a lost answer, is no new run, so it does not count.
The eleventh is 429 `rate_limited` with `Retry-After`, and writes nothing.

### The shopper's copy of their data

Orders hold personal data, the address above all, so they join the copy of #166.
`OrderDataApi.ordersOf` gives every order of the account, newest first, with its number, time, status, way to pay, total, address and lines, and `DataExport` adds them as the part `orders` with a sentence that says why the shop keeps them.

### The checkout page

"Place order" stands under the sums.
It cannot be pressed while a quote is on its way, while the quote lists a problem, and while an order is being placed.
It says so with `aria-disabled` (a mark that tells a screen reader the button does nothing now) and ignores the press, as the cart's buttons do.
A truly disabled button would drop the keyboard's focus (the place where the next key press goes), and Tab would then go on from the footer instead of from the button.

- **The keyboard stays with the shopper.**
  After a refusal the focus is still on "Place order".
  A failure takes the place of the button, and the focus goes to its "Try again"; after that press it goes back to "Place order".
  The thank-you takes the place of the checkout, so its title takes the focus and a screen reader reads it out.

- **One key for each attempt.**
  The page makes a key the first time the shopper presses for an address, a way to pay and a total, and sends the same key again when they press "Try again" after a failure.
  It makes a new key when any of the three changes, also after a changed price.
- **A changed price:** the page asks for a fresh quote and says "The total changed from ₹X to ₹Y since you looked. Please check your order and place it again."
  The press after that has a new total, so it has a new key.
- **Too few left, or something else that stops the order:** the page asks for a fresh quote and says so, and the quote shows what to change.
- **Still being placed:** "We are still placing your order. Please wait a moment and try again.", with the same key.
- **Any other failure:** what `explain` says, the reference, and "Try again" with the same key.
- **Placed:** the page shows "Thank you, your order is placed", its number and total, "You pay ₹X in cash when the parcel comes." for cash, or "Your order waits for its payment." for an online one, and asks for the cart again, so the header shows it empty.

The page sends `expectedTotalPaise` exactly as the quote gave it, and adds nothing up.

## Edge cases

- **Another tab changes the cart between the quote and the press:** the order holds what the fresh quote holds.
  When the total changed, the shopper is asked again; when it did not, such as one colour swapped for another of the same price, the order holds the new colour, as the cart in the other tab says.
- **The address is deleted in another tab before the press:** 404 `delivery_address_not_found`, as for the quote.
- **Somebody else's address id:** the same 404, byte for byte, and nothing written but the asking shopper's own stopped attempt.
- **An admin changes a price or the delivery fee after the quote:** `price_changed`.
- **The same key from another shopper:** another attempt, because a key belongs to one shopper.
- **A repeat after the order was placed and its price changed since:** the order, not `price_changed`, because step 1 answers before the quote.
- **A repeat with the same key after a refusal:** a new run, which may now succeed.
- **The cart holds a guest cart that waits to merge:** it is not in the order, as it is not in the quote (#131).
- **A product is archived after the order:** the order still shows its name and picture.

## Questions on the ticket, and how they were settled

The ticket asked the owner seven questions.
Two are about the law and about money held from other shoppers, so they were asked on #133 on 2026-12-22, with the recommended option built until the owner answers.
Nobody waits for them.
The other five are delegated choices ([decisions.md](../../platform/decisions.md), "Placing an order (2026-12-22)").

1. **How long does an unpaid online order hold its stock?** 30 minutes, as proposed. Asked.
2. **Order numbers:** `PK2612-00042`, a running number that never starts again. Delegated.
3. **The photo of a past order:** the picture as it was when bought, also after the product is archived. Delegated.
4. **When do ordered lines leave the cart?** When the order is placed, for both ways to pay. Delegated.
5. **The most of one version in one order:** the cart's 10, and its 50 lines. Delegated.
6. **The rate limit:** 10 attempts of one shopper in 15 minutes. Delegated.
7. **A changed price asks the shopper again:** yes, with the new total in words. Asked.

Settled while building it, also delegated:

8. **`price_changed` names no quote:** the page asks for a fresh one.
9. **A second request of a running attempt waits** up to 10 seconds, and then answers with its order.
10. **A cash order's reservation is committed here,** by a listener of `OrderPlaced`, and not in #134: a confirmed order must keep its stock. #134 adds the limits of cash on delivery.
11. **No entry in the history of admin changes:** the shopper placed it, and the order's own history row says so. #146 decides the audit of later moves.

## What later tickets must do

- **#146, the states of an order:** change `status` only from the expected one, in the transaction that adds a row to `order_status_history`, and keep the list of statuses of `orders_status_known` as the transition table has them.
- **#134, cash on delivery:** add its limits as problems of the quote. The commit is built.
- **#135, the confirmation:** a page and an email for `OrderPlaced`, from order's own listener; the order holds everything an email needs, the address and the promised days included.
- **#136, the history of orders:** read `orders.orders` by `user_id` and `placed_at`, which has an index; another shopper's order is 404.
- **#138, paying online:** create the Razorpay order for a `PENDING_PAYMENT` order, with its `total_paise`, and open the payment window after "Place order".
- **E13-05, payments that run out:** cancel and release within the sweeper's 15 minutes of grace.
- **#149, shipping:** `consume` the order's `reservation_id`.
- **#155 and #156, invoices:** print the lines as the order stores them.
- **#162, coupons:** the quote's discount flows into `discount_paise` with nothing else to change.
- **#167, deleting an account:** BUILT (2026-12-27). Orders stay whole for the tax law, with their address. Whether some of it may go is asked on #167. While an account is being deleted, a new order gets 409 `account_being_deleted`.

## What is cut

- **Paying online** (#138): an online order waits as `PENDING_PAYMENT`, and the sweeper frees its stock after 45 minutes until payments exist.
- **The limits of cash on delivery** (#134).
- **The confirmation page and its email** (#135): the checkout says "Thank you" in their place.
- **Every later status** (#146) and the history of orders (#136).
- **Coupons** (#162).

## Open questions for the owner

Asked on #133 on 2026-12-22, and nobody waits:

1. How long an unpaid online order holds its stock (recommended: 30 minutes).
2. Whether a changed price asks the shopper again before ordering (recommended: yes, with both totals in words).
