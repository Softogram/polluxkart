# E12-01 GST tax engine

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-21), in `api/order/` (`com.polluxkart.order.internal`).**
Its rules are delegated choices until the owner and a chartered accountant confirm them.
Ticket: #130 (E12-01), part of epic #22.
Test plan: [../test/issue-130-gst-tax-engine.md](../test/issue-130-gst-tax-engine.md)

## Words used below

- **GST (Goods and Services Tax):** India's tax on sales.
- **CGST and SGST:** the central half and the state half of GST, charged on a sale inside the shop's own state.
- **IGST:** integrated GST, charged in place of both on a sale to another state.
- **UTGST:** union territory GST, which replaces SGST on a sale inside a union territory that has no legislature of its own, such as Chandigarh.
- **Place of supply:** the state that a sale is taxed in.
  For goods that the shop delivers, the state of the delivery address.
- **Paise:** hundredths of a rupee.
  Every amount here is a whole number of paise.
- **Basis points:** hundredths of a percent.
  A rate of 1800 basis points is 18%.
- **Taxable value:** the value of the goods without GST.
- **Line:** one product version in an order, with its quantity.
  Its amount is the unit price times the quantity.
- **Round half up:** round to the nearest whole paisa, and exactly half a paisa goes up.
- **Largest remainder:** a way to split an amount into whole paise that always adds up: everybody gets their share rounded down, and the paise left over go one each to whoever lost the most in that rounding.
- **Chartered accountant (CA):** a registered tax accountant, who confirms the shop's tax rules before launch.
- **Overflow:** a number too large for the computer's 64-bit whole numbers.
  Plain Java then wraps round to a wrong number without a word.
  The engine refuses instead.
- **Pure function:** a calculation that only takes numbers and gives numbers.
  It reads no database, no clock and no settings, so the same input always gives the same answer.

## What was already decided before this document

- **The shop has a GSTIN and the site produces GST invoices** (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md), "GST tax invoices").
  The rules still need the owner's and a chartered accountant's confirmation.
- **The business is registered in Uttar Pradesh.**
  Delivery inside Uttar Pradesh charges CGST and SGST, elsewhere IGST (owner decision, 2026-09-17, "Business details for the site, invoices and legal pages").
  That answers the ticket's question 7: no UTGST.
- **Java with Spring Boot** (owner decision, 2026-09-13).
- **Money is whole paise, and a product's GST rate is basis points from 0 to 4000,** stored per product with a default per category (built in #105 and #107).
- **The tax engine is a pure function in the order service,** and order lines store what it gives, so the checkout and the invoice can never disagree (proposed, 2026-09-13, [order service](../../services/order/README.md) and [data model](../high-level/data-model.md), "The GST calculation rule").

## Why

The first version's cart page, checkout page and server each worked out tax and delivery in their own way, with decimal rupees that cannot hold a paisa exactly ([legacy audit](../../legacy/audit-2026-09.md), section 3.4).
A GST invoice has to add up to the paisa, line by line, and two pages that disagree by one paisa are two different totals.

So the shop works out tax in exactly one place.
The checkout quote (#131) calls it, the order stores what it gives on each line, and the invoice (#156) prints the stored values without working anything out again.

## The change

### Where it lives

In `api/order/src/main/java/com/polluxkart/order/internal/`, private to the order service:

| Type | What it is |
|---|---|
| `TaxEngine` | The calculation: `line`, `order`, `discountShares` and `split`. Static methods, no state |
| `GstRate` | A rate in basis points, 0 to 4000, the same range as the catalog's column `gst_rate_bps` |
| `Supply` | `WITHIN_STATE` or `BETWEEN_STATES`, worked out by `Supply.of(shop's state, place of supply)` |
| `PricedLine` | A line before tax: its amount, GST included, and its rate |
| `TaxedLine` | A line with its GST: amount, discount, rate, taxable value, CGST, SGST, IGST |
| `TaxedOrder` | The taxed lines of one order, and its sums, which are only ever sums of the lines |

It is not in `order.api`, the part that other services may call.
Only order needs it: the quote, the delivery fee of #132 and placing an order are all in order.
Shipping and invoice may not depend on order (Rule 7 of [service-boundaries.md](../high-level/service-boundaries.md)), and they need no tax of their own: the invoice prints what the order stored.

Amounts are the shared kernel's `Money`, which already refuses a negative amount and adds and multiplies without overflow.

### The rules for one line

For a line whose amount, after its share of any discount, is `net` paise, at a rate of `r` basis points:

1. `taxable = net x 10000 / (10000 + r)`, rounded half up.
   In whole numbers: `(net x 20000 + (10000 + r)) / (2 x (10000 + r))`, rounded down.
2. `tax = net - taxable`.
   So taxable value plus tax is always exactly what the shopper pays.
3. Inside the shop's state: `sgst = tax / 2`, rounded down, and `cgst = tax - sgst`.
   So an odd paisa always goes to CGST.
4. To another state: `igst = tax`.

The tax is worked out on the whole line, never on one unit and then multiplied, because the rounding would be multiplied too.
Two lines of the same product each keep their own odd paisa, so a line on the invoice reads the same as the same line alone.

| Example | Amount | Rate | Taxable | Inside Uttar Pradesh | To another state |
|---|---|---|---|---|---|
| A, a phone | ₹1,18,000 (11800000) | 18% | ₹1,00,000 (10000000) | CGST 900000, SGST 900000 | IGST 1800000 |
| B, a cable | ₹999 (99900) | 18% | 84661, from 84661.02 | CGST 7620, SGST 7619 | IGST 15239 |
| A charger | ₹499 (49900) | 5% | 47524, from 47523.81 | CGST 1188, SGST 1188 | IGST 2376 |
| 1 paisa | 1 | 18% | 1 | nothing | nothing |

**Exactly half a paisa cannot happen at today's rates of 5%, 18% and 40%,** nor at 0.25%, 1%, 1.5%, 3% or 6%.
It can at 12% and 28%, which the reform of September 2025 removed for most goods: 14 paise at 12% hold goods worth exactly 12.5 paise, which become 13.
So "half up" or "half to the even paisa" makes no difference today, and "nearest" against "always down" does.
`TaxEngineGeneratedTest` checks that every rate from 0 to 4000 rounds to the nearest paisa.

### The split of a discount

A coupon's discount lowers the taxable value, so it is split across the lines first, and each line is then taxed on what is left of it.

`TaxEngine.split(amount, weights)` splits any amount by the largest remainder:

1. Each line first gets `amount x weight / sum of weights`, rounded down.
2. The paise left over, always fewer than the lines, go one each to the lines with the largest remainder `amount x weight mod sum of weights`.
3. Between two equal remainders, the line that comes first wins.

`TaxEngine.discountShares(discount, line amounts)` is that split, with the discount cut to the sum of the lines.
So no line ever falls below nothing, and a share is never more than its line.

The worked example of the skill `polluxkart-commerce`, section 4: lines of ₹2,999 at 18% and ₹499 at 5%, and a coupon of ₹500.

| | Line 1 | Line 2 | Order |
|---|---|---|---|
| Amount | 299900 | 49900 | 349800 |
| Share of the discount | 42867, remainder 123400 | 7132 + 1 = 7133, remainder 226400 | 50000 |
| What the shopper pays | 257033 | 42767 | 299800 |
| Taxable value | 217825 | 40730 | 258555 |
| CGST | 19604 | 1019 | 20623 |
| SGST | 19604 | 1018 | 20622 |

`TaxEngine.order(lines, discount, supply)` does all of this in one call: the split, each line, and a `TaxedOrder` whose sums come from its lines.
A coupon for only some lines (#162) calls `discountShares` on those lines and `line` for each.

### Fees: any amount at any rate

Whether the delivery fee (#132) and a cash on delivery fee (#134) carry GST, and at which rate when an order has products at two rates, is the ticket's question 4, for the CA.
The engine needs no change for any answer:

- **Taxed like the goods, split by the lines** (recommended on the ticket): `split(fee, line amounts)`, then `line` for each share at its line's rate.
- **Taxed at one rate,** such as the highest of the order: `line(fee, rate, supply)`.
- **Not taxed:** a rate of 0.

### What it refuses

| Input | Refused with |
|---|---|
| A rate below 0 or above 4000 basis points | `IllegalArgumentException`, from `GstRate` |
| A discount larger than its line | `IllegalArgumentException` |
| An amount to split across lines that add up to nothing | `IllegalArgumentException` |
| A shop in a union territory that charges UTGST: Andaman and Nicobar, Lakshadweep, Dadra and Nagar Haveli and Daman and Diu, Ladakh, Chandigarh | `IllegalArgumentException`, from `Supply.of`, so no invoice prints SGST where UTGST is due |
| A taxed line whose parts do not add up to what the shopper pays, or with IGST and CGST or SGST together | `IllegalArgumentException`, from `TaxedLine`, the same two rules as the planned checks of `order_items` |
| An order with a line of the other kind of sale | `IllegalArgumentException`, from `TaxedOrder` |
| A number too large (overflow) | `ArithmeticException` |
| A missing value | `NullPointerException` |

None of these can come from a shopper: the catalog refuses the same rates, and the quote builds the lines.
Each one is a mistake in the code that calls the engine, so the shopper sees "something went wrong on our side", and the log names it.

### How large an order may be

- **One line:** up to 461,168,601,842,738 paise at 18%, about ₹4.6 lakh crore, because `net x 20000` must fit into 64 bits.
- **A discount or a fee across lines:** the amount times a line must fit, so any order up to ₹3 crore always works.
  Above that a large discount may be refused.

A family shop's largest order is far below both.
Above them the engine refuses with `ArithmeticException`, and never gives a wrong number.

### What makes it pure

`TaxEngineStaysPureTest` fails the build when a class of the engine:

- uses anything but plain Java (`java.lang`, `java.util`), the shared kernel and its own package;
- reads a clock (`java.time`, `System`, `Thread`, `Runtime`), a database (`java.sql`) or a framework (Spring, Jakarta);
- has a `double`, `float` or `BigDecimal` in a field, a parameter or a result, or calls a method that takes or gives one, such as `Math.round`.

The test also runs each rule against a small class that breaks it, so a rule that finds nothing cannot pass by testing nothing.

## Edge cases

| Situation | What happens |
|---|---|
| A rate of 0 | Taxable value is the whole amount, no tax |
| 1 paisa at any rate up to 40% | 1 paisa of goods, no tax |
| A tax of 1 paisa inside the state | CGST 1, SGST 0 |
| Exactly half a paisa | Up: 14 paise at 12% is 13 of goods and 1 of tax |
| A discount as large as the order | Every line pays nothing, no tax |
| A discount larger than the order | Cut to the order |
| A discount larger than one line, smaller than the order | Split in proportion, and no share is larger than its line |
| Equal lines with paise left over | The first lines get them: ₹1 across three lines of ₹1 is 34, 33, 33 paise |
| A line of nothing | It gets no share |
| An order with no lines | Nothing, whatever the discount |
| The largest amount | Worked out exactly, and one paisa more is refused |
| A sale from Uttar Pradesh to Delhi or Chandigarh | Between states, IGST |

## Questions on the ticket, and how they were settled

All seven were asked on #130 on 2026-12-21, with a recommendation each.
Until the owner and a chartered accountant answer, the engine follows the recommendations, recorded as delegated choices in [decisions.md](../../platform/decisions.md), "The GST engine".
Nothing is sold with it before launch, and a different answer changes a few lines and their rows of tests.

1. **Prices include GST?** Yes: the tax is worked out from inside the price.
2. **Round half up?** Yes, to the nearest paisa.
   It only matters at 12% and 28%, see above.
3. **The odd paisa to CGST?** Yes.
4. **GST on delivery and cash on delivery fees, at which rate for mixed rates?** For #132 and #134.
   Recommended: taxed like the goods, split by the lines.
   The engine serves every answer.
5. **A coupon lowers the taxable value, split across lines?** Yes, by the largest remainder, cut to the order.
6. **A rate that changes between ordering and invoicing?** Recommended: the order keeps the rate of the day it was placed, and the invoice prints the order's numbers.
   The law's rule for a change of rate (section 14 of the CGST Act) can ask for the new rate for goods paid before the change and shipped after it, so the CA says what to do on such a day.
7. **UTGST?** Already answered: no, the shop is in Uttar Pradesh.
   The engine refuses a shop in a union territory that charges UTGST rather than print the wrong tax.

## What later tickets must do

- **#131 (checkout quote):** build the lines from current catalog prices times the quantity, with each version's rate, call `TaxEngine.order`, and return the taxed lines and sums as they are.
  Get the place of supply from the address's state and the shop's state from the store's settings, through `Supply.of`.
- **#132 (delivery fee) and #134 (cash on delivery):** tax a fee with `line`, or `split` and `line`, as the CA answers question 4.
- **#133 (placing an order):** store each `TaxedLine` in `order_items` as it is, with the checks `taxable + cgst + sgst + igst = line total` and "IGST, or CGST and SGST".
  Store the rate and the place of supply on the order.
- **#154 (tax settings, built 2026-12-25):** the shop's state is a setting, `UTTAR_PRADESH` in a new shop. The settings and `Supply.of` both refuse a union territory that charges UTGST, by the one list in `IndianState.chargesUtgst()`.
- **#156 (invoice) and #157 (credit notes):** print and reverse the stored values, never work them out again.
- **#162 (coupons):** a coupon for only some lines calls `discountShares` on those lines.

## What is cut

- Building the quote and storing the results (#131, #133).
- The delivery fee and its tax (#132), and the cash on delivery fee (#134).
- Invoices, their numbers and their rounding to whole rupees, if the CA wants one (#155, #156).
- The shop's tax settings and their page (#154).
- UTGST, invoices for businesses with a GSTIN, and e-invoicing (E20).

## Open questions for the owner

The seven questions above, on #130, for the owner and the chartered accountant.
