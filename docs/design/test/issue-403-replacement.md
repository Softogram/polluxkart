# Test plan: E14-11 Returns: a replacement in place of a refund

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-29).**
Ticket: #403 (E14-11).
Design: [../low-level/issue-403-replacement.md](../low-level/issue-403-replacement.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Component test:** a test of one part of a page in a made-up browser (jsdom), with a stand-in for the API.
- **Browser test:** Playwright drives real Chrome and Safari on a phone and a laptop against the whole shop in containers (`make up`).
- **Replacement:** the same item sent again at no charge, in place of a refund, once the return is back and checked.
- **Reservation:** units of stock held for one order, so that nobody else can buy them.
- **Listener:** code that acts on an event after the change that published it is saved, and is tried again until it succeeds.
- **Sweeper:** the job that gives back the units of a reservation whose hold ran out (#124).
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every order of the integration tests is placed as a shopper places one, paid online or in cash, shipped and delivered over HTTP as the admin's page does it, and asked to return over HTTP (`Accepting`, #401).
An admin sends the replacement over HTTP, as the page does, with an admin who has the code (`Replacing`).
A test of many requests at once sends them from a pool of threads behind one gate, in several rounds, as #401's do.
The listeners run after the move is saved, so every check of what follows waits for them.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `TransitionsTest` and `UnfinishedTest` in `api/order/src/test/java/com/polluxkart/order/internal/` | `make ci-heavy` |
| Integration | `ReplacementTest`, `ReplacementFailuresTest` and `ReplacementRacesTest` in `api/app/src/test/java/com/polluxkart/order/internal/`, with the helpers `Replacing` and `ReplacedRows` there | the same |
| Tables | `ReplacementTablesTest` in `api/app/src/test/java/com/polluxkart/order/internal/` | the same |
| Stock | `ReservationsTest` in `api/app/src/test/java/com/polluxkart/inventory/` | the same |
| Shared rules | `OrderMovesTest`, `OrderMoveRulesTest` and `OrderWalk` (every move of the table), `ReturnAcceptTest` (the moves offered), `CashOrderRulesTest` (open cash orders), `LeavingShoppersTest`, `SeenOrderEvents`, and `EmailTemplatesTest` in `api/notification/` | the same |
| Website | `AdminAcceptReturn.replacement.test.tsx` and `page.test.tsx` in `web/src/app/admin/orders/[number]/`, `web/src/app/admin/orders/words.test.ts`, `web/src/lib/orders.test.ts` and `web/src/components/orders/OrderParts.test.tsx` | `pnpm test` in `web/` |
| Browser | `web/e2e/admin-replacement.spec.ts`, and `web/e2e/admin-accept-return.spec.ts` for the buttons beside it | `make ci-heavy` |

## Sending a replacement (integration, `ReplacementTest`)

| Id | Case | Expected |
|---|---|---|
| P1 | A delivered order paid online, every unit back | `REPLACEMENT_DUE`, one move by the admin with its audit entry; the unit back on sale once; one more unit held and then committed; one email; no refund, no credit note, no second invoice; the payment still `CAPTURED` |
| P2 | Two lines, one unit of the second written off with a note | What came back recorded line by line with the note; the units that passed back on sale; the replacement holds every unit of both lines |
| P3 | Every unit written off | Nothing back on sale; the replacement held all the same |
| P4 | In cash, its cash recorded | `REPLACEMENT_DUE`, the payment still `COD_COLLECTED`; nothing owed, nothing paid back |
| P5 | In cash, its cash not recorded | `409 cash_not_recorded`; nothing changed, the units held for it given back; the same key then `409 order_status_changed`; after the cash is recorded, a new key is accepted |
| P6 | Too few free units | `409 replacement_out_of_stock`; nothing changed and nothing held; the return is then accepted with a refund |
| P7 | Any `from` but `RETURN_REQUESTED`; a return declined since the page showed it | `409 illegal_transition` before the order is read; `409 order_status_changed`; nothing held |
| P8 | No status, no units, an unknown status, a note too long, no key, units that do not fit, no such number | `400` with the field, `400 units_back_invalid` or `write_off_note_needed`, `404 order_not_found`; nothing held |
| P9 | A shopper, a stranger, an admin without the code | `403`, `401`, `403` |
| P10 | The same press again; the same key with other units or another note; the key that asked for the return; an accept's key of another order; a new key once the order is replaced | The first answer, nothing more held; `400 move_key_reused` for the others; `409 order_status_changed` for the new key, never `replacement_in_progress`; nothing held |
| P11 | The admin's answer while the return waits, online and in cash with its cash recorded, and once replaced | `allowedMoves` is `RETURNED`, `REPLACEMENT_DUE`, `DELIVERED`; then none, what came back of each line, the same invoice, no credit note, nothing to refund |
| P12 | The shopper's own order once replaced | `REPLACEMENT_DUE` with the move in its history; the invoice number; no credit note |

## When something fails (integration)

Each listener is called on the test's own thread with the order's own event, so that no other listener of the shop takes part.

| Id | Where | Case | Expected |
|---|---|---|---|
| F1 | `ReplacementFailuresTest` | The listener that keeps the units held meets an inventory that fails | The reservation stays held; the next try commits it |
| F2 | `ReplacementFailuresTest` | The listener of the units that came back meets an inventory that fails | Nothing back on sale; the next try puts them back once |
| F3 | `ReplacementFailuresTest` | The email's listener meets a notification service that fails | No email; the next try writes one, and a third writes none |
| F4 | `ReplacementFailuresTest` | Every listener gets the event of a replacement a second time | Nothing more: one commit, one return of units, one email |
| F5 | `ReplacementFailuresTest` | The commit comes after the sweeper gave the units back | The error line `replacement_lost_its_stock` with the order, the reservation and its status; nothing held; no failure that would be tried again for ever |
| F6 | `ReplacementFailuresTest` | The transaction fails at its end, after the move, the record of the check and the replacement were written | Nothing stays, no event, the units given back; the key then `409 order_status_changed`, and a new key is accepted |
| F7 | `ReplacementFailuresTest` | A refused replacement whose units inventory cannot give back at once | Still `409 cash_not_recorded`; the line `replacement_stock_not_given_back`; the reservation `ACTIVE` until the sweeper ends its hold |
| A2 | `LeavingShoppersTest` | The email's listener after the shopper deleted the account, with every other listener that writes to a shopper | No email, and no failure |

## At the same moment (integration, `ReplacementRacesTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | Ten presses with one key at once, several rounds | One move, one replacement, one reservation held; every answer the first one |
| R2 | Ten admins at once, each with their own key | One replacement; nine `409 order_status_changed` or `409 replacement_in_progress`; one reservation held, the others given back |
| R3 | "Send a replacement", "Accept the return" and "Decline the return" at once, six rounds | Exactly one; no refund and no credit note unless the accept won; no units held unless the replacement won |
| R4 | Two orders, and one free unit, three rounds | One replacement; the other `409 replacement_out_of_stock`, holding nothing |
| R5 | One key twice at once with other units | One replacement; the other `400 move_key_reused`; the units of the replacement stay held |

## The tables (integration, `ReplacementTablesTest`)

Each statement is sent as `pk_app`, the login of the running shop, straight to the database, and breaks one rule only.

| Id | Case | Expected |
|---|---|---|
| T1 | A replacement of an order at another status, of another order's move, with the reservation whose parcel left, a second one of an order or of a reservation | Refused, `replacements_as_moved`, `replacements_hold_new_stock`, `replacements_reservation_id_key`, `replacements_pkey` |
| T2 | A move to `REPLACEMENT_DUE` without its replacement, or without its rows of what came back | Refused when the transaction ends, `order_status_history_replacement_held` and `order_status_history_return_checked` |
| T3 | The running shop changes or deletes a replacement | Refused for want of the right |
| T4 | An order in cash at `REPLACEMENT_DUE` without its cash collected, or with its cash owed | Refused, `orders_cash_collected_when_replacing` |
| T5 | The table of moves, and `orders.is_under_way` | The move by an admin with no note required; an order whose replacement is due is under way (#167) |

## The stock and the rules (unit and integration)

| Id | Where | Case | Expected |
|---|---|---|---|
| S1 | `ReservationsTest` | An order whose parcel left reserves again; then a third time, before and after its commit; then one unit back | Held again; `order_holds_stock` while a reservation still holds; the unit back on hand; two reservations of the order |
| U1 | `TransitionsTest` | The drawn table of moves | `RETURN_REQUESTED` to `REPLACEMENT_DUE` by an admin, with no note, and its event `OrderReplacementDue`; nothing leaves `REPLACEMENT_DUE` before #435 |
| U4 | `UnfinishedTest` | An order whose replacement is due | Not delivered, so its shopper keeps the account (#167) |
| M1 | `OrderMovesTest`, `OrderMoveRulesTest` | Every move of every mover, through the shop and straight in the database | 15 moves, the new one among them |
| H4 | `CashOrderRulesTest` | The open cash orders of a shopper, at every status | An order whose replacement is due is not open: its cash was collected, and the replacement brings none to collect |
| X1 | `EmailTemplatesTest` | The email of a replacement | Its subject, that the same item comes at no charge, that nothing is refunded, and the order |

## The website (component, `pnpm test`)

| Id | Where | Case | Expected |
|---|---|---|---|
| W1 | `AdminAcceptReturn.replacement.test.tsx` | The button, and when it shows | A real button while the API offers `REPLACEMENT_DUE`; nothing at any other status or move; never the line about the cash |
| W2 | the same | The dialog | Why the shopper asked, that one more of each line is held, that nothing goes back and no credit note is issued; no amount; empty fields |
| W3 | the same | A field empty or too big; a unit written off without a note | Nothing sent; each field says what is wrong |
| W4 | the same | Confirm | One request to `return-replacement` with the dialog's key, never to `return-accept`; the page reloads; "The return is accepted with a replacement." in the status region, which stays |
| W5 | the same | A second press after no answer; a new dialog after a refusal | The same key, then a new one with empty fields |
| W6 | the same | Each refusal | Its sentence; `replacement_in_progress`, `order_status_changed`, `illegal_transition` and `cash_not_recorded` reload the page |
| W7 | `words.test.ts` | "The return" of an order whose replacement is due | "Accepted with a replacement of the same item at no charge. It is held in stock, and waits to be shipped." |
| W8 | `orders.test.ts`, `OrderParts.test.tsx` | The status for the shopper and its badge | "Replacement coming", the sentence under it, a readable colour; the payment as it was |
| W9 | `page.test.tsx` | The admin's order page while the return waits, and once it is replaced | "Send a replacement" after "Accept the return"; then the badge, "The return", what came back, the invoice alone, nothing owed, and no button but the invoice |

## In a real browser (`admin-replacement.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| B1 | An order paid online, its unit written off with a note | The four buttons; the dialog's words; the status "Replacement coming"; what came back; one more unit held and none back on sale; no refund and no credit note; the email in the local inbox; the shopper's page |
| B2 | An order in cash, first without its cash recorded | No "Send a replacement" before "Record the cash"; then the replacement, the unit back on sale, nothing owed, the email, and the shopper's page "Paid in cash on delivery." |
| B3 | Another tab accepted the return with a refund | "Somebody changed this order since you looked."; the page shows it returned; nothing held |
| B4 | Too few free units | "The shop has too few in stock to send a replacement now. The shopper can have a refund instead."; nothing held; the refund then accepted |

Each page passes `look()`: no problem of axe, no line in the console, no text below the contrast floor, nothing too wide.

## Seen failing

Every new test class ran alone first and passed, and then every older class that the change touches.
The whole website suite passed, 2,590 tests.
The API's first group and the website's run began with a run without a mistake, and nothing failed in it.
Then 52 planted mistakes, one at a time in a throw-away copy of the branch: 35 in the API and 17 in the website.
A planted mistake is a small wrong change made on purpose, to see that a test notices it.

- **48 made a test fail at once.** Among them: any status replaced, a new key of stock for each press (R1 and R5), too few in stock told as a move, a refused key's press going on, a repeat with other units answered, the cash not checked, no replacement or no record of what came back, the units of a refused press kept, the winner's units given back (R5), a failed release answered as its own failure, no warning line, the replacement's units released instead of committed, no restock, no email or a new key for each email, an email to a shopper who left, the replacement offered in cash before its cash, the move with a note or by a shopper, every rule of the tables but one, a consumed or a committed reservation in inventory's rule of one holding reservation, each sentence of the email, and in the website the button, the dialog's words and title, the address, the key, the news, the reload after `replacement_in_progress`, each word of the status and the badge, and the sentence of `replacement_out_of_stock`.
- **1 failed after a closer test of the API:** a new key pressed after the order was replaced told that a replacement is still being accepted; P10 now presses a new key afterwards.
- **2 failed after closer tests of the website:** "Send a replacement" left out of the order's page, which `page.test.tsx` W9 now lists among the buttons; and the audit log's word for the new status left out, which the type check now refuses, because the list of words names every status of an order.
- **1 cannot be noticed until #435:** the rule `replacements_as_moved` without its check that the order is at `REPLACEMENT_DUE`.
  It also checks that the move is the order's own move to `REPLACEMENT_DUE`, and that move puts the order there, and nothing leaves `REPLACEMENT_DUE` yet.
  Once #435 adds a move out of it, a transaction could write the move there, the next move, and only then the replacement: #435's table test is to show that this is refused.

The browser tests run on GitHub with the heavy checks.
They were not tried on this laptop's own shop first, to keep the laptop cool after the owner said on 2026-12-29 that it was heating.
