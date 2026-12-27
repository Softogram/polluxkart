# E12-06 The page after "Place order", and the email of a placed order

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22), in `api/order/`, `api/notification/` and `web/src/app/(shop)/(store)/orders/`.**
Ticket: #135 (E12-06), part of epic #22.
Test plan: [../test/issue-135-order-confirmation.md](../test/issue-135-order-confirmation.md)

## Words used below

- **Confirmation page:** the page that a shopper lands on right after "Place order", at `/orders/<number>/confirmation`.
- **Outbox:** the table of emails that wait to be sent, `notification.email_outbox` (#101).
  A job sends what waits there every few seconds.
- **Dedupe key:** a text that names one email, such as `order.order_placed/<the order's id>`.
  The outbox holds each key once, so a second call with the same key adds nothing.
- **Event and listener:** a note that something happened, saved in the same transaction as the change, and a piece of code that acts on it after the change is saved (#68).
  It is tried again until it succeeds, so it can run twice for one event.
- **Transaction:** a group of database changes that are saved all together or not at all.
- **IDOR (insecure direct object reference):** reading somebody else's data by sending its id or its number.
- **Paise:** hundredths of a rupee.
  Every amount here is a whole number of paise, as the order saved it.
- **Snapshot:** a copy of something as it was at one moment, kept with the order (#133).
- **Escaping:** writing a value so that it is shown as text and never read as HTML, so a name such as `<script>` stays a name.

## What was already decided before this document

- **An order keeps everything it shows** (#133): its lines with names, choices, pictures and prices, every amount of the tax engine, the address, the district and the promised days, and since #134 the fee for cash.
  Nothing here reads catalog, the cart or the address book again.
- **Other services never send email themselves.** They call `NotificationApi` after their own change is saved, with a dedupe key ([notification](../../services/notification/README.md)).
- **Every email has one look**, loads nothing, has no greeting by name and is in English ([decisions.md](../../platform/decisions.md), "What our emails look like and say").
  So an email of an order shows no photo.
- **A shopper sees and acts only on their own orders**, and "not yours" answers exactly like "does not exist" ([order](../../services/order/README.md), "Ownership").
- **The checkout promises days, never a date** (#131).
- **Online payments are not built yet** (E13, rows 23 to 27 of the plan): an online order stays `PENDING_PAYMENT`.

## Why

Today "Place order" ends with a thank-you inside the checkout page (#133).
A reload of that page loses it, the shopper has no address to come back to, and no email says what was ordered.
The first version sent an order confirmation email ([parity checklist](../../legacy/parity-checklist.md), "Emails"), so the rebuild needs one too.

## The change

### Reading one order: `GET /api/v1/orders/{number}`

For a signed-in shopper, who gets their own order only.
Planned for #136 as well (the order's own page), so it is built as #136 needs it, and #136 adds what it shows beyond this.

```json
{
  "number": "PK2612-00042", "placedAt": "2026-12-22T10:15:00Z", "status": "CONFIRMED", "paymentMethod": "CASH_ON_DELIVERY",
  "lines": [{ "name": "Galaxy A56", "brand": "Samsung", "choices": "Black, 128 GB", "picture": { "files": [], "alt": "" },
              "quantity": 2, "unitPricePaise": 2999900, "amountPaise": 5999800 }],
  "units": 2, "goodsPaise": 5999800, "discountPaise": 0, "deliveryFeePaise": 0, "cashFeePaise": 4900, "totalPaise": 6004700,
  "supply": "WITHIN_STATE", "cgstPaise": 457986, "sgstPaise": 457985, "igstPaise": 0,
  "deliverTo": { "name": "Priya Sharma", "phone": "9876543210", "line1": "Flat 4B", "line2": null, "landmark": null,
                 "city": "Lucknow", "state": "UTTAR_PRADESH", "pincode": "226001", "district": "Lucknow" },
  "fewestDays": 2, "mostDays": 4
}
```

- **The owner is in the query:** `WHERE number = :number AND user_id = :shopper`.
  A number that is missing, and a number of another shopper, both answer 404 `order_not_found`, with the same body.
  So order numbers, which follow each other and are easy to guess, say nothing about orders of others.
- Without a session the answer is 401 `unauthenticated`, as for every page of one shopper.
- Every amount is the order's own, as it was saved, and the website adds nothing up.
- It reads with two queries, the order and its lines, however many lines it has.
- `ShopperOrders.one(shopper, number)` in `order.internal` does it, from `OrderBook.shownTo`, and the controller turns its `ShownOrder` into the answer.

### The confirmation page: `/orders/<number>/confirmation`

A page of one shopper, built for every visit with the visitor's own cookie, never kept, and not for search engines (`X-Robots-Tag: noindex`, which `web/next.config.ts` already sends for `/orders`).

- **Who sees what.**
  A signed-out visitor goes to sign in, and comes back to the page after it.
  Another shopper, and a number that does not exist, get the page "not found" with status 404 and none of the order.
  There is no `loading.tsx` above the page, so a missing order never answers with status 200 first.
- **The heading says where the order stands:**

| Status | Heading | What follows |
|---|---|---|
| `PENDING_PAYMENT` | Your order waits for its payment | "When your payment is through, we send you an email." |
| `CANCELLED` | This order is cancelled | Nothing about delivery |
| `CONFIRMED`, `PACKED`, `SHIPPED` | Thank you, your order is placed | For cash: "You pay ₹X in cash when the parcel comes." Then: "We deliver it in 2 to 4 days." and "We also send this to you by email." |
| `DELIVERED`, `RTO`, `RETURN_REQUESTED`, `RETURNED` | Thank you, your order is placed | Nothing more, because nothing about the way of the parcel is true any more; #136 gives the words for each |

  Only `PENDING_PAYMENT` and `CONFIRMED` exist when an order is placed.
  The other statuses come with later tickets, and the page must still say nothing false for them, above all not thank a shopper for a cancelled order.
- **Then the order:** its number, when it was placed, what was ordered (picture, brand, name with its choices, "Quantity 2 at ₹29,999 each" and the amount), and the sums as the checkout shows them: the items, a discount when there is one, delivery ("Free" or its fee), the Cash on Delivery fee as its own line when there is one, the total, and "Inclusive of GST: CGST ₹X and SGST ₹Y." or "Inclusive of GST: IGST ₹X.".
  The sentence of the GST is one function for the checkout and this page, `gstNote` in `web/src/lib/checkout.ts`.
- **Where it goes:** the name, the lines of the address as on a parcel, and the phone, as the checkout writes them (`linesOf` and `readablePhone`).
- **What leads on:** "Go on shopping", to the front page.
- A line has no link to its product: the product may be gone later, and the order shows what was bought, not what is sold today.

### After "Place order"

The checkout shows its thank-you as before, with the number and the total, and opens the confirmation page anew (`openAnew`, a whole new page load).

- The back button then leads to the page before the checkout, not to a checkout whose cart is now empty.
- The new page asks for the cart in the header, so it shows the cart without the ordered lines, with no extra request of the checkout.
- The thank-you stays on the screen while the next page loads, and its link "See your order" leads to the same page.
  So a shopper whose connection fails at that moment still knows that the order is placed.

### The emails

Two emails, each with its own record in `notification.api` and its own method on `NotificationApi`, both made from the order as it was saved:

| Email | When | Dedupe key | Subject |
|---|---|---|---|
| `OrderPlacedEmail` | `OrderPlaced`, for an order paid in cash | `order.order_placed/<order id>` | Your order PK2612-00042 is placed |
| `PaymentConfirmedEmail` | `OrderConfirmed`, which E13 publishes when a payment is verified | `order.payment_confirmed/<order id>` | We have your payment for order PK2612-00042 |

An online order gets no email while it waits for its payment, and one when it is paid.

**Who sends them:** `OrderEmails` in `order.internal`, with two listeners, `order.order_placed_email` and `order.payment_confirmed_email`.
Each runs after the order's transaction is saved, without a transaction of its own (`Propagation.NOT_SUPPORTED`), because it calls two other services and `ServiceCallGuard` refuses a call inside a transaction:

1. It reads the order with `OrderBook.shown(order id)`: two queries, which no transaction needs.
2. For `OrderPlaced`, an order paid online ends here.
3. It asks identity for the shopper's address, `ShoppersApi.contactOf(the order's shopper)`.
4. It calls `NotificationApi.send` with the key, the address and the record.

**One email for each order, however often its event comes.**
The key holds the order's id, and the outbox keeps each key once (`ON CONFLICT (dedupe_key) DO NOTHING`).
So a second delivery of the event, two listeners at once, or a listener that is tried again after it failed half-way all write one row.
The outbox keeps a sent row for 30 days, longer than an event is ever tried again.

**What the email holds:** `EmailedOrder`, a copy of the order made only from the row of that order's id, with the shopper's address from identity.

- The number, and the page of the order, `/orders/<number>/confirmation`, which asks for the sign-in.
- Each line: brand, name, choices, quantity, the price of one and the amount.
- The sums: the items, a discount when there is one, delivery ("Free" or its fee), the Cash on Delivery fee when there is one, the total, and the sentence of the GST.
- The address, with the state in words, and the phone; the promised days.

**The words** (cash, with a fee):

```text
Subject: Your order PK2612-00042 is placed

Thank you, your order is placed.

Your order number is PK2612-00042. You pay ₹60,047 in cash when the parcel comes. We deliver it in 2 to 4 days.

What you ordered:
- Samsung Galaxy A56, Black, 128 GB: 2 at ₹29,999 each, ₹59,998

2 items: ₹59,998
Delivery: Free
Cash on Delivery fee: ₹49
Total: ₹60,047
Inclusive of GST: CGST ₹4,579.86 and SGST ₹4,579.85.

We deliver it to:
Priya Sharma
Flat 4B
Lucknow 226001
Uttar Pradesh
Phone 98765 43210

See your order:

https://polluxkart.com/orders/PK2612-00042/confirmation
```

The email of a payment says "We have your payment" and "We have your payment of ₹X for order PK2612-00042." in place of the first two sentences, and the rest is the same.
The HTML has the same sentences, the lines and sums in a table, and one button, "See your order".

**Amounts in an email** are written as the website writes them: `₹29,999`, and `₹1,29,999.50` when there are paise, with the Indian grouping of lakhs and crores.
`Formats.money` does it, and its test has the same table of amounts as the test of the website's `formatPaise`.
`Formats` also writes days as the checkout does ("1 day", "3 days", "2 to 4 days"), the count of items ("1 item", "3 items") and a phone as "98765 43210".
`IndianState.inWords()` gives a state's name, "Uttar Pradesh", and a test compares every state with the website's list `STATES`.

**Nothing personal in a log.**
The key holds an id only.
The listeners log nothing of their own, and the outbox logs the key and its own id.
The address and the text are encrypted while the email waits, and erased once it is sent (#101).

**Every value is escaped.**
The HTML writes each value with `th:text`, which shows `<script>` as text.
The subject ends with its first line, so a value with a line break cannot add a line to the head of the email.
A name, a product or an address that a shopper or an admin typed is never more than text.

## Edge cases

| Situation | What happens |
|---|---|
| The event of a placed order comes twice | One row in the outbox, and the second call logs `email_repeated` |
| Two listeners run for one order at once | One row: the second insert finds the key and adds nothing |
| The listener fails after reading the order, such as identity not answering | The event is tried again, after 1, 2, 4 and up to 64 minutes (#68); the email is written once it works |
| The shopper's address is suppressed after a bounce (#102) | The outbox holds the email, and the job does not send it |
| A product is renamed or archived after the order | The page and the email show it as it was bought |
| Shopper B opens shopper A's confirmation page | The page "not found", status 404, and none of A's order |
| A signed-out visitor opens it, also from the email | Sign in, then back to the page |
| The number is not an order number at all, such as `/orders/abc/confirmation` | The same 404 |
| The shopper opens the page again a week later | The same page, with the heading of where the order stands then |
| A cash order with a fee | The fee is its own line on the page and in the email, and the total holds it |
| An order with delivery to another state | "Inclusive of GST: IGST ₹X." on the page and in the email |
| The account is deleted before the email is written | No email since #167: the listener finds nobody, logs `shopper_is_gone`, and is done |

## Questions on the ticket, and how they were settled

The ticket asked six questions.
None of them changes what the shop promises or touches money or the law, so all six are delegated choices ([decisions.md](../../platform/decisions.md), "The page after Place order, and the order emails (2026-12-22)").

1. **What the email says:** the subject of #103's drafts, a heading, the number, how to pay for cash, the promised days, each line with its price, the sums with the GST, the address and a button to the order.
   No photos, because an email loads nothing (#103), and no greeting by name (#103).
2. **One email or two for an online order:** one, when the payment is confirmed, as the documents propose.
   Nothing while it waits for its payment.
3. **The page while a payment is checked:** "Your order waits for its payment" and "When your payment is through, we send you an email."
   E13 adds the payment window and may change these words.
4. **A range of days:** yes, the days that the checkout promised and the order keeps, never a date (#131).
5. **Support contacts:** none yet.
   The owner decided that shoppers see a support email and a phone (2026-09-17, "Business details for the site, invoices and legal pages"), and their values wait in the private operations notes until the site tickets copy them.
   #171 (seller details) and E17 (the contact page) bring them, and #103 already says that E17 adds a link to the contact page to every email.
6. **A link to the order's page:** yes, "See your order" leads to the confirmation page, which asks for the sign-in.
   #136 may lead it to the order's own page.

Settled while building it, also delegated:

7. **The address of the page** is `/orders/<number>/confirmation`, as the skill `polluxkart-frontend` planned it.
8. **After "Place order" the page is opened anew,** so the back button does not lead to the emptied checkout.
9. **A cancelled order is not thanked for:** its heading says that it is cancelled.
10. **Amounts in emails are written as on the website,** `₹29,999` and `₹1,29,999.50`. #103 had suggested always two places of paise (`₹1,29,999.00`); one form in both places is easier to compare.
11. **The address `GET /api/v1/orders/{number}` is built here,** as #136 will need it.

## What later tickets must do

- **#136, the history of orders:** add the list, `GET /api/v1/orders`, and the order's own page under `/account/orders/`, from `ShopperOrders` and `OrderBook.shownTo`.
  Add the payment status, the tracking link and the invoice to the answer of one order, and the words for each status.
  Decide whether "See your order" in the email leads there.
- **#137, cancelling:** a sentence in the email of a placed order about until when it can be cancelled (#103's draft), once the rule exists.
- **#138 and #139, paying online:** publish `OrderConfirmed` when the payment is verified, through `OrderStates.move`; the email follows by itself.
  The confirmation page of a `PENDING_PAYMENT` order then opens the payment window, or says that the payment is being checked.
- **E14 and E13-08:** the emails of shipped, delivered, cancelled and refunded orders can take `EmailedOrder` as it is.
- **#162, coupons:** the discount shows by itself, as a line on the page and in the email.
- **#167, deleting an account:** BUILT (2026-12-27). An email that was still to be written for an account that is gone is not written.
- **#171 and E17:** the support contacts, and a link to the contact page in every email.

## What is cut

- The emails of later statuses (E14-04, E14-05, E12-08, E13-08).
- The payment window, and what the page says while a payment is checked (E13).
- The history of orders and the order's own page (#136).
- Support contacts (#171, E17).
- SMS and WhatsApp messages (E20-07).
