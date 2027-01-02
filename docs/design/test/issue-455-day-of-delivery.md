# Test plan: E14-17 The day of delivery, typed by the admin

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2027-01-02), every row passed.**
Ticket: #455 (E14-17).
Design: [../low-level/issue-455-day-of-delivery.md](../low-level/issue-455-day-of-delivery.md)

## Words used below

- **Day of India:** a calendar day in Indian Standard Time, five and a half hours ahead of UTC, so from 18:30 UTC it is already the next day.
- **Day of delivery:** the day that the admin gives, on which the courier handed the parcel over.
- **Moment of the press:** the shop's clock when the admin pressed, the `at` of the move.
- **Day it left:** the day of India of the move into `SHIPPED`, or `REPLACEMENT_SHIPPED` for a replacement.
- **`pk_app`:** the database login of the running shop, which may add rows to the history but never change one.
- **Moved clock:** a test that builds the shop's parts with a clock set later than now, as a shop that runs then would be.
  The history cannot be written in the past, because `pk_app` may not change its rows, so the tests move the present forward instead.

## Where the tests are

- `api/order/src/test/`: the unit tests of the days, the move and the window.
- `api/notification/src/test/`: the two emails' examples, in the template tests that exist.
- `api/app/src/test/java/com/polluxkart/order/internal/`: the integration tests, with the whole shop and a real database (Testcontainers), through the admin's addresses.
  The orders are placed through the checkout and shipped by the admin's addresses.
- `web/src/`: the component tests of both windows, both pages of an order and the words of the history of changes (Vitest).
- `web/e2e/admin-deliver.spec.ts` and `web/e2e/admin-ship-replacement.spec.ts`: the browser tests of the whole shop.
  They run on GitHub only, as every browser test of the whole shop does.

## The acceptance criteria of the ticket

| Criterion | Tests |
|---|---|
| An admin marks an order delivered on an earlier day, and the last day of a return is 7 days after that day, in India | D1, D4, U1, U2, W2, B1 |
| A day before shipping, or after today, is refused with a sentence that says why | D3, D6, T2, T3, U2, U3, W3, W4, B1 |
| The history keeps the day given and the moment of the press | D1, T1, H1, H2, A1 |
| The same field in "Mark the replacement as delivered" | R1, T3, W5, B2 |
| The order's page, the shopper's page and the email say the day given | D1, R1, E1, E2, H1, H2, B1, B2 |

## Unit tests

- **U1 (`DeliveryDaysTest`):** the day of India of a moment: 18:29 UTC is still that day and 18:30 UTC is the next one, also over the end of a year; the earliest and the latest day each come from their own moment.
- **U2 (`DeliveryDaysTest`):** a day before the day it left is `delivered_before_shipping`, a day after today `delivered_in_the_future`, and every day from the first to the last, both in, is taken; a parcel that left today may be delivered only today.
- **U3 (`DeliveryDaysTest`):** both refusals are a wrong field of the request, `400`, each with its own code and sentence.
- **U4 (`MoveTest`):** a move that delivers the sale or the replacement carries its day, and a delivery without a day, or any other move with one, is refused when the move is built.
- **U5 (`TransitionsTest`):** exactly the two moves that deliver give the day to their event, `OrderDelivered` and `OrderReplaced`, beside the moment.
- **U6 (`ReturnWindowTest`):** the window counts days of the calendar from the day given, over the end of a year and of February, and closes at the first moment of the eighth day in India.

## The emails (`EmailTemplatesTest`)

- **E1:** "Your order .. was delivered on 27 December 2026.", with the day given and no time, in the text and in the HTML.
- **E2:** "The replacement for your order .. was delivered on 29 December 2026.", the same.

## The day of a delivery (`DeliveryDayTest`)

- **D1:** an order shipped, and marked delivered three days later on the day after it left.
  The answer has the moment of the press and the day given; the history's row keeps both.
  The last day of a return is 7 days after the day given, not after the press, in the admin's answer and on the shopper's page.
  The email says the day given; the parcel keeps the moment of the press; the audit entry holds `ORDER_STATUS` and `ORDER_DELIVERED_ON`; both histories and the shopper's copy of their data name the day.
- **D2:** while the order is shipped, the admin's answer offers `deliveryDays` from the day it left to today, and its latest day is taken.
  Before it left, and once delivered, it offers none.
- **D3:** a day before it left, and a day after today, are refused with their codes and sentences, and change nothing; the same key then delivers on a right day.
- **D4:** a press a minute after midnight in India, 18:31 UTC of the day before: that new day is taken, and the next one is in the future.
- **D5:** the same press again with the same day gets the first answer, also a day later, after midnight; the same key with another day is `400 move_key_reused`, even for a right day.
- **D6:** an order placed today and shipped two days later, by the shop's action of shipping with its clock moved forward, is delivered a day after that.
  The admin's answer then offers the days from the day it left to that day, not from the day it was placed; the day after it was placed is refused, and the day it left is taken.

## The field of the request (`DeliveredTest`)

- **F1:** no `deliveredOn`, a day that does not exist (`2027-02-30`), a word (`today`) and a full moment are each `400`, the answer without a day names `deliveredOn`, and nothing changes.
  The full moment is the case that the first run found taken: the JSON reader cut it to its day in UTC.

## The rules of the table (`DeliveryDayTablesTest`)

These write rows by hand as `pk_app`, past the code, to show that the database keeps each rule itself.

- **T1:** a delivery of the sale and of the replacement without a day, and a move to `SHIPPED` or a declined return with one, are refused; nothing moves.
- **T2:** a parcel that left half an hour after midnight in India and a press a quarter of an hour later, both still the day before in UTC: the day before is refused, although it is the day in UTC that the parcel left; the next day is refused; the day itself is taken, although in UTC it is after the press.
- **T3:** a replacement counts from the day the replacement left: a day after the sale left and before the replacement did is refused.

## The replacement (`ReplacementDeliveryTest`)

- **R1:** the admin's answer offers the days from the day the replacement left to today; a day before it left, or after today, is refused and changes nothing.
  Given three days after it left, the day stands in the history, the answer and the email; the replacement's parcel keeps the moment of the press; the replaced order has no return window.

## The rows of older plans that changed

- `DeliveredTest` D1 and D10 of #150: the answer, the history and the email carry the day; D5 of #150 holds F1.
- `ReturnsTest` R7, R12 and R15 of #151: each delivers today and moves the shop's clock forward, instead of delivering in the past.
- `ReplacementDeliveryTest` D1 of #435 and `EmailTemplatesTest` E2 of #435: the day given.
- `AdminOrdersTest`, `OrderHistoryTest` and `DataExportTest`: the new fields `deliveryDays` and `deliveredOn` in the answers and the copy.
- Every test helper that writes a delivery by hand gives it a day, today in India.

## The website (Vitest)

- **W1:** the window of "Mark as delivered" has a date field "Delivered on", required, today first, with the days offered as its smallest and largest, and a hint joined to it.
- **W2:** an earlier day that the admin gives is the day sent, with the status; the field offers today again each time the window opens, without the sentence of the window before.
- **W3:** an empty field, a day before it left and a day to come are each said under the field, the field is marked wrong, and nothing goes; a right day then clears it and goes.
  The same check, alone: both ends taken, without days only an empty field stopped.
- **W4:** `delivered_before_shipping` and `delivered_in_the_future` from the API are said under the field, the window stays, and the same key goes again with another day.
- **W5:** the window of the replacement has the same field from the day the replacement left, a hint without returns, refuses a day before it left, and sends the day given.
- **H1:** the admin's "What happened" shows "Reached the shopper on 23 December 2026, as the courier said." under a delivery pressed on 25 December, and on no other step.
- **H2:** the shopper's "What happened" says "Delivered on 26 December 2026" for a delivery recorded on the 28th, and "Replaced on" with the day for the replacement.
- **A1:** the history of changes writes `ORDER_DELIVERED_ON` as "Delivered on" and the day, alone, without a "from".

## The whole shop (browser)

- **B1 (`admin-deliver.spec.ts`):** the window offers today, from the day it left; a day to come is refused under the field; today delivers.
  "What happened" says the day; the email says "was delivered on" the day; the shopper's page says "Delivered on" the day.
- **B2 (`admin-ship-replacement.spec.ts`):** the replacement's window offers today, and its email says the day.
- Each other browser test that delivers an order through the API sends today in India as its day.

## Seen failing

Every new test ran alone first and passed, and then every older test class and test file that reads a delivery.
Then planted mistakes, one at a time in a throw-away copy of the branch.
A planted mistake is a small wrong change made on purpose, to see that a test notices it.
Each group of runs began with a copy without a mistake, and nothing failed in it.

**In the API, 47 planted mistakes, in four groups.**

- **The rule, 19:** the day of UTC instead of India, each end of the days let through or refused, the two refusals swapped, the move that checks no day, a repeat with another day taken as the same move, the audit entry, the event and the history without the day or with the day of the press, a declined return that may carry a day or counts as a delivery, a replacement that delivers nothing, a window of six days, and a window that counts from the press.
- **The answers, 14:** the days offered whatever the status, or of long ago, a full moment taken as a day, the day left out, the answer without its day, the admin's and the shopper's steps and histories without it, and the shopper's copy of their data without it.
- **The emails, 7:** the day written short, either email with the day of the press, and each text and HTML template without its day.
- **The database, 7:** a day on any move, tomorrow, the today of UTC, a day before it left, the day it left of UTC, a replacement counted from the sale, and a replacement's day not checked.

42 made a test fail at once.
Four did not, through three gaps, and each now fails a test that was added or made stronger for it:

- The days that start from the order's confirming, in the move and in the admin's answer: every test shipped its order on the day it was placed, so both days were one. D6 ships two days later.
- The latest day offered that is the day it left, not today: D2 reads on the day it left. D6 reads a day later.
- The shopper's copy of their data without the day: D1 read the order service's copy, not the file that the shopper gets. It reads the file now.

**One could not fail:** the days that start from the oldest move into the status instead of the newest.
An order enters SHIPPED and REPLACEMENT_SHIPPED once at most: after SHIPPED no move leads back to PACKED, and REPLACED is the last status, so the oldest and the newest move are one.

**In the website, 25 planted mistakes:** the field empty or on the day it left at first, without its smallest or largest day, not required, without its hint or with a hint of returns for a replacement, the day offered sent instead of the day typed, a window that checks no day, refuses the day it left or today, or lets an empty day through, a sentence not under the field or kept for a new day, a refused day that closes the window, the API's two refusals not under the field or swapped, the histories without the day or with the moment of the press, and the history of changes with a "from" or the API's name of the day.
24 made a test fail at once.
The sentence of a window kept when it opens again did not: W2 then gave a day to come first, and now looks for its sentence when the window opens again.

In the emails, the sample day of each HTML template was 27 December 2026, the test's own day, so a template that lost its day still showed it.
The sample day is 1 January 2027 now, a day that no test uses.

## Seen in a real browser

The shop ran in containers on the laptop, from this branch, with an empty database.
Photos on a laptop and a phone showed the window of "Mark as delivered" with the field "Delivered on", today first, and its hint under it, inside the window on both.
A day to come, typed into the field, was said in red under the hint, with the field marked, and the window stayed open.
The admin's "What happened" said "Reached the shopper on 2 January 2027, as the courier said." under the delivery, and the shopper's page said "Delivered on 2 January 2027" and that a return may be asked until 9 January 2027.
The date field is the browser's own, so it writes the day in the form of the computer's language, here 02/01/2027; the API gets 2027-01-02 whatever the form.
Every photo shows one day, today, because an order in that shop cannot have left on an earlier day; D1 and W2 cover an earlier day.

The browser tests B1 and B2 then ran on the phone, the iPhone and the laptop, one after the other, and all six passed.

## Not covered, and why

- The cash that the courier owes with shortfalls, and several orders at once: cut by the ticket.
- A delivery recorded by a courier's own message: no such messages come yet (E20-02).
- A day picked in the browser's own calendar: the browser draws it, and the tests type the day as a keyboard does.
