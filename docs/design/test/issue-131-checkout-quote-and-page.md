# Test plan: E12-02 Checkout quote and checkout page

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-22), every row passed.**
Ticket: #131 (E12-02).
Design: [../low-level/issue-131-checkout-quote-and-page.md](../low-level/issue-131-checkout-quote-and-page.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with the stand-in for the API (`standInApi()`) in place of the real one.
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **axe:** a library that looks for accessibility mistakes in a page, such as a field without a name.
- **IDOR (insecure direct object reference):** reading somebody else's data by sending another id.
- **Fixture:** made-up data that a test starts with.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every amount is compared as a whole number of paise, exactly, never with a tolerance.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `api/order/src/test/java/com/polluxkart/order/internal/PricingTest.java`, `ChargeTest.java`, `TaxEngineStaysPureTest.java` | `./mvnw -B test -pl order -am` in `api/` |
| Integration | `api/app/src/test/java/com/polluxkart/order/CheckoutQuoteTest.java`, and one line in `WhoMayCallWhatTest` | `./mvnw -B test -pl app -am` |
| Component | `web/src/app/(shop)/(store)/checkout/Checkout.test.tsx` and `page.test.tsx`, `web/src/lib/checkout.test.ts`, the address form, the cart's page and the drawer | `pnpm test` in `web/` |
| Lint rule | `web/tests/lint.test.ts` | `pnpm test` |
| Browser | `web/e2e/checkout.spec.ts`, and one step in `cart-drawer.spec.ts` | `make ci-e2e` |

`make ci` runs them all.

## The flow

`POST /api/v1/checkout/quote` with `{addressId, paymentMethod}`: every amount of the order that the shopper's cart would make, delivered to one of their addresses, and what stops it.

## The rules of the quote, with plain numbers (`PricingTest`, `ChargeTest`)

The worked example is the engine's: inside Uttar Pradesh, two of ₹59,000 at 18% and one of ₹999 at 18%.

| Id | Case | Expected |
|---|---|---|
| P1 | Within the state | Total 11899900; taxable 10084661; CGST 907620 and SGST 907619; each line's numbers are the engine's |
| P2 | The same to Karnataka | IGST 1815239, no CGST or SGST |
| P3 | The directory puts the pincode in Karnataka, and the address says Uttar Pradesh | Taxed as Karnataka (IGST), and `STATE_DOES_NOT_FIT` |
| P4 | The directory does not know the pincode | Taxed by the address's state, and `UNKNOWN_PINCODE` |
| P5 | An area not delivered to, and one not decided yet | `NOT_DELIVERED` for both |
| P6 | Cash on delivery, with and without the area offering it, and online either way | `CASH_NOT_OFFERED` only for cash where it is not offered; `cashOnDelivery` as the area says |
| P7 | A line not on sale between two on sale, and lines short of stock and out of stock | Each in its place; the line not on sale has no price; the lines after it keep their own tax; `LINES_TO_CHANGE` |
| P8 | A version on sale that inventory does not name | Out of stock |
| P9 | A version that catalog does not know | Left out, as the cart leaves it out |
| P10 | An empty cart | Every sum 0, and `EMPTY_CART` |
| P11 | Every problem at once | In the order of the list |
| P12 | A delivery fee of ₹49 | In the total, its taxes in the sums, and taxable value plus tax still equal to the total |
| P13 | 0, 1, 2 and 3 units for a quantity of 2 | Out of stock, short of stock, in stock, in stock |
| P14 | A line with a price but not on sale, or on sale without one | Refused when it is made |
| P15 | A discount of ₹500 on the worked example, as coupons will hand the engine one (#162) | 49580 paise off the phones and 420 off the case; total 11849900, taxable 10042288, CGST 903807, SGST 903805 |
| C1 | No fee | No tax |
| C2 | ₹49 with one line at 18% | Taxable 4153, CGST 374, SGST 373 |
| C3 | ₹49 with lines at 18% and 5% | Split by their amounts, each share at its line's rate: taxable 4226, CGST 338, SGST 336; or IGST 674 |
| C4 | A fee without a line on sale | Refused |
| C5 | A fee whose parts do not add up | Refused, with the numbers in the message |
| C6 | `Pricing`, `Quote` and `Charge` | No `double`, `float`, `BigDecimal` or clock (`TaxEngineStaysPureTest`) |

## The quote over HTTP (`CheckoutQuoteTest`)

Each test makes its own shopper with an account and addresses, its own products through the admin pages, and its stock through receipts.
The pincodes come into the directory through the import that admins use, and the delivery areas through the admin pages, so no test writes SQL.
The phone costs ₹29,999 at 18%, the cover ₹29,999 at 5%, and the cart holds two phones and one cover.

| Id | Case | Expected |
|---|---|---|
| Q1 | Delivery inside Uttar Pradesh (acceptance 1) | Phones: amount 5999800, taxable 5084576, CGST and SGST 457612 each; cover: 2857048 with 71426 and 71426; total 8999700, taxable 7941624, CGST 529038, SGST 529038; HSN codes and rates of the products; the district, the state and 2 to 4 days |
| Q2 | Delivery to Karnataka | IGST 1058076, no CGST or SGST |
| Q3 | The price changed after the phone went into the cart (acceptance 1) | Today's price, never the one that the cart remembers |
| Q4 | Another shopper's address, and an id that exists nowhere (acceptance 2) | 404 `delivery_address_not_found` for both, the same body but for the request id |
| Q5 | No session (acceptance 3) | 401 `unauthenticated` |
| Q6 | A field missing; an unknown payment method or an id that is no id | 400 `validation_failed`; 400 `malformed_body` |
| Q7 | Asked twice | The same answer, nothing in the database changed, and `Cache-Control` says `no-store` |
| Q8 | A guest cart from before sign-in, before and after the cart is read | Only the account's own cart, until a read of the cart merges the other |
| Q9 | A line not on sale, one out of stock, one short of stock | The stock of each in words, the lines on sale priced, and `LINES_TO_CHANGE` |
| Q10 | An empty cart | Every sum 0, and `EMPTY_CART` |
| Q11 | An address whose state does not fit its pincode | Taxed by the pincode, and `STATE_DOES_NOT_FIT` |
| Q12 | A pincode that the directory does not know | `UNKNOWN_PINCODE` |
| Q13 | Cash where admins offer it, and where they do not | `cashOnDelivery` true and no problem; false and `CASH_NOT_OFFERED` |
| Q14 | An area that is not delivered to | `NOT_DELIVERED` |
| Q15 | A cart of 10 lines against a cart of 1 (acceptance 5) | The same number of database queries in each schema, and the same calls to other services: one each of `addressOf`, `linesOf`, `versions`, `available` and `deliveryEstimate` |
| Q16 | The address in the list of who may call what | Signed-in shoppers only |

The calls to other services are counted by a test aspect, `ServiceCalls`, which notes every call of a method of an `*Api` interface.

## The page (`Checkout.test.tsx`, `page.test.tsx`, `checkout.test.ts`)

Every fixture is typed against the API's own schema, `components['schemas']['CheckoutQuoteView']`, with `satisfies`.

| Id | Case | Expected |
|---|---|---|
| W1 | A quote inside the state (acceptance 4) | Every amount of the fixture as text from `formatPaise`, "Inclusive of GST: CGST ... and SGST ...", "Free" for the delivery, the days of delivery |
| W2 | A cart of ten lines against one of two | The same requests: one read of the cart, the CSRF token, one quote |
| W3 | To another state | "Inclusive of GST: IGST ...", and that state's days |
| W4 | A quote with a fee and a discount | Both shown as they came |
| W5 | Another address chosen | A new quote for it, and `?address=` in the address of the page |
| W6 | Cash on delivery where the quote offers it | The choice appears, a new quote asks for cash, `&pay=cash` in the address of the page, and "You pay ... in cash when the parcel comes" |
| W7 | Cash chosen where it is not offered | The choice stays in sight and checked, and the problem says to pay online |
| W8 | Every problem | Its sentence, with "Change your cart" or "Correct the address" where it can be put right |
| W9 | The drawer changes the cart | A new quote |
| W10 | Two equal answers of the cart: the header's and the page's at once, and the drawer's after the quote | One quote |
| W11 to W16 | The states | Boxes while waiting; "Your cart is empty" with no quote asked; the same when the quote finds the cart empty; "Where shall we deliver?" for an empty book; the failed quote and the failed cart, each with its reference and "Try again"; the sentence for an address gone from the book |
| W17 | The page on the server | Reads the address book once, with the visitor's cookie; a stranger goes to sign in and back to `/checkout`; a failure shows its reference |
| W18 | The choices in the address of the page | An unknown address gives way to the default one; written and read back the same; online unless `pay=cash` |
| W19 | The words of the page | The days as on the page of a product; why a line cannot be ordered, never how many units there are; "nobody decided yet"; the pincode where the directory knows no district |
| W20 | The address form, sent from the checkout | After saving, a new or a corrected address leads to `/checkout?address=<id>`; otherwise to the address book |
| W21 | The cart's page and the drawer | "Go to checkout" leads to `/checkout` |
| W22 | The title of the page | "Checkout \| PolluxKart", in the test of every title |
| W23 | Another address chosen while the quote of the first is on its way, and the first answer comes back last | The quote of the address chosen last stays |
| L1 | The lint rule (acceptance 4) | Refuses `+`, `-`, `*`, `/`, `%`, a compound assignment and `++` on a name that ends in `Paise` or `paise`; allows comparisons and counts; allows `src/lib/format.ts` |

## In real browsers (`checkout.spec.ts`)

One test, at the size of a phone, of an iPhone and of a laptop (acceptance 6).
The made-up pincodes come in with `make pincodes`.
Admins give a city of Uttar Pradesh 2 days with cash, Ladakh no delivery, and everywhere else 5 to 7 days without cash.
A shopper with addresses in that city and in Goa has two chargers of ₹9,999 in the cart.

1. From the cart's page, with the keyboard alone, to "Go to checkout".
2. Total ₹19,998, "Inclusive of GST: CGST ₹1,525.27 and SGST ₹1,525.27.", "Free", and "in 2 days"; axe finds nothing serious.
3. The arrow keys choose Goa: IGST ₹3,050.54, 5 to 7 days, no cash on delivery, and the id of the address in the address of the page.
4. Back to the city: cash on delivery appears and is chosen with the keyboard; "You pay ₹19,998 in cash when the parcel comes."; `&pay=cash`; axe finds nothing serious.
5. A reload keeps both choices.
6. "Add a new address" leads to the address form, which is filled with the keyboard for Ladakh, and leads back to the checkout with that address chosen and "We do not deliver to ... yet."; axe finds nothing serious.
7. The areas are put back as a new shop has them, also when the test fails.

`cart-drawer.spec.ts` also checks that the drawer's "Go to checkout" leads to `/checkout`.

## Seen failing

Each mistake was planted in the code alone, and the tests of the quote, or of the page, ran.
The code without a mistake passed each time.

**The quote: 30 mistakes, 28 noticed.**

| Mistake | Noticed by |
|---|---|
| Taxed by the address's state, never the directory's; always inside the shop's state | P3; P2 and P4 |
| The price of one, not times the quantity | 4 tests, among them P1, P7 and P12 |
| The MRP in place of the price | 4 tests, among them Q1, Q3 and Q9 |
| One rate of 18% for every line | Q1 and Q2 |
| A line not on sale takes the tax of the line after it | P7 |
| Short of stock passes; none left is only short | P13 and P7; P8, P13 and P7 |
| A line to change, an empty cart, an unknown pincode, a state that does not fit, a choice of cash where it is not offered: each not a problem any more | 2 tests each, among them P11 |
| An area not decided yet takes orders; cash everywhere | P5; P6 and P11 |
| The total without the fee; the CGST without the fee's; SGST taken from CGST | P12; P12; P12 and P1 |
| The total before the discount | P15, written when this mistake went unnoticed |
| The units of lines not on sale counted too | P7 |
| The fee at the first line's rate, always inside the state, or untaxed | C3; C3; C2 and C3 |
| Somebody else's address used | Q4 |
| Catalog asked once for each line | Q15 |
| The MRP as the price of one in the answer; an HSN code for a line not on sale | Q1 and Q3; Q9 |
| Catalog forgets the rate | 11 tests of the quote over HTTP |

**Not noticed, and cannot be, until another ticket gives them something to change:**

- **The fee is never passed on to the rules of the quote.** It is zero until #132, so passing zero changes nothing.
  #132 tests the fee that it adds through the quote.
- **Inventory asked for the stock of the versions not on sale too.** Still one call, and the answer for those lines is never read.

**The page: 31 mistakes, all noticed.**

| Mistake | Noticed by |
|---|---|
| The total shows the goods; a line's amount shows its price of one; CGST shown twice; no days of delivery | W1 |
| No discount shown; delivery always "Free" | W4 |
| Always CGST and SGST | W3 |
| The sentence about cash with problems too; cash vanishes where it is not offered | W7 |
| Cash always offered | W6 |
| The choice not in the address of the page; cash left out of it; `pay` with any word is cash; an unknown address takes the last one | W5, W18 and up to 6 tests |
| The quote not asked again for another cart | 3 tests, among them W1 |
| An older answer kept | W23, written when this mistake went unnoticed |
| Every equal answer of the cart quoted anew | W10, made to read the cart again after the quote when this mistake went unnoticed |
| An empty cart quoted; a cart read before the page started taken; the cart not read by the page | W12; W12; 18 tests |
| No "Try again" for the quote; its failure not shown | W15 |
| An empty cart in the quote shows the checkout | W13 |
| Short of stock, lines to change, not decided, cash not offered, a state that does not fit: each in wrong words or without its way | W19 |
| The address form never leads back, or without the address | W20 |
| The page reads only the default address | W17 |

The results are kept outside the repository, with the lists of mistakes (`m131.py`, `m131w.py`).

## What the user gets when something fails

| Fails | The shopper gets |
|---|---|
| The address book, on the server | The page "That did not work", with its reference (W17) |
| The cart, in the browser | "That did not work" with "Try again", in place of the checkout (W16) |
| The quote: catalog, inventory or the database does not answer | "That did not work" in the place of the sums, with "Try again"; the choices stay (W15) |
| The address deleted in another tab | "This address is not in your address book any more" (W16, Q4) |
| A session that ended before the page opens | Sent to sign in and back (W17) |

## Not covered, and why

- **Placing the order, its idempotency key and `price_changed`:** #133.
- **A slow quote:** the page keeps the last answer and shows that it is working; no test waits on a clock, because the stand-in answers at once.
- **A session that ends while the page is open,** such as by signing out in another tab: the quote's place says "Please sign in to go on.", the sentence that W15 shows for every code; no test of its own.
- **Two quotes at once for one shopper:** a quote saves nothing, so two at once cannot disagree but by what changed in between.
- **The content security policy of the page:** the same as every page, tested by #73; Razorpay's addresses join with #138.
- **Lighthouse on `/checkout`:** a page of one signed-in visitor, which the speed test does not open; its first-load scripts are measured by `pnpm test` with every page.
