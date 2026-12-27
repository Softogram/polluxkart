# E15-04 Credit notes

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-25), in `api/invoice/`, `api/app/`, `web/src/app/admin/invoices/` and `web/src/app/admin/tax-settings/`.**
Nothing calls it yet: a parcel that comes back does with #152, and an accepted return with #151.
Ticket: #157 (E15-04), part of epic #25.
Test plan: [../test/issue-157-credit-notes.md](../test/issue-157-credit-notes.md)

## Words used below

- **GST (Goods and Services Tax):** India's tax on sales, inside every price of the shop.
- **CGST and SGST, or IGST:** GST in two halves when the goods stay in the shop's state, or in one part when they go to another one.
- **Invoice:** the paper that GST wants for each sale (#155).
- **Credit note:** the paper of GST that takes an issued invoice back. With it, the shop no longer owes the tax of a sale that came to nothing.
- **Financial year:** India's tax year, 1 April to 31 March. "26-27" is the one that begins on 1 April 2026.
- **Series:** numbers that follow one another: 1, 2, 3 and so on. A **gap** is a number that no paper has.
- **Prefix:** what every number of a series begins with, such as `CN`.
- **Section 34:** the part of the CGST Act, India's law on GST, about credit notes.
- **Transaction:** several changes of the database that are saved together or not at all.
- **Lock:** a row that one transaction holds, so that every other one that wants it waits.
- **Trigger:** a rule in the database that runs by itself when a row is written.
- **Paisa:** a hundredth of a rupee. Every amount is a whole number of them.

## What was already decided before this document

- **The shop issues GST invoices** (owner decision, 2026-09-13).
- **An issued invoice never changes,** and the database refuses it to everybody ([#155](issue-155-issue-invoices-gapless-numbering.md)).
- **An order that has its invoice cannot be cancelled any more.** Only a parcel that came back and an accepted return reverse it ([order-lifecycle.md](../high-level/order-lifecycle.md)).
- **Nothing works a tax out again.** What was sold is reversed with the stored amounts ([#130](issue-130-gst-tax-engine.md)).
- **Services are independent** (owner decision, 2026-09-13): `invoice` never calls `order`. Whoever reverses the order asks.

## Why

An invoice is issued when a parcel leaves, and from then on the shop owes its GST.
When the parcel comes back, the sale did not happen, and the invoice stays all the same.
Without a second paper that takes it back, the shop would pay tax for nothing, and the accountant would find a sale without its money.

## The number

`CN/26-27/000012`: the letters `CN`, the financial year of the credit note, and its place in that year with at least six digits.

- **A series of its own,** beside the one of the invoices. Both begin at 1 on 1 April by the clocks in India.
- **The year is that of the credit note, not of its invoice.** An invoice of March can be taken back in April, and its credit note is one of the new year.
- **`CN` stands in the code and is no setting.** So nobody can change it in the middle of a year.
- **No invoice may begin with `CN`,** or the two series could meet and one number would name two papers.
  An admin who types it in as the prefix of invoices gets `invoice_prefix_reserved`, and the database refuses it too.
- **At most 16 signs,** as for an invoice. That is room for 9,999,999 credit notes a year. The next one is refused with `invoice_numbers_used_up`.

## Issuing one

`InvoiceApi.issueCreditNote(order, reason)` does everything in one transaction:

1. **Hold the row of the tax settings,** as whoever issues an invoice does. So all papers of the shop are issued one after another.
2. **Look for the order's credit note.** When there is one, answer with it, also when the caller names another reason this time.
3. **Look for the order's invoice.** None: `invoice_not_found`.
4. **Read the clock,** while holding the lock. So a later number never has an earlier moment.
5. **Take the next number of the year,** and save the credit note with a copy of the invoice's sums and lines.
6. **Tell the others:** the event `CreditNoteIssued`, saved in the same transaction.

When any step fails, all of it is taken back, the number too, and the next credit note gets that number.

**What the settings say does not matter.**
The lock lies on their row only because it is always there, and because it is the lock of the other series too: one is easier to reason about than two.
The seller, the GSTIN and the signature of a credit note are those of its invoice.
So a shop that moved to another state, or whose settings lack something, can still take its old invoices back.

**The reasons are two fixed words:**

| Reason | Means |
|---|---|
| `SENT_BACK` | The courier brought the parcel back, delivered to nobody |
| `RETURNED` | The shopper returned the order, and the shop accepted it |

They are the words that a refund uses too (#145). There is no free text, because it would stand on a legal paper.

## What is kept

Three tables in the schema `invoice`:

- **`credit_note_sequences`:** one row for each financial year with its `last_number`.
- **`credit_notes`:** the invoice, the number, the moment, the reason, and copies of the discount, the total, the taxable value and each tax.
- **`credit_note_lines`:** a copy of each line of the invoice, the same in every column.

The seller, the buyer and the place of supply are not copied: they stand on the invoice, which nobody can change.

**The whole invoice, always.**
A return of one item out of two is not possible at launch.
The lines are copied all the same, so that credit notes over a part would loosen one rule of the database and add no table.

## The database is a second door

| Rule | Says |
|---|---|
| `credit_notes_no_gap` | A saved credit note must have exactly the next number of its year |
| `credit_notes_one_for_an_invoice`, `credit_notes_number_once` | One credit note for an invoice; no number twice |
| `credit_notes_number_fits_its_parts`, `credit_notes_number_length` | `CN`, its year and its place in the one form, and at most 16 signs |
| `credit_notes_year_fits_the_day` | The financial year is that of the day in India |
| `credit_notes_equal_the_invoice` | Every sum, and every column of every line, is that of the invoice; checked when the transaction ends |
| `credit_notes_after_the_invoice` | It is not older than its invoice |
| `credit_notes_reason_known` | One of the two reasons |
| `issued_stays` | Nobody changes or deletes a credit note or one of its lines |
| `invoices_number_not_of_a_credit_note`, `store_settings_invoice_prefix_not_reserved` | No invoice begins with `CN` |

- **The counter moves by itself.** The trigger `count_the_credit_note` moves `last_number` when a credit note is saved. The running shop (`pk_app`) has no right to write there.
- **The running shop has no right to change or delete a credit note,** and `issued_stays` also stops the owner of the tables.
- **The lines have no rules of their own.** They must equal those of the invoice, which have them.

## After the deadline of the law

Section 34 lets a credit note lower the tax only until 30 November after the financial year of the sale, or until the shop files its annual return, if that is earlier.

- **A late one is issued all the same,** because the sale did not happen.
- **The log says so:** the warning `credit_note_after_deadline` with the numbers of the credit note and of the invoice, and no person.
- **The list of invoices says so** to admins, with the advice to ask the accountant.
- **Only 30 November is checked.** When the annual return was filed, the shop's software does not know.

## The API

`GET /api/v1/admin/invoices` is the list of #155. Each invoice has one more field, `creditNote`, which is null while the invoice stands:

```
"creditNote": {"number": "CN/26-27/000012", "issuedAt": "2026-12-25T09:30:00Z", "reason": "SENT_BACK", "late": false}
```

- **The search by number also finds the number of a credit note.** So `CN` finds every invoice that was taken back.
- **It is still one query,** and it names no person.
- **There is no address to issue, change or delete a credit note.** The pages of #151 and #152 ask for one.

| Code | Status | Means |
|---|---|---|
| `invoice_prefix_reserved` | 400 | An admin types `CN` in as the prefix of invoices |
| `invoice_not_found` | 404 | The order has no invoice to take back |
| `invoice_numbers_used_up` | 409 | No number of 16 signs is left in this year |

## What other services get

- **`InvoiceApi.issueCreditNote`** and **`InvoiceApi.creditNotesOf(orders)`:** each credit note with its number and moment, the number and moment of its invoice, the reason and the total.
- **The event `CreditNoteIssued`** with the order, the number and the moment, and no person. Since #388 it makes the PDF.

## What admins see

On `/admin/invoices`, under an invoice that was taken back:

- "Taken back by credit note CN/26-27/000012 on 25 December 2026, because the parcel came back." Or "because the shopper returned the order."
- When it came too late: "This was after 30 November, the last day on which the law lets it lower the tax. Please ask your accountant."

The invoice stays in the list, and its PDF can be downloaded as before.
At "Tax settings" the prefix `CN` is refused at its field, with the reason.

## The shopper's copy of their data

The copy of #166 gets the part `creditNotes`: number, order, invoice, moment, reason and total of each credit note over the shopper's own orders.
`app` drops one of any other order, as it does with an invoice.

## Edge cases

- **One order asked for many times at once:** the others wait, and get the credit note of the first.
- **An admin records a parcel that came back, and another one a return:** whoever is first decides the reason.
- **Parcels leave and come back at the same moment:** one lock, two series, and neither loses a number.
- **The last moment of 31 March:** the clock is cut to microseconds first, as for an invoice, because the database would round it into the new year.
- **The first credit note of a year:** the trigger makes the year's row, so nothing has to be prepared on 1 April.
- **An order whose invoice was taken back is asked for its invoice again:** the same invoice as before. It does not get a second one.
- **A cash order that came back, where nobody paid:** it gets its credit note like any other, because its invoice was issued.

## Questions on the ticket, and how they were settled

**Asked on #157 (2026-12-25), because they are about the law or about what the shop is.** Nobody waits for the answers, and each is built as recommended:

1. **Is the format right?** `CN/26-27/000012`, a series of its own.
2. **One item of two comes back?** Not at launch: a credit note takes back the whole invoice.
3. **A cash order that came back, never paid?** It gets a credit note.
4. **After the deadline?** Issued, and marked for the accountant.
5. **A PDF for the shopper?** Yes, in a ticket of its own: #388.

**Settled as delegated choices** ([decisions.md](../../platform/decisions.md), "Credit notes (2026-12-25)"): the two reasons, `CN` in the code, the one lock, the copied lines, the seller of the invoice, and the list of invoices in place of a page of its own.

## What later tickets must do

- **#152, a parcel that came back:** call `issueCreditNote(order, SENT_BACK)` outside a transaction, because the lock is held until its transaction ends. Repeat it after a lost answer. It also lets the daily check of [#149](issue-149-pack-and-ship.md) leave out an invoice that a credit note answers, with `creditNotesOf`.
- **#151, returns:** the same with `RETURNED`, once the return is accepted, and not when it is asked for. Accept no return of a part of an order.
- **#158, the export for the accountant:** the credit notes of a period are those whose `issued_at` lies in it, whatever the period of their invoice. List the late ones apart. The first and last number of a year are in `credit_note_sequences`.
- **#388, the PDF:** built (2026-12-25), from the credit note, its lines and its invoice, and never from the settings: [issue-388-credit-note-pdf.md](issue-388-credit-note-pdf.md).
- **#167, deleting an account:** BUILT (2026-12-27). The credit notes stay as they are, as the invoices.
- **A second parcel for an order that came back:** its one invoice was taken back, so it would need a new order or a design of its own.

## What is cut

- **The PDF** (#388, built since) and **the export** (#158).
- **Credit notes over a part of an invoice,** and **debit notes** (papers that raise an invoice).
- **A page of its own for credit notes.** Each belongs to one invoice, and the search for `CN` lists them.
- **An address or a button to issue one by hand.** Nobody needs one while only two things can reverse an order.
