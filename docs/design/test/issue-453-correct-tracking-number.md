# Test plan: E14-15 Correct a mistyped tracking number

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2027-01-02), every row passed.**
Ticket: #453 (E14-15).
Design: [../low-level/issue-453-correct-tracking-number.md](../low-level/issue-453-correct-tracking-number.md)

## Words used below

- **On its way:** a parcel that left and was neither delivered nor came back: the sale's while the order is `SHIPPED`, the replacement's while it is `REPLACEMENT_SHIPPED`.
- **Correction:** one change of a parcel's tracking number, from the number the page showed to the right one.
- **Outbox:** the table of emails to send, one row for each key.
- **`pk_app`:** the database login of the running shop. **`pk_migrator`:** the login that owns the tables, which only migrations use.
- **Listener:** code that runs after an event was saved, and runs again until it succeeds.

## Where the tests are

- `api/app/src/test/java/com/polluxkart/order/internal/`: the integration tests, with the whole shop and a real database (Testcontainers), through the admin's addresses.
  The orders are placed through the checkout and shipped by the admin's addresses, with couriers that an admin added.
- `api/app/src/test/java/com/polluxkart/shipping/ShipmentsTest.java`: the shipping service's side, through its interface as the order service calls it.
- `api/order/src/test/`: the unit tests.
- `api/notification/src/test/`: the email's example, in every template test that exists.
- `web/src/`: the component tests of the window, the page and the words (Vitest).
- `web/e2e/admin-correct-tracking.spec.ts`: the browser test of the whole shop.
  It runs on GitHub only, as every browser test of the whole shop does.

## The acceptance criteria of the ticket

| Criterion | Tests |
|---|---|
| While a parcel is on its way, an admin corrects its number, and the page shows the right number and link at once | C1, C2, R1, W2, B1 |
| The shopper gets one email with the right link, also when the admin presses twice | C3, C4, C5, F1, F3, U3, B1 |
| The history of changes and "What happened" keep both numbers, with who and when | C6, W5, W6, B1 |
| A delivered parcel offers no correction, and the API refuses one | C7, C8, R3, W1 |

## Correcting the sale's parcel (`TrackingCorrectionTest`)

- **C1:** a shipped order, corrected from its number to another one typed with spaces at the ends: the answer is `200` with the order's number, `parcel` `SALE`, the moment, and the parcel with the tidy right number and its link.
  The admin's answer of the order, read after, shows the same parcel, and `trackingCorrections` holds one entry with both numbers, the admin's id and the moment.
  One row of `orders.tracking_corrections` and one of `shipping.tracking_corrections`, read back from the tables; the parcel's row in `shipping.shipments` keeps its first number.
- **C2:** the shopper's page of the order, and the shopper's copy of their data, show the right number and link.
- **C3:** the outbox holds one email with the key of the correction: its subject names the right tracking number, it names the courier and the right number, links to the right page, and never holds the wrong number.
- **C4:** the same window pressed twice, one after the other and eight times at once with its key: one row, one audit entry, one email, and every answer the same.
- **C5:** a second window with another key and the same right number finds it done: it answers with the first correction, and nothing more is written or sent.
- **C6:** the history of changes holds one entry, `ORDER_TRACKING_CORRECTED`, the order's number as its subject, the admin, and `TRACKING_NUMBER` from the wrong number to the right one.
- **C7:** an order that was delivered, one whose parcel came back, one packed and one confirmed: `from` as the page showed it gives `409 tracking_not_correctable`, and nothing is written.
- **C8:** a shipped order marked delivered after the page was read: `409 order_status_changed`, and nothing is written.
- **C9:** a correction of the correction, from the right number to a third: two rows, positions 1 and 2, two emails, the second with the third number, and the page shows the third.
- **C10:** two admins with two right numbers at once: one is written, and the other hears `409 tracking_number_changed`.
- **C11:** the key of one correction sent with another number, or for another order: `400 correction_key_reused`, and nothing is written.
- **C12:** refusals before anything is read: the same number as `was`, with or without spaces, is `400 tracking_number_unchanged`; an empty number, one of 41 signs and one of only spaces are `400`; an order that does not exist is `404 order_not_found`; a shopper is `403`, and a visitor `401`.
- **C13:** a courier hidden after the parcel left: the correction is allowed, and the parcel keeps its courier.
- **C14:** a parcel whose courier has no tracking page: the answer and the email have the number and no link.

## Correcting the replacement's parcel (`TrackingCorrectionTest`)

- **R1:** the replacement of a returned order on its way: `from` `REPLACEMENT_SHIPPED` corrects its parcel, and only its parcel.
  The sale's parcel keeps its number, and the email says "your replacement".
- **R2:** the ship press of the replacement, sent again with its key after the correction, still answers with the same parcel: the shipment keeps the number that it left with.
  The same for the sale's ship press.
- **R3:** once the replacement was delivered, `from` `REPLACED` is `409 tracking_not_correctable`.

## Failures (`TrackingCorrectionFailuresTest`)

- **F1:** shipping fails at the press, after the correction was written: the admin's action fails, the correction stays, and the listener brings shipping up to date and sends one email.
  The same window then answers with the correction, and nothing more is written.
- **F2:** an account deleted after the correction: the listener sends no email.
  It is in `LeavingShoppersTest`, whose test A2 calls every listener of an email with an order whose shopper left.
- **F3:** a listener of an older correction that runs after a newer one was written sends no email; the newer one sends one with the newest number.
  Each tells shipping of every correction of the parcel, in order.
- **F4:** shipping fails at the press, and no email goes out, as for a shopper who deleted the account: the listener of shipping alone brings the parcel up to date, and sends nothing.

## The rules of the tables (`TrackingCorrectionTablesTest`)

Each statement is sent straight to the database as `pk_app`, and breaks one rule only.

- **T1:** a correction of the sale's parcel of an order that is not `SHIPPED`, and one of the replacement's of an order that is not `REPLACEMENT_SHIPPED`, are refused (`tracking_corrections_of_parcels_on_their_way`).
- **T2:** a first correction that does not start from the ship request's number, and a second that does not start from the first's right number, are refused (`tracking_corrections_chain`).
- **T3:** the same number before and after, an empty number, one of 41 signs, one with spaces at its ends and one with two spaces inside are refused; so are a parcel that is neither `SALE` nor `REPLACEMENT`, and a position below 1.
- **T4:** two corrections of one parcel with one position, and two with one key, are refused.
- **T5:** `pk_app` cannot change or delete a row of either table.
- **T6:** in shipping, a first correction that does not start from the parcel's number, and a next that does not start from the one before, are refused (`tracking_corrections_chain`), with the same rules of numbers, positions and keys; `pk_app` cannot change or delete a row (`ShipmentsTest`).

## The shipping service (`ShipmentsTest`)

- **K1:** a correction is recorded once for its key, and the parcel is shown with its newest number and link in every answer, while its row keeps the number that it left with: its ship key sent again still finds the same parcel.
  A repeat of an older correction changes nothing.
- **K2:** a key sent again with other details, a position that another key took, and a parcel of another order are mistakes of the caller, and change nothing.
  A parcel delivered since still takes a correction that the order service decided before.

## Unit tests

- **U1:** which parcel a status names: `SHIPPED` the sale's, `REPLACEMENT_SHIPPED` the replacement's, every other status none (`OrderParcelTest`).
- **U2:** `TrackingNumber` tidies a typed number as before (`TrackingNumberTest`, which exists).
- **U3:** the email record refuses a link that does not begin with `https://`, and its example renders in HTML and in text, in every template test (`EmailTemplatesTest`, `ContractSamples`).

## The website (Vitest)

- **W1:** "Correct the tracking number" shows in "The parcel" only when `correctableParcel` is `SALE`, and in "The replacement" only when it is `REPLACEMENT`; never on the shopper's page (`page.test.tsx`, `OrderParts.test.tsx`).
- **W2:** the window names the courier and the number now, asks for the right number, sends `from`, `was` and the typed number with one key for each window, and after the answer says that the shopper gets an email and loads the page again (`AdminCorrectTracking.test.tsx`).
- **W3:** `tracking_number_unchanged` and `tracking_number_invalid` stand under the field and keep the window open; `tracking_number_changed`, `order_status_changed` and `tracking_not_correctable` close it and load the page again (`AdminCorrectTracking.test.tsx`, `explain.test.ts`).
- **W4:** an empty field is refused in the window, with nothing sent; a new window starts empty.
- **W5:** "What happened" lists each correction among the moves by time, with both numbers, the admin's name and the moment, and the replacement's with its own words (`page.test.tsx`).
- **W6:** the history of changes names the action and the field, and shows "from AWB 123 to AWB 124" (`words.test.ts`).

## The whole shop (`admin-correct-tracking.spec.ts`)

- **B1:** an admin ships an order with a wrong number, corrects it in the window, and the page shows the right number and link and the correction in "What happened"; the fake inbox holds one email with the right link; the history of changes shows both numbers.
  On a phone the window and the box fit without a scroll to the side.

## Seen failing

Every new test class ran alone first and passed, and then every older class that the change touches: `LeavingShoppersTest`, `ShipmentsTest`, `AdminOrdersTest`, `EmailTemplatesTest`, the contracts and boundaries of the services, and `WhoMayCallWhatTest`.
Then 69 planted mistakes, one at a time in a throw-away copy of the branch: 40 in the API and 29 in the website.
A planted mistake is a small wrong change made on purpose, to see that a test notices it.
Each group began with a run without a mistake, and nothing failed in it.

- **The first test run found one mistake of a test:** C10 placed three orders in cash for one shopper, and the third was refused, because one shopper may have only so many open orders in cash. Each round has a shopper of its own now.
- **Two table rules met the trigger first:** a trigger runs before the table's own checks, so a position below 1, and a parcel word that is neither `SALE` nor `REPLACEMENT`, are refused by the trigger's chain or parcel rule. T3 and T6 say which rule refuses each.
- **The shipping listener alone was never tested:** the email's listener tells shipping too, so the listener of shipping only matters when no email goes. F4 was written before the mistakes were planted, and notices it.
- **67 made a test fail at once.** Among them: a delivered or replaced parcel on its way, the number not tidied, the same number passing, a key with other numbers or no look for the key, no check of the status, a second window refused, the number now taken from the ship request, every correction the first, the history with another action or the numbers the wrong way, no event, shipping told only the first correction, the replacement told with the sale's key or started from the sale's number, an older correction's email sent, one email for each order, the replacement's words wrong either way, a deleted account emailed, the listener of shipping doing nothing, shipping taking a key with other details or writing a repeat again, the oldest correction shown, no corrections read by the admin, the replacement never correctable, every rule of both new tables, and the email without its button or link or with any link; in the website each word, field, key, refusal, reload, box, button and line of "What happened", and the history's group and link.
- **1 failed after a closer test:** a sale shipped without a parcel was offered a correction, which would be written and then find no parcel in shipping. The real shop never has such an order, but the test walk does: D5 of `AdminOrdersTest` checks now that it offers none.
- **1 could not fail:** a key kept after a refusal, because every window makes a new key. The line was dead, and is gone.

## Seen in a real browser

The shop ran in containers on the laptop, from this branch, with an empty database.
Photos on a laptop and a phone showed the box "The parcel" with its button, the window empty and filled, and the box and "What happened" after the correction.
A number of 40 signs without a space breaks inside the box, the window and "What happened" on a phone, and no page is wider than the screen.
The window's confirm button is red, as in every window of the order's page, which share one dialog.

B1 then ran on the phone, the iPhone and the laptop, one after the other.
Its first run failed on all three at one line of the test itself: the inbox's helper `pageIn` expects an email with one link, and this one has two, the courier's page and the order's page.
Everything before that line had passed: the page, the right number and link at once, "What happened", and the email with the right link and without the wrong number.
The test reads the order's link in the text now, and the second run passed on all three.

The full light check then found two older website tests out of date: the order of `tests/addresses.test.ts` had no `trackingCorrections`, and the history page's test counted three actions of the group "Orders".
Both are brought up to date.

The first heavy run on GitHub then failed four older browser tests on all three devices: `admin-ship.spec.ts`, `admin-deliver.spec.ts`, `admin-send-back.spec.ts` and `admin-ship-replacement.spec.ts`.
Each lists every button of the order's page while a parcel is on its way, and the new button "Correct the tracking number" stood at the end of each list.
Everything else in them had passed up to that line, and 425 other browser tests passed.
The five lists taken while a parcel is on its way name the new button now.

## Not covered, and why

- Correcting the courier, a delivered parcel, or several orders at once: cut by the ticket.
- The courier's own page: the shop only makes the link.
