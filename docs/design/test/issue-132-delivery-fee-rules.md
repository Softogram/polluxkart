# Test plan: E12-03 The delivery fee

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-22), every row passed.**
Ticket: #132 (E12-03).
Design: [../low-level/issue-132-delivery-fee-rules.md](../low-level/issue-132-delivery-fee-rules.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with the stand-in for the API (`standInApi()`) in place of the real one.
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **Boundary table:** one test that runs the same rule for many values side by side, here exactly at the amount, one paisa below it and one paisa above it.
- **Fixture:** made-up data that a test starts with.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every amount is compared as a whole number of paise, exactly, never with a tolerance.
The rule is one row that every test of the shop shares, so each test that changes it puts it back as a new shop has it, also when it fails.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `api/order/src/test/java/com/polluxkart/order/internal/DeliveryFeeRuleTest.java`, `PricingTest.java`, `TaxEngineStaysPureTest.java` | `./mvnw -B test -pl order -am` in `api/` |
| Integration | `api/app/src/test/java/com/polluxkart/order/DeliveryFeeTest.java`, `CheckoutQuoteTest.java`, and the sweep of `WhoMayCallWhatTest` | `./mvnw -B test -pl app -am` |
| Component | `web/src/app/admin/delivery-fee/`, `web/src/lib/delivery-fee.test.ts`, the checkout's `Checkout.test.tsx`, the history's `words.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/delivery-fee.spec.ts` | `make ci-e2e` |

`make ci` runs them all.

## The rule (`DeliveryFeeRuleTest`)

| Id | Case | Expected |
|---|---|---|
| F1 | ₹49, free from ₹500 (50000): goods of 0, 1, 49999, 50000, 50001 and ₹10 crore | 0, 4900, 4900, 0, 0, 0 |
| F2 | ₹49 with no "free from": goods of 0, 1, 50000 and ₹10 crore | 0, 4900, 4900, 4900 |
| F3 | A fee of 0, with and without "free from" | 0 for all goods |
| F4 | The edges that the rule takes: a fee of 0 and of 1000000, "free from" of 1 and of 100000000 | Made |
| F5 | The edges that it refuses: a fee of 1000001, "free from" of 0 and of 100000001, no fee | Refused when it is made |
| F6 | "Free from" told to the shopper | Only when the rule charges a fee |
| F7 | A new shop's rule | A fee of 0, no "free from" |
| F8 | `DeliveryFeeRule` | No `double`, `float`, `BigDecimal`, clock or framework (`TaxEngineStaysPureTest`) |

## The rule in the quote (`PricingTest`)

The worked example of #131: inside Uttar Pradesh, two of ₹59,000 at 18% and one of ₹999 at 18%, goods 11899900.

| Id | Case | Expected |
|---|---|---|
| P12 | ₹49, free from one paisa more than the goods | Fee 4900 in the total (11904800), its taxes in the sums, taxable value plus tax equal to the total |
| P16 | ₹49, free from exactly the goods, and from one paisa less | Fee 0 both times, total 11899900 |
| P17 | ₹49, and an empty cart; and only a line not on sale | Fee 0 (no `Charge` to tax), total 0, the problems as before |
| P18 | ₹49, free from the goods with a line short of stock counted | Free, as the line counts in the total |
| P19 | "Free from" in the quote | 50000 with a fee of ₹49; none with a fee of 0 |

## Over HTTP (`DeliveryFeeTest`, `CheckoutQuoteTest`)

Each test makes its own shopper, address, products and stock through the admin pages, as #131's tests do.
One phone costs ₹29,999 at 18% (2999900).

| Id | Case | Expected |
|---|---|---|
| D1 | A new shop's rule, read by an admin | `feePaise` 0, `freeFromPaise` null, and a version |
| D2 | An admin sets ₹49 free from ₹50,000, and a shopper in Lucknow asks for one phone (acceptance 1) | 204; read back the same; the quote's fee 4900 with taxable 4153, CGST 374, SGST 373; total 3004800; `freeFromPaise` 5000000 |
| D3 | The same rule with "free from" at the phone's price, one paisa above it and one paisa below it (acceptance 1) | Free; 4900; free |
| D4 | The rule changes between two quotes (acceptance 3) | The first quote's fee 0, the next 4900 with a total 4900 higher, then 0 again after putting it back |
| D5 | Two admins save at once with the same version | One 204 and one 409 `concurrent_update`; one audit entry; the rule is the one of the 204 |
| D6 | A save with an old version | 409 `concurrent_update`; the rule and the history unchanged |
| D7 | A save that changes nothing | 204; the same version; no audit entry |
| D8 | Each change writes one audit entry (acceptance 4) | `DELIVERY_FEE_CHANGED`, by that admin, with each part that changed before and after |
| D9 | A fee of -1 or 1000001, no fee, "free from" of 0 or 100000001 | 400 `validation_failed`, naming the field; the rule unchanged |
| D10 | A fee of 49.5 or "4900"; no `version` | 400 `malformed_body`; 400 |
| D11 | A stranger, and a shopper (acceptance 4) | 401 `unauthenticated`, 403 `forbidden`, for both addresses; also in the sweep |
| D12 | The database, as the running shop | May not add a second row or delete the first; refuses a fee or a "free from" out of range by its rule's name |
| D13 | To Karnataka with the fee | The fee's GST is IGST 747 |
| D14 | An empty cart with the fee | Fee 0, total 0 |
| D15 | One quote, with a cart of 1 line or of 10 | Exactly one query of the schema `orders` |
| Q1 | The quote of #131 in a new shop | Fee 0 and `freeFromPaise` null, as before |

## The pages (component tests)

Every fixture is typed against the API's own schema with `satisfies`.

| Id | Case | Expected |
|---|---|---|
| W1 | The rule in words: free; ₹49 for every order; ₹49 below ₹500 | "Delivery is free for every order."; "Every order pays ₹49 for delivery."; "Orders below ₹500 pay ₹49 for delivery. Orders of ₹500 or more are delivered free." |
| W2 | The page shows the rule and a form with its amounts | The words, "49" and "500" in the fields |
| W3 | A change is sent | First the question with both rules in words; "Save it" sends `{feePaise: 4900, freeFromPaise: 50000}` with the page's version, then "Saved." and the new rule; "Go back" sends nothing |
| W4 | "Free from" left empty | Sends null |
| W5 | Nothing changed | Sends without asking |
| W6 | 409 `concurrent_update` | The sentence that somebody else saved first, and what was typed stays |
| W7 | 400 `validation_failed` on a field | The sentence at that field |
| W8 | The page cannot read the rule | "That did not work" with its reference |
| W9 | The checkout with a fee and "free from" | "₹49" on the delivery line, "Free delivery on orders of ₹500 or more." under it, the total as the quote has it |
| W10 | The checkout free by "free from" | "Free", and the same sentence |
| W11 | The checkout with no "free from" | No sentence |
| W12 | The history of changes | "Delivery fee changed", the fee and "free from" in rupees, "none" for no "free from", and a link to the page |
| W13 | The admin menu and the title | "Delivery fee" in the menu; "Delivery fee \| PolluxKart" in the test of every title |

## In real browsers (`delivery-fee.spec.ts`)

One test, at the size of a phone, of an iPhone and of a laptop.

1. An admin opens "Delivery fee" from the admin menu; axe finds nothing.
2. Sets ₹49, free from ₹1,500, answers the question with "Save it", and reads "Saved." with the rule in words.
3. A shopper with one charger of ₹999 in the cart and an address where the shop delivers opens the checkout: delivery ₹49, total ₹1,048, "Free delivery on orders of ₹1,500 or more."; axe finds nothing.
4. With two chargers: delivery "Free", total ₹1,998.
5. The rule and the areas are put back as a new shop has them, also when the test fails.

## What the user gets when something fails

| Fails | The person gets |
|---|---|
| The database, when the quote reads the rule | The quote fails, and the checkout says "That did not work" with "Try again", as when another part of the quote fails (#131) |
| The database, when an admin reads the page | "That did not work" with its reference (W8) |
| Somebody else saved first | 409, and the sentence; nothing is lost of what was typed (W6) |

## The reachability check

The one new write is the change of the rule.
D2 sends `PUT /api/v1/admin/checkout/delivery-fee` as an admin through every filter, then reads the row back through the API and the quote.

## Not covered, and why

- **409 `price_changed` when the rule changed between the quote and the order:** there is no order yet. #133 tests it.
- **The fee on the invoice:** #156.
- **A fee by area or by weight:** not built, until the owner asks.

## Seen failing

Each mistake was planted in the code alone, and the tests of the rule, the quote or the pages ran.
The code without a mistake passed each time.
The browser test failed once for a reason of its own: the admin's page had no context of its own, so axe refused to look at it. It has one now.

**The API: 26 mistakes, 25 noticed.**

| Mistake | Noticed by |
|---|---|
| Free only above the value, not at it | F1, P16, P18 |
| Free one paisa below the value | F1, P12 |
| The value never makes delivery free | F1, P16, P18 |
| Nothing to deliver pays the fee | F1, F2, P17 |
| A fee above ₹10,000 is taken by the rule | F5 |
| The fee is not charged in the quote | P12 |
| The quote never reads the rule | D2, D4, D15 and 2 more |
| The rule is kept after the first read | D4, D7, D15 and 7 more |
| The value is told when delivery is free anyway | F6, P19 |
| The value is never told to the checkout | D2 |
| No version compared | D5, D6 |
| No lock on the row | D5 |
| The version never grows | D2, D6, D7 and 1 more |
| Only the fee is saved, not "free from" | D2, D7, D15 and 2 more |
| A save that changes nothing counts as a change | D7 |
| No history entry | D2, D6, D7 and 1 more |
| An unchanged fee written into the history | D7 |
| No most for the fee in the API; no fee needed; "free from" of 0 taken | D9, each |
| The database takes any fee, or "free from" of 0 | D12, each |
| The running shop may delete the rule, or a second rule may stand | D12, each |
| The admin address at an address for shoppers | D1, D4, D15 and 13 more |

The one left: **comparing the value with the goods before the discount.**
Every discount is zero until coupons arrive (#162), so the two values are always equal and no test can tell them apart.
#162 adds a row where the discount takes the goods below the value.

**The pages: 26 mistakes, all noticed.**

| Mistake | Noticed by |
|---|---|
| The rule in words: "free from" read from the fee, a fee of 0 as a fee, no "free from" as free | W1 |
| A rule with "free from" missing taken as different from one with it empty; "free from" not compared | W5 |
| No sentence at the checkout; the sentence outside the list of sums | W9, W10 |
| Other words in the sentence; a sentence with no value | W9 to W11 |
| No question; going back still saves; always a question | W3; W3; W5 |
| An empty "free from" sent as 0 | W4 |
| Rupees sent as paise; a newer version sent; the old rule in "Saved." | W3 |
| No refresh after saving | W3 |
| No fee needed; any text taken as a fee | The form's own check, which refuses before the question, beside W7 |
| The form shows no "free from"; the page shows a fee of 0 | W2 |
| The page throws when the rule does not come | W8 |
| The history in paise; no word for no "free from"; no link to the page | W12 |
| Not in the admin menu | W13 |

