# Test plan: E12-01 GST tax engine

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-21), every row passed.**
Ticket: #130 (E12-01).
Design: [../low-level/issue-130-gst-tax-engine.md](../low-level/issue-130-gst-tax-engine.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
  All tests of this ticket are unit tests.
- **Table test:** one test that runs once for each row of a table (`@ParameterizedTest`).
- **Generated test:** a test that makes many inputs itself, from a fixed seed, so every run checks the same numbers.
- **Oracle:** a second, independent way to work out the expected answer, here Java's exact decimals (`BigDecimal`) and big integers (`BigInteger`).
  The engine itself may use neither.
- **ArchUnit:** a library that reads the compiled classes and fails a test when code breaks a rule about what it may use.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every amount is compared as a whole number of paise, exactly, never with a tolerance and never as a `double`.

## Where the tests are

`api/order/src/test/java/com/polluxkart/order/internal/`, run by `./mvnw -B test -pl order -am` in `api/`, and by `make ci-api` with everything else.
They start no program and need no Docker.

## One line (`TaxEngineTest`)

| Id | Case | Expected |
|---|---|---|
| T1.1 | Example A: ₹1,18,000 at 18%, inside Uttar Pradesh and to another state | Taxable 10000000, CGST and SGST 900000 each, or IGST 1800000 |
| T1.2 | Example B: ₹999 at 18%, both ways | Taxable 84661, CGST 7620 and SGST 7619, or IGST 15239 |
| T1.3 | ₹499 at 5%, ₹1,400 at 40% both ways | 47524 with 1188 and 1188; 100000 with 20000 and 20000, or IGST 40000 |
| T1.4 | A rate of 0, both ways | All goods, no tax |
| T1.5 | 1 paisa at 18% and at 40%, 2 paise at 18%, nothing | All goods, no tax |
| T1.6 | ₹1 at 18% (84.75 up) and 17 paise at 18% (14.41 down) | 85 with CGST 8 and SGST 7; 14 with 2 and 1: the nearest paisa |
| T1.7 | Exactly half a paisa: 14 paise at 12%, 16 paise at 28%, ₹999.18 at 12% | Up: 13, 13 and 89213 |
| T1.8 | The largest amount that fits, at 18% | Worked out exactly: taxable 390820849019269 |
| T1.9 | One paisa more than that, and the largest `long` at 0% | `ArithmeticException`, never a wrapped number |
| T1.10 | Every row | Taxable value plus tax equals the amount, to the paisa |
| T1.11 | A line with a discount of 42867 on 299900 at 18% | The whole `TaxedLine`: 217825, 19604, 19604, no IGST |
| T1.12 | A discount as large as the line, and one paisa larger | Nothing to tax; refused, naming both amounts |
| T1.13 | A rate of -1, 4001, and the smallest and largest `int` | Refused, naming the rate |
| T1.14 | Rates of 0, 1, 500, 1800 and 4000 | Accepted |
| T1.15 | A missing amount, rate, discount or supply | Refused |

## A whole order (`TaxEngineTest`)

| Id | Case | Expected |
|---|---|---|
| T2.1 | The worked example: ₹2,999 at 18% and ₹499 at 5%, a coupon of ₹500, inside the state | Shares 42867 and 7133; taxable 217825 and 40730; CGST 19604 and 1019; SGST 19604 and 1018; the order 349800, 50000, 299800, taxable 258555, tax 41245, CGST 20623, SGST 20622 |
| T2.2 | The same order to another state | IGST 39208 and 2037, 41245 for the order, no CGST or SGST |
| T2.3 | Three lines without a discount | Each line as it is alone, and the sums |
| T2.4 | Two lines of ₹999 at 18% | Each keeps its own odd paisa: CGST 15240, SGST 15238 |
| T2.5 | A discount of ₹50 on lines of ₹10 and ₹1 | Cut to ₹11: every line pays nothing, no tax |
| T2.6 | No lines, a discount of ₹5 | Nothing |
| T2.7 | Two lines whose sum is more than a `long` | `ArithmeticException` |
| T2.8 | An order of ₹3 crore with a discount as large | Works: the size up to which an order always works |

## The split of a discount (`DiscountSplitTest`)

| Id | Case | Expected |
|---|---|---|
| T3.1 | The worked example: 50000 on 299900 and 49900 | 42867 and 7133: the left paisa goes to the larger remainder, line 2 |
| T3.2 | 100 and 200 paise on three lines of 100 | 34, 33, 33 and 67, 67, 66: equal remainders go to the first lines |
| T3.3 | 3 on lines of 2, 5, 2 | 1, 2, 0: equal remainders go by order, not by size |
| T3.4 | 7 on lines of 1, 2, 3, 4 | 1, 1, 2, 3: the largest remainder, not the largest line |
| T3.5 | 1 on two lines of 1 | 1 and 0 |
| T3.6 | One line | It takes the whole discount |
| T3.7 | As large as the lines, and larger | The lines, exactly |
| T3.8 | 1000 on lines of 100000 and 500 | 995 and 5: larger than the small line, which still keeps its share below itself |
| T3.9 | No discount; a line of nothing; lines of nothing | Zeros; the line of nothing gets nothing |
| T3.10 | A discount on no lines | No shares |
| T3.11 | A fee split without a cut: 5000 on 100 and 300; 5000 on 30; 1000 on 1 and 2; 1 on four lines of 1 | 1250 and 3750; 5000; 333 and 667; 1, 0, 0, 0 |
| T3.12 | Nothing across nothing | No shares, or zeros |
| T3.13 | 100 paise across no lines, or lines of nothing | Refused |
| T3.14 | ₹4 crore times ₹4 crore, and lines whose sum is more than a `long` | `ArithmeticException` |
| T3.15 | The same lines and discount 100 times | The same shares every time, adding up to the discount |

## Generated (`TaxEngineGeneratedTest`)

| Id | Case | Expected |
|---|---|---|
| T4.1 | Every rate from 0 to 4000, each with the amounts 0 to 30 paise, 30 amounts up to ₹1 lakh and 10 up to ₹1,000 crore: 284,071 lines | The taxable value equals the oracle's, rounded half up; it is the same both ways; goods and tax add up to the amount; CGST is SGST or one paisa more; no IGST inside the state, all IGST to another |
| T4.2 | 20,000 discounts on 1 to 12 lines, some of nothing or a few paise, from nothing to a fifth more than the lines | One share per line; the shares add up to the discount cut to the lines; each share is its exact share rounded down or one paisa more, and never more than its line; a line that got a left paisa has a larger remainder than every line that did not, or an equal one and comes first |
| T4.3 | 5,000 orders of 1 to 10 lines at eight rates, both ways, a quarter without a discount | The order's sums equal its lines'; taxable plus tax is what the shopper pays; each line equals the same line taxed alone with its share |

## The place of supply (`SupplyTest`)

| Id | Case | Expected |
|---|---|---|
| T5.1 | A shop in Uttar Pradesh, to every state and territory | Inside the state only for Uttar Pradesh |
| T5.2 | From Uttar Pradesh to Chandigarh and to Delhi | Between states |
| T5.3 | A shop in each state and territory | Refused, naming UTGST, for exactly the five territories without a legislature; Delhi, Puducherry and Jammu and Kashmir work like a state |
| T5.4 | A missing state | Refused |

## The records' own rules (`TaxedLineTest`)

| Id | Case | Expected |
|---|---|---|
| T6.1 | A line that adds up, with a discount | Accepted, with what the shopper pays and its tax |
| T6.2 | A line whose parts make one paisa more than the shopper pays | Refused, naming both sums |
| T6.3 | A line with IGST and CGST together | Refused |
| T6.4 | A discount larger than the line, and a missing part | Refused |
| T6.5 | An order of a line inside the state and one to another state, both ways | Refused, naming the kind of sale |
| T6.6 | A line without tax | Fits either kind of sale |
| T6.7 | A change to the list that an order was made from | The order keeps its own copy |

## Pure (`TaxEngineStaysPureTest`)

| Id | Case | Expected |
|---|---|---|
| T7.1 | The engine's classes, found in the compiled module | All six are found, so the rules below test something |
| T7.2 | What they use | Only `java.lang`, `java.util`, the shared kernel and their own package |
| T7.3 | A clock, a database or a framework | None: no `java.time`, `System`, `Thread`, `Runtime`, `java.sql`, Spring or Jakarta |
| T7.4 | Fractions | No `double`, `float` or `BigDecimal` in a field, parameter or result, and no call to a method with one |
| T7.5 | Each rule against a class that breaks it: `Math.round`, a `double` field, `BigDecimal`, `Instant.now()`, `System.currentTimeMillis()`; and against one that does not | Each is refused; the one in whole numbers passes |

## Seen failing

Each mistake was planted in the code alone, and the six test classes ran.
45 of 46 were noticed, and the code without a mistake passed.

| Mistake | Noticed by |
|---|---|
| The taxable value rounded down, or up | `taxesALine`, `everyRateRoundsToTheNearestPaisaAndAddsUpToThePrice`, the worked example and 4 more |
| Exactly half a paisa goes down | `taxesALine` (T1.7) and `everyRateRoundsToTheNearestPaisaAndAddsUpToThePrice` only |
| Rounded with a `double` and `Math.round` | `neverWorksWithFractions`, `refusesAnAmountTooLargeToWorkOutRatherThanWrappingRound`, and `taxesALine` at the largest amount |
| Multiplied without a check | `refusesAnAmountTooLargeToWorkOutRatherThanWrappingRound` |
| The rate taken off the price, tax added on top | 8 and 11 tests |
| The clock read | `neverReadsAClock`, `usesOnlyPlainJavaAndTheSharedKernel` |
| The odd paisa to SGST, all the tax as CGST, the odd paisa lost, IGST inside the state, halves to another state | 5, 6, 9, 9 and 5 tests |
| States the other way round, every sale inside the state | 3 tests of `SupplyTest` |
| No refusal of UTGST, Chandigarh forgotten, Delhi refused, refused only inside the territory | `refusesAShopOnlyWhereUtgstReplacesSgst` |
| Left paise to the smallest remainder, to the largest line, all to the first line, dropped, one too many; equal remainders to the last line | `splitsADiscount`, `everyDiscountSplitKeepsItsRules` and up to 8 more |
| The discount not cut to the lines, or not shared, or each share rounded to the nearest | 5, 5 and 3 tests |
| An amount split across nothing; the split multiplied without a check | `refusesToSplitAnAmountAcrossLinesThatWeighNothing`; `refusesNumbersTooLargeToMultiplyRatherThanWrappingRound` |
| The first line's rate for every line; the order always inside the state | 4 tests; `everyOrderAddsUpToItsLines`, `theSameOrderToAnotherStateIsAllIgst` |
| The engine or a line letting a discount past the line | `refusesADiscountLargerThanTheLine` |
| A line that does not add up, a line with both kinds, an order of mixed lines, an order that shares its list | One test each, of `TaxedLineTest` |
| The order's CGST, net or tax summed from the wrong part | 4, 4 and 2 tests |
| A rate above 40% or below 0 accepted; the highest rate 28% | `refusesARateThatTheCatalogRefusesToo`; 4 tests |

**Not noticed, and cannot be: the sum `net x 20000 + divisor` without `Math.addExact`.**
Whenever the product fits into a `long`, the sum fits too: the largest multiple of 20,000 in a `long` lies 15,807 below its top, and the divisor is at most 14,000 at 40%.
So `multiplyExact` refuses first, and no input reaches an overflow of the sum.
The `addExact` stays as a guard for a higher rate one day.

## What the user gets when something fails

Nothing outside is called: no database, no network, no other service.
Every refusal is a mistake in the calling code, so a shopper would see "something went wrong on our side", and the log names the refusal.

## Not covered, and why

- **The quote, storing the lines, and the invoice:** #131, #133 and #156.
  Their tests show that what the engine gives is what is stored and printed.
- **The tax of the delivery and cash on delivery fees:** #132 and #134, after the chartered accountant answers.
  The engine taxes any amount at any rate, which T1 and T3.11 cover.
- **A reachability check:** the engine writes nothing.
- **Concurrency:** the engine keeps no state, so two calls at once cannot meet.
- **A chartered accountant's look at the numbers:** the rules are delegated choices until the owner and a CA answer on #130.
