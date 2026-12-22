# Test plan: E12-04 Placing an order

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-22), every row passed.**
Ticket: #133 (E12-04).
Design: [../low-level/issue-133-order-placement.md](../low-level/issue-133-order-placement.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with the stand-in for the API (`standInApi()`) in place of the real one.
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **Start gate:** a latch that holds every thread of a race until all are ready, and then lets them go at once, so that they really meet.
- **Round:** one run of a race with fresh stock. A race runs several, because one burst can pass by luck.
- **Test double:** a stand-in for one part of the program that a test puts in its place, here to make one step fail on purpose.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every amount is compared as a whole number of paise, exactly.
Every test makes its own shoppers, products, stock, pincodes and delivery area, as #131's tests do, and puts the areas back as a new shop has them.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `api/order/src/test/java/com/polluxkart/order/internal/NewOrderTest.java`, `PlaceOrderTest.java`, `OrderNumberTest.java` | `./mvnw -B test -pl order -am` in `api/` |
| Integration | `api/app/src/test/java/com/polluxkart/order/PlaceOrderTest.java`, `PlacementRacesTest.java`, `PlacementFailuresTest.java`, `OrderRulesTest.java`, `DataExportTest` and the sweep of `WhoMayCallWhatTest` | `./mvnw -B test -pl app -am` |
| Component | `web/src/app/(shop)/(store)/checkout/Checkout.test.tsx`, `web/src/lib/checkout.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/checkout.spec.ts` | `make ci-e2e` |

`make ci` runs them all.

## What an order keeps (unit)

| Id | Case | Expected |
|---|---|---|
| N1 | The worked example of #131: two phones at ₹29,999 (18%) and a cover at ₹29,999 (5%), inside Uttar Pradesh | Each line keeps name, brand, slug, choices, picture, HSN code, rate, MRP, price, quantity, amount, discount, taxable value and the three taxes as the quote has them; the order keeps the sums, the fee with its taxes, supply, place of supply, the shop's state, the address, the district and the days |
| N2 | The same to Karnataka | IGST only, on every line and in the sums |
| N3 | A quote that cannot be placed, or with a line not on sale | Refused before anything is made |
| N4 | The fingerprint | The same for the same address, way to pay and total; different when any one of them differs |
| N5 | Order numbers | `PK` and the year and month in India's time: 31 December 18:29 UTC is still December, 18:30 is already January; five digits at least, more when the counter is bigger |

## Over HTTP (`PlaceOrderTest`)

| Id | Case | Expected |
|---|---|---|
| H1 | A shopper with two phones and a cover places the order online | 201 with the number, `PENDING_PAYMENT`, `ONLINE`, the total and the time; one order, two lines, one history row, one `OrderPlaced`, one active reservation of 30 minutes with the order's id; stock held 2 and 1; the ordered lines left the cart, read back from the tables |
| H2 | The same with cash on delivery where the area offers it | `CONFIRMED`, `COD_PENDING`, and the reservation `COMMITTED` once the listener ran |
| H3 | The same request again with the same key, one after the other | The same answer byte for byte; still one order, one reservation, the stock held once |
| H4 | The same key with another total, another address, or the other way to pay | 400 `order_key_reused`, and nothing changes |
| H5 | No key, a key that is no UUID | 400 `validation_failed`, nothing written |
| H6 | `expectedTotalPaise` one paisa more, one paisa less, missing | 409 `price_changed`, 409 `price_changed`, 400 `validation_failed`; nothing reserved, two attempts `STOPPED` and none for the third, the cart as it was |
| H7 | An admin changes the price between the quote and the press; then the delivery fee | 409 `price_changed` both times, and the press with the new total places the order |
| H8 | A quote with a problem: a line out of stock, an area not delivered to, cash where it is not offered, an empty cart | 409 `order_not_ready`; nothing written but four attempts `STOPPED` |
| H9 | Another shopper's address id, and an id that does not exist | The same 404 `delivery_address_not_found`, byte for byte but the request id; nothing written but the asker's own attempts `STOPPED`; none of the other's data in it |
| H10 | A stranger, and a request without the CSRF token | 401 and 403, nothing written |
| H11 | Ten attempts with new keys, then the eleventh; then a repeat of an earlier key | Ten answered, the eleventh 429 with `Retry-After` and no attempt written; the repeat still answers with its order |
| H12 | After the order: the product is renamed, its price changed, a new picture made first, then it is archived; the address is changed and deleted | Every column of the order and its lines is as it was, and the shopper's copy of their data shows the order as it was |
| H13 | A repeat of a placed order after its price changed | The order, not `price_changed` |
| H14 | A refusal for stock, then the same key once units arrive | 409 `not_enough_stock`, then 201 with a new order |
| H15 | The quote sees the units, and another hold takes them before inventory decides (the row held from the test, #126's way) | 409 `not_enough_stock`; no order, the attempt `STOPPED`, nothing held for it |

## Races (`PlacementRacesTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | 50 shoppers with one unit each in their cart, at once behind a start gate, for the last 5 units, 3 rounds | 5 orders of 201 in every round, 45 answers 409 `not_enough_stock` or `order_not_ready`, held equals on hand, held equals the units of the live reservations, no order without its reservation |
| R2 | One shopper sends one attempt 10 times at once, 5 rounds | 10 answers 201 with the same number, one order, one live reservation, stock held once |
| R3 | One buyer for one unit, the partner of R1 | 201, and the unit held |
| R4 | After a refusal (`price_changed`, then the price back as it was), one shopper sends the same attempt 10 times at once, 3 rounds | 10 answers 201 with the same number: the row of the attempt is held while one new run starts, so one order and one unit held |

## A crash between services (`PlacementFailuresTest`, with test doubles)

A test double of the order's book (`BreakableOrderBook`, next to the real one in the test folder) can make the save fail, and one of `InventoryApi` can make a reservation or a release fail after the real one.
Each pair of steps is made to succeed and then fail at the next one.
The sweeper runs with a clock moved past the hold and the grace (`Sweeper.runLater`), because the shop's own login may not change the times of a reservation.

| Id | Case | Expected |
|---|---|---|
| C1 | The reservation is made, and the save fails | 503 `service_unavailable` with Problem Details; the reservation `RELEASED`, held back to before; no order, no line, no `OrderPlaced`; the attempt `STOPPED` |
| C2 | C1, then the same key once the save works again | 201; one order, one live reservation, of a new run |
| C3 | The save fails, and the release fails too | 503; the reservation stays `ACTIVE`; after the hold and the grace, the sweeper releases it, and held is back to before |
| C4 | The reservation is made, and its answer is lost (the double throws after the real call) | 503; no order; after the sweeper the stock is back; the same key then places one order |
| C5 | A run that died after its reservation (an attempt `PLACING` from 2 minutes ago, made by the test) | The repeat takes it over, finds the same reservation, and saves one order with it |
| C6 | A run that is still at work (an attempt `PLACING` from now, never ended) | The repeat waits, and answers 409 `order_being_placed` after 10 seconds, with nothing written |
| C7 | The save of a run fails, and before the run stops, a repeat takes it over and saves the order (a test double of the attempts starts it right before the stop) | The stop comes second and gives back nothing: one order, its reservation `ACTIVE`, the stock held once, and both requests answer with that order |

## The rules of the tables (`OrderRulesTest`)

Each statement is sent as `pk_app` straight to the database, breaking one rule only.

| Id | Case | Expected |
|---|---|---|
| T1 | An order whose total is not goods less discount plus fee; whose taxable value and taxes are not its total; whose fee's parts are not its fee; with IGST and CGST together; a supply that does not fit its taxes | Refused by the named rule |
| T2 | A line whose amount is not price times quantity; price above MRP; discount above amount; parts not the net; IGST with CGST; a quantity of 0 or 11 | Refused by the named rule |
| T3 | An order without lines; an order whose lines' sums differ from its own by one paisa; a line added later to an order that is saved | Refused by `orders_add_up` at commit |
| T4 | A changed amount, a changed line, a deleted order, a deleted line, a changed history row | Refused for want of the right |
| T5 | A placed attempt changed, as the table's owner | Refused by `attempts_placed_stays` |
| T6 | An unknown status, an unknown way to pay, a number in another form | Refused by the named rule |

## The page (component tests)

| Id | Case | Expected |
|---|---|---|
| W1 | "Place order" with a quote without problems | Sends the address, the way to pay and the quote's total, with one key; shows "Thank you" with the number and the total |
| W2 | A quote with a problem, a quote on its way, and an order on its way | The button says that it cannot be pressed (`aria-disabled`), keeps the focus, and a press sends nothing |
| W3 | A failure, then "Try again" | The same key twice |
| W4 | `price_changed`, then the fresh quote, then the press | A fresh quote is asked; the sentence names both totals; the next press sends the new total with a new key |
| W5 | Another address or way to pay after a failure | A new key |
| W6 | `not_enough_stock`, `order_not_ready`, `order_being_placed` | Their sentences, and a fresh quote for the first two |
| W7 | Cash on delivery placed | "You pay ₹X in cash when the parcel comes." |
| W8 | Every new code | Has a sentence in `explain.ts` |
| W9 | A failure, then "Try again" with the Enter key, which ends in a refusal | The focus goes to "Try again", then back to "Place order"; after a changed price it stays on "Place order"; the thank-you's title takes it |

## In real browsers (`checkout.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| B1 | A shopper puts a product on sale into the cart, adds an address, presses "Place order" | "Thank you" with a number `PK....-.....`, the cart is empty, `look()` passes on the phone, the iPhone and the laptop |
| B2 | An admin changes the price while the checkout is open, then the shopper presses | The sentence with both totals; the focus is still on "Place order"; the second press places the order at the new total, and the thank-you's title has the focus |

B1 and B2 are one test, at the end of the checkout's test of #131 and #132, with the keyboard alone.
The browser writes the refusal of B2 into its console as a 409, which that test allows (`expectedErrors`).

## What the user gets when something fails

Every refusal is a Problem Details answer with its own code, and the page has a sentence for each.
No failure of a step after the reservation answers 500, and none leaves stock held for longer than the hold and the grace.

## The reachability check

Each new row is caused by a real request in H1 and H2 and read back from its table: the attempt, the order, its lines, its history, the event, the reservation and the cart.

## Not covered, and why

- **Paying online:** nothing to pay with until #138.
- **A machine that dies in the middle of a request:** C4 and C5 make the same state with test doubles and rows of their own, which is what a crash leaves.

## Seen failing

Planted mistakes, one after another, each run against the unit tests and the integration tests of this plan (`build/m133.py` and `build/w133.py` in the private notes).
The run without a mistake passed first.

- **The API: 32 mistakes, all noticed.**
  Among them: the body of a key not compared, the fingerprint without the total, a placed attempt placed again, no lock on the attempt, a save that ends any run, no limit or one that counts every request, the total not compared, a quote with problems that goes on, too few left placed anyway, a failed save that gives nothing back, a stop that comes second and gives the stock back too, a refusal that leaves the run placing, a dead run never taken over, a run at work taken over, a run taken over that holds anew, cash orders left waiting for payment, the fee left out of the total, a line without its picture or with the wrong name, the number in UTC or with four digits, a cash order not committed, ordered lines left in the cart, the rules of the tables taken out one by one, and orders left out of the shopper's copy.
- **Two were missed at first,** and each got a test: no lock on the attempt (R4, ten repeats at once after a refusal) and lines not checked with their order (T3, a line added to a saved order).
  A stop that comes second giving the stock back had no test either before C7 was written for it.
- **The run without a mistake failed at first:** R1 counted every order in the database without its stock, and the crash tests run the sweeper with a clock moved 46 minutes ahead, which rightly frees the stock of every unpaid order before it. R1 counts only its own version's orders now.
- **The page: 27 mistakes, all noticed,** such as a new key for every press, one key for ever, the attempt without the total or the address, no key sent, the goods sent as the total, the way to pay not sent, the button on while a quote is on its way or lists a problem, no fresh quote after a refusal or one after any refusal, the old total twice in the sentence, refusals without their sentence, a failure without "Try again", the thank-you without its number, cash waiting for its payment, the header's cart left as it was, a choice that keeps the old refusal, a changed price in general words, a press that sends while a quote is on its way, with a problem or twice, a disabled button, the focus left where it fell, and a thank-you that does not take the focus.
- **In real browsers** the test of B1 and B2 did every step on the phone, the iPhone and the laptop, and then failed on the console's line for the 409 of B2, which it now allows.
- **The full check found a real fault for keyboard users.**
  The button was disabled while the fresh quote came, which dropped the focus, and Tab went on through the footer.
  With the many categories that the other tests make, the footer had 70 links, and 40 presses of Tab never came back to the button.
  The button now says that it cannot be pressed instead (W2, W9 and B2 check the focus), and the three focus mistakes above are noticed.
