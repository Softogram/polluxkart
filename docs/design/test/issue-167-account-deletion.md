# Test plan: E16-08 A shopper deletes their account

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-27).**
Ticket: #167 (E16-08).
Design: [../low-level/issue-167-account-deletion.md](../low-level/issue-167-account-deletion.md)

## Words used below

- **Papers:** the invoice, the credit note and the order behind them, which stay for 8 years.
- **Event:** a note such as "this account was deleted", written into the database together with the change. Others act on it afterwards, and it may come twice.
- **Listener:** the piece of code that acts on an event.
- **Promise:** a row in `orders.leaving_shoppers` that lets no order of a shopper begin for ten minutes.
- **Trigger:** a small program inside the database that runs by itself with a change.
- **Late payment:** a payment that the bank reports after the shop had cancelled the order.
- **CSRF token:** the secret that every change must carry, so another website cannot make it.
- **Testcontainers:** a library that starts a real PostgreSQL in Docker for the tests.
- **Stand-in API:** `standInApi()`, a pretend API in the website's tests that answers what the test says and counts every call.
- **axe:** a checker of accessibility that every browser test runs on each page through `look()`.
- **Planted mistake:** a small wrong change in the code, made on purpose, to see that a test notices it.

## Which orders stand in the way (`UnfinishedTest`)

Every status with every payment status, and with and without a refund that runs.

| Id | Case | Expected |
|---|---|---|
| U1 | `PENDING_PAYMENT`, `CONFIRMED`, `PACKED`, `SHIPPED`, `RETURN_REQUESTED` | `NOT_PAID`, three times `NOT_DELIVERED`, `COMING_BACK`, whatever the money does |
| U2 | `CANCELLED`, `RTO`, `RETURNED` | `MONEY_COMING_BACK` exactly while the shop owes money, and cash that nobody paid is not owed |
| U3 | `DELIVERED` | Nothing, unless a refund of it runs |
| U4 | A late payment whose shopper is gone (`LateRuleTest`) | `ACCOUNT_DELETED` for each payment of a cancelled order that would have come back, and the older reasons for all others |

## The deletion (`make ci-api`)

`AccountDeletionTest`, with Testcontainers, the clock that a test moves, and the inbox of `IdentityIntegrationTest`.

| Id | Case | Expected |
|---|---|---|
| D1 | A shopper with a name, an address, a cart, a wishlist, consents, two browsers, an open link to a new password, and a cancelled order with its invoice and credit note | 204. The old password and the link are refused, and both browsers are signed out. **Every row of every table of the shop is searched,** before and after: the email address stands nowhere, and the name, the phone number and the street only in the order and its papers. Those rows and the invoice's PDF are the same byte for byte. The account's row holds nothing personal. One last email, one entry in the audit log, one request `DELETE`. No line of the log holds the name, the phone number or the street. Another shopper, who has a row in each of these tables too, keeps every one of them as it was, and a guest keeps the cart |
| D2 | The same email address begins again | A new account with another number, no address and nothing in the way. The old browser stays signed out, and the new account can be deleted too |
| D3 | A wrong password, none, one that is too long, a body that is no JSON, and 10 guesses in 15 minutes, half of them on the page of the password | 400 with the code of each, then 429 `rate_limited`, also with the right password. Nothing changed, and the browser is still signed in. 16 minutes later the right one works |
| D4 | An account that only uses Google, exactly ten minutes after it signed in, and a second less after it signed in again | 409 `sign_in_again`, then 204. The same person at Google then gets a new account |
| D5 | An admin's account | 409 `account_is_admin`, and nothing changed. Once the right is taken away, it goes like any other |
| D6 | No session, and no CSRF token | 401 and 403 `csrf_invalid`, and nothing changed |
| D7 | Ten browsers of one shopper press at the same moment | 204 or 401 for each, in three rounds. One request is written down, one entry in the audit log, one email |
| D8 | The event comes a second time, and again after everything is done | Nothing more happens, and no second email. The address for the last email of somebody else still waits |
| D9 | The last email cannot be written | The cart and the wishlist go all the same. The address waits in `farewells`. The next try writes the email and deletes it |
| D10 | The address is on the list of those that get no email | No email, and the address leaves the list |
| D11 | An address in `farewells` that is a week old | `link_cleanup` deletes it, and not one that is younger |
| D12 | An address and a name are saved while the deletion is not finished yet | Both wait, then 401, and neither stays |
| D13 | An address was being saved first | The deletion waits for it, and deletes it too |
| D14 | Every table with a foreign key to `identity.users`, found in the database itself | Each has the trigger that refuses a row for a deleted account. Only `farewells` has not |
| D15 | A deleted row with a name, an address, a password, a number at Google or the role of an admin, an open one without an address, and a deleted row that changes | Refused by `users_deleted_keep_nothing` and `users_deleted_is_final` |
| D16 | The list of accounts, its count, and the page of the account, for admins | Without it, and 404 |
| D17 | An email about the account that was still to be written, such as "your password was changed" | Not written, and its event is done, not given up |
| D18 | A registration of the same address that waits for its link | Gone too, and that of another address waits on |

## The orders (`make ci-api`)

`LeavingShoppersTest`, with orders placed over HTTP and the stand-in for Razorpay.

| Id | Case | Expected |
|---|---|---|
| O1 | A shopper with orders in every state | `GET` names those that are not finished, each with its reason, the newest first, and no other |
| O2 | The deletion while an order is not finished | 409 `orders_not_finished`. Nothing is deleted and no promise is left: the shopper can order again. Once it is cancelled, the deletion works |
| O3 | A cancelled order whose refund is on its way | Refused until Razorpay reports the refund as processed |
| O4 | An order is being saved, and the deletion begins. Or a promise is being given, and an order begins. Each for a shopper's first order and for a later one, because the locks differ | The second waits for the first. The deletion sees the order and is refused, or the order is refused |
| O5 | The promise is given, and an order begins | 409 `account_being_deleted`. Its stock and its coupon are given back |
| O6 | An order and the deletion at the same moment over HTTP, 12 rounds | The order or the deletion, never both. A deleted account never has an order under way, and only the orders that were placed hold a unit. O4 and O5 prove each direction by itself |
| O7 | Two promises, the second one shorter; another shopper; `DELETE` as `pk_app` | The longer one holds, the other shopper is free, and the database refuses the `DELETE` |
| L1 | A late payment of a cancelled order after the deletion | A full refund, once, with the decision `ACCOUNT_DELETED`. The order stays cancelled, no units are held, and no email |
| L2 | The late payment comes between the promise and the deletion | It cannot bring the order back, is tried again, and ends as L1. The units that the first try held are free |
| L3 | The late payment comes before the deletion | The order comes back, and the account stays with it |
| A1 | A cash order that an admin marked delivered, with a real invoice, then the deletion | Order, lines, history, parcel and invoice are the same rows, and an admin downloads the same PDF. The admin can still record the cash when the courier pays it (#150) |
| A2 | Each listener that writes to the shopper gets its event after the deletion | No email, one line `shopper_is_gone`, and the event is done |

## The parts around it (`make ci-api`)

| Id | Test | Expected |
|---|---|---|
| E1 | `EmailTemplatesTest` | The last email in both forms, with the theme's colours, the day in India, and nothing that it loads |
| E2 | `WhoMayCallWhatTest` | Both addresses are for whoever is signed in, and for nobody else |
| E3 | `DataRequestsTableTest` | The kinds are `EXPORT` and `DELETE` only |
| E4 | `ServiceContractsTest`, `ServiceDependenciesTest`, `ErrorCodesTest`, `ApiDescriptionTest` | The new calls survive as JSON, Rule 7 holds, every code is there once, and the description is up to date |

## The website (`make ci-web`)

With `standInApi()`, except W16.

| Id | Case | Expected |
|---|---|---|
| W1 | The password, the button, and "Yes, delete it" | Nothing is sent before the second yes. Then one request, and the page `/account/deleted` is loaded from the beginning |
| W2 | Going back in the dialog, then pressing again | Nothing is sent, and it is asked again |
| W3 | No password typed | The field says so, and no dialog opens |
| W4 | A wrong password | The sentence stands at the field |
| W5 | An account that needs nothing more | No field, only the button and the dialog, and `null` is sent |
| W6 | A sign-in that is too long ago | A link to Google that leads back, and no button |
| W7 | Orders in the way, one of each reason | Each with its link and what to do, and no form |
| W8 | An order that began meanwhile | The page asks again, and the heading of the orders takes the focus |
| W9 | `sign_in_again`, `account_is_admin`, `account_being_deleted` and `rate_limited` | The sentence of each, and the page asks again |
| W10 | The server fails | Its sentence with the reference, and the same press works later |
| W11 | The longest password | The field sets no length of its own |
| W12 | The page | The account's email address, what goes, what stays and why, what to do first, and one call to each of two addresses |
| W13 | `unauthenticated` and `account_deleted` | To the sign-in and back |
| W14 | `/account/deleted` | Opens without asking the API anything |
| W15 | `/account` | The link for a shopper, none for an admin |
| W16 | `tests/addresses.test.ts`, on the built website | Both pages answer, have a title and a description of their own, and are not for search engines |

`PageFailed.test.tsx` and `WishlistHeart.test.tsx` check that `account_deleted` counts as signed out.

## In real browsers (`make ci-e2e`)

`account-deletion.spec.ts`, on an Android phone, an iPhone and a laptop, with axe on every page.

| Id | Case | Expected |
|---|---|---|
| B1 | A shopper with two devices deletes the account | The dialog first, then `/account/deleted`. The other device is signed out, the old password is refused, and the email arrives |
| B2 | A cash order that is not delivered | The page names it and has no form. After its cancel on the order's page the deletion works. The admin still sees the order, as of an account that was deleted |

## Tried by hand in the running shop

On 2026-12-27, with `make up`, on an Android phone and a laptop, and with made-up people only.
An account with a name, an address, a wishlist, a cart and a delivered order with its invoice was deleted through the pages.
The whole database was written into a file before and after, and searched.

| What was searched | Where it stood after the deletion |
|---|---|
| The email address | Nowhere. Before, it stood in `identity.users` |
| The name | In the order and the invoice |
| The phone number | In the order |
| The street | In the order and the invoice |
| The 12 rows of the order and its papers, and the PDF | The same as before, byte for byte |
| The program's log | Nothing personal, and no error |

After the deletion, the back button leads to the sign-in and shows nothing of the account.
The page of the order in admin says "An account that was deleted", and still shows the address of the parcel.

## Planted mistakes

Each mistake was planted alone in a throw-away copy of the code, and the tests above ran.
The code without a mistake passed.

**The API and its database: 71 mistakes. 70 were noticed in the end, and one was no mistake.**

| Mistakes, for example | Noticed by |
|---|---|
| Who may: an admin too, no password asked, an old sign-in is enough, eleven minutes, no limit for guesses, the orders asked before the proof | D3, D4, D5 |
| What goes: the name, the sessions, the open links, the key for codes, the addresses, the consents, the cart, the wishlist or a waiting registration stays | D1, D15, D18 |
| **What is somebody else's:** everybody's sessions, links, keys, addresses, consents, carts, wishlists, registrations, addresses for last emails or whole accounts go | D1, D8, D16, D18 |
| The last email: none, a second one, one to an address that gets none, an address that is never forgotten or forgotten too early | D8 to D11 |
| Nothing comes back: a deleted account may change, takes a new address or a new session, or does not take turns with a request that runs | D7, D12, D14, D15 |
| Orders: one that waits for its payment lets go, money on its way is not seen, the question before the promise, no lock, a promise for the whole shop | U1, U2, O1 to O7 |
| Afterwards: a late payment brings the order back, an email to nobody fails | U4, L1, L2, A2 |

**The website: 22 mistakes, all noticed in the end.**

| Mistakes, for example | Noticed by |
|---|---|
| No second question, going back deletes it, a yes that does nothing | W1, W2 |
| A form beside orders in the way, an order without its link, no new look after a refusal | W7, W8 |
| No Google when it is needed, or a way back to the wrong page | W6, W13 |
| Not whose account it is, not that the phone number stays, a link for an admin | W12, W15 |

**Six went unnoticed at first,** and each made a test sharper:

- **A deletion that takes everybody's addresses.** The other shopper of D1 had no address by then. Now they have a row in every table that a deletion empties, and each is compared before and after.
- The same for the registrations and for the addresses of last emails: D8 and D18 have somebody else in them now.
- An order without its lock. O4 only knew a shopper's first order, where the database waits for another reason.
- Eleven minutes instead of ten, because D4 took the number from the code. D4 and D11 now say it themselves.
- The sentence that the phone number stays with the order (W12).

**One was no mistake.** The rule for new orders read the clock instead of the start of the transaction, and nothing can tell the two apart in a way that matters. It takes the simpler one now.

**GitHub noticed two more, and they were no planted ones.** D13 looked for the address of the last email before the email was written, so it failed now and then. It waits now.
And `AuditAdminTest` used `USER_DELETED` as an action that does not exist.

## Not covered, and why

- **The real Google.** Whether it asks for a password again is Google's choice, as the design says.
- **Reviews.** They do not exist yet. #160 has a note.
- **The deletion of orders and invoices after 8 years** is a ticket of its own.
- **A cart that is written in the same second.** The design says why it is left as it is.
