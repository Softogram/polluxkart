# E16-08 A shopper deletes their account

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-27), in `api/identity/` (the account, its doors, the record and the last email), `api/order/` (which orders stand in the way, and no new one meanwhile), `api/cart/` (cart and wishlist), `api/notification/` (the email), `api/app/` (the address that asks one after the other) and `web/` (the page `/account/delete`).**
Ticket: #167 (E16-08), part of epic #26.
Test plan: [../test/issue-167-account-deletion.md](../test/issue-167-account-deletion.md)

## Words used below

- **DPDP Act:** India's Digital Personal Data Protection Act, 2023, the law about personal data. It gives a person the right to have it erased, unless another law wants it kept.
- **Personal data:** anything about a person who can be told apart by it, such as their name, email address or home address.
- **GST:** India's tax on goods and services. Its papers are the invoice and the credit note, which takes an invoice back.
- **Session:** what makes a browser "signed in". The browser holds a secret, and the shop knows whose it is.
- **Event:** a note such as "this account was deleted" that one service writes into the database together with its change, and that others act on afterwards. An event whose listener fails is tried again.
- **Listener:** the piece of code that acts on an event.
- **Transaction:** a group of changes to the database that happen all together or not at all.
- **Lock:** a mark on a row of the database. Whoever comes second waits until the first one's transaction ends.
- **Trigger:** a small program inside the database that runs by itself with a change, whoever makes the change.
- **Outbox:** the table where an email waits until it is sent.
- **Interface:** the Java methods that one service offers the others, so that nobody reads another service's tables.
- **`app`:** the program that starts every service and answers what belongs to no single one.

## Why

A shopper may leave, and the DPDP Act lets them ask that the shop forgets them.
Until now they could only write to the shop, and nothing in it could do what they ask.
Tax law wants the opposite for one part: invoices, credit notes and the orders behind them stay for 8 years.
So the account goes, and the papers stay.

## What was already decided before this document

- Accounts are kept until the shopper deletes them, and orders and GST invoices for 8 years, also after an account is deleted (owner, 2026-12-22, on #169).
- Server logs are kept for 90 days (owner, 2026-12-22), and personal data never goes into them.
- Services call each other only through their interfaces, and Rule 7 says which may call which (owner, 2026-09-13 and 2026-12-19). Identity may call notification and audit only, so it cannot ask order.
- An issued invoice never changes (#155), and neither does its PDF (#156). The same holds for credit notes (#157, #388).
- The audit log holds ids only (#104).

## The change in one paragraph

On `/account`, "Delete your account" leads to a page that says what goes, what stays and why, and which orders stand in the way.
Somebody with a password enters it, and somebody who only uses Google signs in there again.
After one more "are you sure", the account is gone at once: every browser is signed out, the name, the email address, the password, the link to Google, the saved addresses and the records of consent are removed, and so are the cart and the wishlist a moment later.
Orders, invoices and credit notes stay as they are, with the number of an account that belongs to nobody.
One last email says that it is done.

## The question about the law, and what is built

Asked on #167 on 2026-12-27, for the owner and the accountant.
Nobody waits for the answers.

1. **What of an order may go?** An order holds the name, the phone number and the address that its parcel went to, and its invoice prints them.
   **Built: the order stays whole for the 8 years,** because it is the record behind the invoice.
   The other way: wipe the phone number and the landmark, which stand on no invoice. That would be one more step in order's part.
2. **Must anything of the account be kept for a year?** Articles about the DPDP Rules, 2025 say that their Rule 8(3) wants some data and logs kept for at least one year, also when the person deletes their account, and that it applies from May 2027.
   I read about it in second-hand sources only, and did not check the text of the Gazette.
   **Built: nothing personal of the account is kept.** What stays is the record that a deletion was asked and done, and the audit log, both with a number that leads to nobody.
   The other way: keep the records of consent for a year and let a job delete them.

## What happens to what

| What | Where | On deletion |
|---|---|---|
| Name, email address, password, Google's number for the person | `identity.users` | Emptied. The row stays with its number, the status `DELETED`, and when it began and ended |
| Every browser that is signed in | `identity.user_sessions` | Deleted in the same moment |
| Links to a new password | `identity.password_resets` | Deleted in the same moment |
| A registration of the same address that still waits for its link | `identity.registrations` | Deleted in the same moment |
| The key of an app for codes, from a time as an admin | `identity.authenticators` | Deleted in the same moment |
| Saved addresses | `identity.addresses` | Deleted in the same moment |
| Records of consent | `identity.consents` | Deleted in the same moment |
| Requests for a copy of the data, and for the deletion | `identity.data_requests` | Stay: they say what was asked, when, and that it was answered. They name nobody any more |
| Cart and wishlist | `cart` | Deleted by a listener, some moments later |
| The address on the list of those that get no email | `notification.email_suppressions` | Taken off the list by a listener |
| Emails that wait | `notification.email_outbox` | Sent as usual. Address and text are encrypted there and wiped once sent, or after 30 days when they could not be |
| Orders, their history, attempts to pay, parcels | `orders`, `payment`, `shipping` | Stay as they are, 8 years with their invoice |
| Invoices, credit notes and their PDFs | `invoice` | Stay as they are, byte for byte |
| The uses of a coupon | `promotion.coupon_redemptions` | Stay: an order, an amount and the account's number |
| The history of changes | `audit.audit_log` | Stays: ids only. It gets one entry more, `USER_DELETED` |
| Messages from Razorpay | `payment.payment_events` | Go by themselves after 90 days (#140) |
| Reviews and which products the account received | `review` | Deleted by `app`'s listener `app.reviews_of_deleted_account`, some moments later. The page of a product that showed one hears of it (#160) |

A guest's cart is a browser's and not an account's, so it is not touched.
No copy of the data is ever stored (#166), so there is no file to delete.

## Which orders stand in the way

Somebody whose parcel or money is on its way must stay reachable, so the deletion is refused while one of these holds, and the page names each order with a sentence and a link:

| Reason | When | What the page says |
|---|---|---|
| `NOT_PAID` | `PENDING_PAYMENT` | It waits for its payment: pay or cancel it. After about half an hour it cancels itself |
| `NOT_DELIVERED` | `CONFIRMED`, `PACKED`, `SHIPPED` | It is not delivered yet: cancel it, or wait until it is there |
| `COMING_BACK` | `RETURN_REQUESTED` | You are sending it back: wait until the return is over |
| `MONEY_COMING_BACK` | A refund of it was asked for and is not processed, or it was cancelled, came back or was returned and its money was not given back yet | Your money is on its way back |

A cash order that was cancelled or came back owes nobody anything, so it does not stand in the way.
A returned order that was paid in cash does, until its payment status is `REFUNDED` (a note for #151, which builds returns).
A refund that failed waits for a person (#145), and until then its order stands in the way, which is right: the shop still owes the money.

A delivered order does not stand in the way, also while it could still be returned.
The page says before the button that the orders cannot be opened here any more afterwards, leads to them to download the invoices first, and asks to settle first whatever is wrong with one.

**Money that comes after the deletion.**
A bank can take days to say that a payment worked (#144), so an unpaid order that the shop had cancelled may be paid after its account is gone.
It would then come back to life, and a parcel would go to somebody who hears nothing of it.
So a late payment of a cancelled order whose shopper is gone is given back in full, with the decision `ACCOUNT_DELETED`.
Money goes back to the card or account that it came from, so that needs no account of ours.

**Emails about an order whose account is gone.**
`ShoppersApi.contactOf` answers null for a deleted account, and every listener of order that writes to the shopper then writes nothing.
Before, such a listener would have failed eight times and called a person.

## Two things at the same moment

**A new order and the deletion.**
The deletion first takes a promise from order: no order of this shopper begins in the next ten minutes.
The promise is one row in `orders.leaving_shoppers`.
A trigger lets every new order, and every order that comes back to life, look at that row and hold it until the order is saved.
So one of the two comes first:

- The order was first: the deletion waits for it, sees it, and is refused with its number.
- The deletion was first: the order waits, then meets the promise and is refused with 409 `account_being_deleted`. Its stock and its coupon go back, as after every order that could not be saved.

The promise ends by itself after ten minutes.
So a server that dies between the two steps leaves an account that can buy again soon, and nothing has to be cleaned up.
Once the account is deleted, nobody can begin an order for it, because no session works any more.

**A saved address, a sign-in, a new password or a name, and the deletion.**
A request that began before the deletion could write a new address into an account that is gone, and it would stay for ever.
So the database refuses it: a trigger on every table with the shopper's data looks at the account first, and another one lets nothing change a deleted account.
The answer is 401: `unauthenticated` when the database refuses to write, as for every request that begins after the deletion, and `account_deleted` when the request reads the account and finds it gone.
The website treats both the same, and leads to the sign-in.

**Two deletions at the same moment** meet at the account's row.
The second one finds it done, and answers the same.

**A cart that is written in the same second** as the deletion could be made again after the listener deleted it.
It would hold the numbers of products and of an account that belongs to nobody.
Nobody can reach it, and no name is in it, so this is left as it is.

## How it is done, step by step

`AccountDeletions` in `app` asks one service after the other, with no transaction open, as the export does (#166):

1. **Identity: is it they?** `AccountDeletionApi.confirm` checks the password, or that this browser signed in within the last ten minutes when the account has none. It changes nothing.
2. **Order: does anything stand in the way?** `LeavingShoppersApi.letGo` refuses when an order does, and otherwise gives the promise.
3. **Identity: delete.** One transaction holds the account's row, writes the request down as done, writes the entry of the audit log and the event `AccountDeleted`, keeps the address for the last email, and turns the account's status into `DELETED`.
   With that change, a trigger deletes what hangs on the account. It is in the database so that `pk_app`, the login of the running shop, still has no right to delete a record of consent, and so that no other way to delete an account could forget a table.

Afterwards, two listeners of `AccountDeleted` work by themselves, and are tried again when they fail:

- `cart.delete_of_account` deletes the cart and the wishlist.
- `identity.account_deleted_email` writes the last email into the outbox and forgets the address.

Each does the same when the event comes twice.

**The last email needs the address that is being removed.**
The event may not carry it, because events are kept for 30 days.
So the transaction puts it into `identity.farewells`, a table that holds an address for some moments: the listener reads it, hands the email to notification, and deletes the row.
The key of the email is the account's number, so a repeat writes no second one.
When the address is on the list of those that get no email, there is no last email, and the address leaves the list too.
The email says when it was done, what the shop keeps, and what to do if it was somebody else. It leads to `/register`.
A listener that fails for good is reported (`event_given_up`), and the row stays until somebody has looked: the hourly job `link_cleanup` deletes one that is older than seven days.

## Who may do it

- **The signed-in shopper, for their own account.** The address takes no id.
- **Never an admin's account:** 409 `account_is_admin`. The audit log and the codes hang on it. Somebody who looks after the server takes the right away first (`remove-admin`), and then the account can be deleted like any other.
- **An account that an admin disabled** cannot sign in, so its owner writes to the shop. Deleting for somebody else is out of this ticket.

**Showing that it is they.**
Whoever finds an open browser must not be able to delete the account with one click.

- With a password: the password. A wrong one counts against the same limit as when changing it, 10 in 15 minutes, so nobody gets more guesses by using both pages.
- Without one, when the account only uses Google: this browser must have signed in within the last ten minutes. The page leads to Google and back.
  **A limit to know:** Google decides how it asks. In a browser that is signed in at Google it may ask for one click only. More would need a password that these shoppers do not have.

## The addresses of the API

For whoever is signed in, and the second one with their CSRF token:

| Method and address | What it does | Answer |
|---|---|---|
| `GET /api/v1/me/deletion` | What stands in the way, and how to show that it is they. Changes nothing | 200 with `confirmWith` (`PASSWORD`, `SIGN_IN_AGAIN` or `NOTHING_MORE`) and `orders`, each with `number` and `reason` |
| `POST /api/v1/me/deletion` | Deletes the account, now. The body has `currentPassword`, or null without one | 204, and the browser's session cookie is taken away |

The refusals, each with nothing changed:

| Code | Status | When |
|---|---|---|
| `wrong_current_password` | 400 | The password is wrong or missing |
| `sign_in_again` | 409 | The account has no password, and this sign-in is older than ten minutes |
| `orders_not_finished` | 409 | An order stands in the way. The page asks the first address which, because an error names nothing |
| `account_deleted` | 401 | The account went while this request was under way. Other addresses answer the same then |
| `account_is_admin` | 409 | It is an admin's |
| `rate_limited` | 429 | Too many wrong passwords |

A new order that meets the promise gets 409 `account_being_deleted` from the address that places orders.

The ticket called the address `/api/v1/me/delete`.
A noun is what our rules want, and the same noun answers the question before it.

## In the database

`identity`:

- **`users`:** `email` may be empty, and a check says that this is so exactly when the status is `DELETED`. A deleted row has no name, password or number at Google, is never an admin's, and has `deleted_at`.
- **`users_take_along`,** a trigger: when the status becomes `DELETED`, it deletes the sessions, links, app keys, addresses and consents of the account. It runs with the rights of the owner of the tables.
- **`users_deleted_is_final`,** a trigger: a deleted row never changes again.
- **`nothing_for_a_deleted_account`,** a trigger on every table that names an account, except `farewells`: no new row for a deleted one. It holds the account's row while it looks, so it and a deletion take turns.
- **`data_requests`:** the kind `DELETE`, written as `DONE`.
- **`farewells`:** `user_id` (primary key), `email`, `created_at`.

`orders`:

- **`leaving_shoppers`:** `user_id` (primary key) and `closed_until`. A row from long ago is worth nothing, and is only the lock.
- **`orders_not_of_a_leaving_shopper`,** a trigger on a new order, and **`orders_not_again_of_a_leaving_shopper`** on one that is under way again, such as a cancelled one that is paid late.
- **`late_payments`:** the decision `ACCOUNT_DELETED`.

The status `DELETED` is never shown to admins.
The list of accounts, its count and the page of an account leave such rows out, and the page of an order says "An account that was deleted", as before (#147).

## The website

- **`/account`:** the part "Your data" gets a second paragraph with a link, "Delete your account". It is not shown to admins.
- **`/account/delete`:** what goes, what stays and why, what to do first (download the invoices and a copy of the data), and then the form. When orders stand in the way, they come first on the page and there is no form.
  It names the email address of the account, because somebody who comes back from Google may have chosen another person there.
  The button "Delete my account" is in the colour for danger and opens the shared "are you sure" dialog, whose button says "Yes, delete it".
- **`/account/deleted`:** says that it is done. It asks the API nothing, so it opens for somebody who is signed out. After the deletion the browser loads it from the beginning, so nothing of the old visitor stays on the screen.
- After each refusal the page asks again. So an order that began to stand in the way between the page and the press is shown, and its heading takes the focus, so that a screen reader reads it out.

## Logs, reports and the audit log

- A deletion that worked: one line `account_deleted` with the account's number.
- A refusal is a usual line at `INFO`. Something that broke is `ERROR`, which is also a report to Sentry since #178.
- An email about an order that is not written because the account is gone: `shopper_is_gone`, at `INFO`.
- The audit log gets `USER_DELETED`, by the shopper, about their own number.

No line, event or entry holds a name or an address.

## What this leaves to others

- **Deleting orders and invoices after the 8 years** is #394. The first can be due in 2034.
- **#160, reviews:** built: `app` hears `AccountDeleted` and asks review to forget the account, because review may not depend on identity (Rule 7). See [issue-160-verified-reviews.md](issue-160-verified-reviews.md).
- **#151, returns:** a cash order that was returned must end as `REFUNDED`, or its shopper can never delete the account.
- **#169, the privacy policy** says what this document says in the table above.
- **A new table with a shopper's data** in identity needs the trigger, and a test fails until it is there. In another service it needs a listener of `AccountDeleted`, or a step in `app`.

## See also (do not follow recursively)

- [issue-166-account-data-export.md](issue-166-account-data-export.md) - the copy of the data, which goes the same way through the services
- [issue-144-late-payment-capture.md](issue-144-late-payment-capture.md) - what a late payment does
- [issue-155-issue-invoices-gapless-numbering.md](issue-155-issue-invoices-gapless-numbering.md) - why invoices never change
