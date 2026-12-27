# E15-02 GST invoices with numbers that have no gap

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-25), in `api/invoice/`, `api/app/` and `web/src/app/admin/invoices/`.**
Nothing calls it yet: the shipping of an order does, with #149.
Ticket: #155 (E15-02), part of epic #25.
Test plan: [../test/issue-155-issue-invoices-gapless-numbering.md](../test/issue-155-issue-invoices-gapless-numbering.md)

## Words used below

- **GST (Goods and Services Tax):** India's tax on sales, inside every price of the shop.
- **CGST and SGST, or IGST:** GST in two halves when the goods stay in the shop's state, or in one part when they go to another one.
- **Invoice:** the paper that GST wants for each sale. It says who sold what to whom, and the tax in it.
- **Financial year:** India's tax year, 1 April to 31 March. "26-27" is the one that begins on 1 April 2026.
- **Running number:** the place of an invoice in its financial year: 1, 2, 3 and so on.
- **Gap:** a running number that no invoice has. Whoever checks the books would ask where that invoice went.
- **Prefix:** what every invoice number begins with, such as `PK`. An admin typed it in (#154).
- **Place of supply:** the state that the goods go to. It decides between CGST with SGST and IGST.
- **HSN code:** the tax office's number for a kind of goods.
- **Transaction:** several changes of the database that are saved together or not at all.
- **Lock:** a row that one transaction holds, so that every other one that wants it waits.
- **Trigger:** a rule in the database that runs by itself when a row is written.
- **Constraint:** a rule in the database that refuses a row that breaks it.
- **Snapshot:** a copy of a value as it was, so that a later change of the original does not reach it.
- **Paisa:** a hundredth of a rupee. Every amount is a whole number of them.

## What was already decided before this document

- **The shop issues GST invoices** (owner decision, 2026-09-13), with the legal name and a picture of the signature (owner decision, 2026-09-17).
- **An invoice is issued when the order is shipped,** because GST wants it when the goods leave ([order-lifecycle.md](../high-level/order-lifecycle.md)).
- **The invoice prints the order's numbers.** It works no tax out ([decisions.md](../../platform/decisions.md), "The GST engine").
- **Invoices are kept for 8 years,** also after an account is deleted (owner's answer on #169, 2026-12-22).
- **Services are independent** (owner decision, 2026-09-13): invoice reads no other service's tables, and others read its invoices only through `InvoiceApi`.

## Why

GST Rule 46 wants numbers that follow one another within a financial year, each at most 16 signs, and lists what an invoice must say ([compliance](../../product/compliance.md), section 5).
An invoice that was given out can never be changed. A mistake is put right by a second paper, the credit note (#157).

A usual counter of a database (a PostgreSQL `SEQUENCE`) does not fit: it never takes a number back.
When the transaction that took number 7 fails, number 7 is lost, and the books have a gap.

## The number

`PK/26-27/000123`: the prefix, the financial year, and the running number with at least six digits.

- **The financial year is that of the day in India,** never of the server's clock, which runs in UTC.
  `2027-03-31T18:29:59Z` is one second before midnight on 31 March in India, so it belongs to 26-27.
  One second later begins 27-28, with number `000001`.
- **At most 16 signs.** The part `/26-27/000123` takes 13, so a prefix has 1 to 3 signs.
  With one of three signs a year has room for 999,999 invoices, with two for 9,999,999.
  After that, `issue` refuses with `invoice_numbers_used_up`. It never writes 17 signs, and never begins at 1 again.
- **One prefix for a whole year.** The year's first invoice sets it.
  An admin who saves another one gets `invoice_prefix_in_use`, until the next year has begun.

## Issuing one

`InvoiceApi.issue(IssueInvoice)` does everything in one transaction:

1. **Hold the settings** (`SELECT ... FOR UPDATE` on the one row of `store_settings`).
   Everybody who issues, and an admin who saves the settings, waits here for one another.
2. **Look for the order's invoice.** When there is one, answer with it. So a repeat after a lost answer never makes a second one.
3. **Check the settings,** and hold the signature's row too, so that nobody replaces the picture before it is copied. Not complete: `invoice_settings_incomplete`. In another state than the order was taxed from: `invoice_state_changed`.
4. **Read the clock,** while holding the lock. So a later number never has an earlier moment than the one before it.
5. **Take the next running number,** save the invoice, its lines and its picture of the signature.
6. **Tell the others:** the event `InvoiceIssued`, saved in the same transaction.

When any step fails, all of it is taken back, the number too, and the next invoice gets that number.

**Why one lock for the whole shop.**
Numbers without a gap can only be given one after another: the second must know whether the first was saved.
So the lock costs nothing that the law does not cost anyway, and it is held for a few short statements only.
The lock lies on the settings and not on the year's row, because an admin who changes the prefix must wait too, and because the year's row does not exist before the first invoice.

**The caller calls it outside a transaction of its own,** because the lock would be held until that one ends (see "What later tickets must do").

## The database is a second door

A mistake in the Java code, or a person who repairs something by hand, could still leave a gap.
So the database checks everything again, with a name for each rule:

| Rule | Says |
|---|---|
| `invoices_no_gap` | A saved invoice must have exactly the next running number of its year |
| `invoices_one_prefix_a_year` | It must begin with the prefix of the year's first one |
| `invoices_one_for_an_order`, `invoices_number_once`, `invoices_sequence_number_once` | One invoice for an order; no number twice |
| `invoices_number_form`, `invoices_number_length`, `invoices_number_fits_its_parts` | The number's form, at most 16 signs, and its year and place are those of the row |
| `invoices_year_fits_the_day` | The financial year is that of the day in India |
| `invoices_tax_adds_up`, `invoices_tax_fits_place` | Value and taxes make the total; CGST with SGST inside the state, IGST to another one |
| `invoice_lines_*` | Each line adds up; goods are named, fees are not |
| `invoices_add_up` | The invoice is the sum of its lines, which are numbered 1, 2, 3; checked when the transaction ends |
| `issued_stays` | Nobody changes or deletes an invoice, a line or a kept signature |

- **The counter moves by itself.** `count_the_invoice` runs when an invoice is saved, and moves the year's `last_number` on by one.
  The running shop (`pk_app`) has no right to write there.
- **The running shop has no right to change or delete an invoice,** and the trigger `issued_stays` also stops the owner of the tables.
- **No line joins an invoice later,** because its sums would not fit any more, and no line may be worth nothing.

## What is kept

Four tables in the schema `invoice`:

- **`invoice_sequences`:** one row for each financial year with its `prefix` and `last_number`. The year is the number of the calendar year in which it begins.
- **`invoices`:** the order, its number, the invoice's number, the moment, and copies of:
  - the seller: legal name, GSTIN, address, state;
  - the buyer: name and delivery address of the order, which is personal data;
  - the place of supply, the discount, the total, the taxable value and each tax.
- **`invoice_lines`:** for each product its name, brand, choices, HSN code, GST rate, price, quantity, discount, value and taxes. For each fee the same without a product.
- **`signatures`:** each picture of the signature that an invoice carries, once, under its SHA-256 (a fingerprint of the picture).
  So a new signature in the settings never changes an old invoice.

**Everything is copied,** so a later change of a product, an address, an account or the settings alters no invoice.

**A line for each fee.** The fee for delivery and the fee for cash are lines of their own.
A fee over goods with two GST rates is taxed in two parts (#130), so it stands there once for each rate, because every line names its rate.
A fee of nothing has no line.

## What `issue` refuses to take

`IssueInvoice` is what the caller says about the order. It checks itself when it is made:

- each line's price times its quantity is its amount, and value plus taxes is the amount less the discount;
- the sums of the lines are those of the whole, to the paisa;
- CGST with SGST only inside one state, IGST only between two;
- at least one line of goods.

A caller that breaks this has a mistake in its code, so it gets an exception and not an error code.

## The API

| Address | Does | Answers |
|---|---|---|
| `GET /api/v1/admin/invoices?number=&from=&to=&page=&size=` | Lists the issued invoices, the newest first | `items`, `page`, `size`, `totalItems`, `totalPages` |

- **Only admins who entered their code** may call it, because it begins with `/api/v1/admin/`.
- **`number` is a part of the invoice's number,** in any letters. `%` and `_` mean themselves.
- **`from` and `to` are days in India,** both counted in full.
- **Each item names no person:** number, moment, order number, place of supply, total and the GST in it. Whoever needs the buyer opens the order.
- **There is no address to issue, change or delete an invoice.**

| Code | Status | Means |
|---|---|---|
| `invoice_settings_incomplete` | 409 | The details or the signature are missing (#154) |
| `invoice_state_changed` | 409 | The shop moved to another state since the order was placed |
| `invoice_numbers_used_up` | 409 | No number of 16 signs is left in this year |
| `invoice_prefix_in_use` | 409 | An admin saves another prefix, and this year has invoices |

## What other services get

- **`InvoiceApi.issue`** and **`InvoiceApi.invoicesOf(orders)`:** the invoices of these orders, each with its number, moment, buyer and total.
- **The event `InvoiceIssued`** with the order, the number and the moment, and no person.

## What admins see

`/admin/invoices`, "Invoices" in the admin menu before "Tax settings":

- A table with two columns, so that it fits a phone: the invoice with its moment, state and order, and its total with the GST in it.
- A search by number, first day and last day. All of it stands in the address, so a list can be sent to somebody.
- Each order's number leads to the order.
- The four states: boxes while it loads, "No invoice yet", "Nothing matches your filters", and "That did not work".

The page "Tax settings" says at the prefix that it stays for the whole year once an invoice has it.

## The shopper's copy of their data

The buyer's name and address on an invoice are personal data, so the copy of #166 gets the part `invoices`: number, order, moment, total, name and address of each invoice of the shopper's own orders.
The file says that the shop has to keep them, also after the account is deleted.
`app` asks for the invoices of the orders that it read for this shopper, and drops an invoice of any other order.

## Edge cases

- **The first invoice of all, and of each year:** the trigger makes the year's row. Nobody prepares it, so nothing can be forgotten on 1 April.
- **Two orders at once in a year without an invoice:** the lock lies on the settings, which are always there, so both get their turn.
- **One order asked for twice at once:** the second waits, and gets the invoice of the first.
- **A repeat after the shop moved or its settings lack something:** the same invoice as before, because nothing new is issued.
- **The last moment of a year:** the database keeps microseconds and rounds what is finer, so the clock is cut to microseconds first.
  Otherwise 31 March could become 1 April between the number and the row.
- **An admin changes the prefix while the year's first invoice is issued:** one of the two is first. Either the invoice has the new prefix, or the change is refused.
- **The settings change after an invoice:** it keeps the old name, address and signature.
- **A coupon** never takes everything off: the goods always keep ₹1 to pay (#164), so every invoice has a total.

## Questions on the ticket, and how they were settled

**Asked on #155 (2026-12-25), because they are about the law.** Nobody waits for the answers, each is built as recommended, and no invoice is issued before the shop opens:

1. **When is it issued?** When the order is shipped.
2. **Is the format right?** `PK/26-27/000123`, 15 of 16 signs.
3. **Do numbers begin at 1 again each 1 April?** Yes, because the year stands in the number.
4. **How many digits of the HSN code?** The code as the product has it. The accountant says how many the shop needs.
5. **What if the shop moves while an order waits?** No invoice, with the reason, so that a person decides.

Asked before: the parts of a fee over two rates (#130, question 4), and the prefix and the incomplete settings (#154).

**Settled as delegated choices** ([decisions.md](../../platform/decisions.md), "Invoices with numbers that have no gap (2026-12-25)"): the one lock, the database as a second door, the copies, and the shopper's copy.

## What later tickets must do

- **#149, shipping:**
  - Build `IssueInvoice` from what the order stored, since #156 also with the day of the order and the way to pay. Split each fee into one line for each GST rate of the goods, and leave out a line of nothing.
  - Call `issue` outside a transaction, before saving `SHIPPED`. Inside one, a slow step would hold the lock for everybody.
  - When saving `SHIPPED` fails, try again with the same order: `issue` answers with the same invoice.
  - Refuse to ship on each of the three refusals. The website has a sentence for each.
  - Its browser test sees the first invoice in the list, so `invoices.spec.ts` can look at a row.
- **#156, the PDF:** BUILT (2026-12-25), see [its design](issue-156-invoice-pdf-download.md). Draw it from `invoices`, `invoice_lines` and `signatures`, never from the settings. The columns for the file's place and fingerprint come with it, in a table of its own, because an invoice never changes.
  Put each state's GST number beside its name.
- **#157, credit notes:** BUILT (2026-12-25), see [its design](issue-157-credit-notes.md): a series of its own with the same way of numbering, each naming its invoice. Since then no invoice may begin with `CN`.
- **#158, the export for the tax office:** the numbers from and to of a year are in `invoice_sequences`.
- **#167, deleting an account:** BUILT (2026-12-27). The invoices stay as they are.
- **#176, backups, and its runbook in #180:** an older copy of the database would give out numbers a second time.
  After a restore, compare the year's last number with the last invoice that was sent, before anything is shipped.

## What is cut

- **The PDF and its download** (#156), **credit notes** (#157) and **the export** (#158).
- **A page for one invoice.** The PDF of #156 is that page.
- **Invoices for a business with its own GSTIN.** The shop sells to people at launch ([road-to-launch.md](../high-level/road-to-launch.md)).
- **More than one series of numbers,** such as one for each shop. There is one shop.
- **Deleting invoices after 8 years.** None is old enough before 2034.
