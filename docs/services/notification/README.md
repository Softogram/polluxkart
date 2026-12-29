# notification

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20): sending (#101), bounces (#102) and the look of the emails (#103).**

## Owns

Email templates, the email outbox, sending through AWS SES, and handling bounces and complaints.
Schema: `notification`.

## Promises

- Other services never send email directly; they call `NotificationApi` after their own change commits, and notification writes an outbox row with a unique dedupe key, so a repeated call sends one email.
- A job sends what waits every 5 seconds. An email that fails is tried 30 times in 24 hours and then given up.
- In rare cases an email arrives twice, and that is better than never.
- The address and the text are encrypted while an email waits, and erased once it is sent.
- An address whose mailbox does not exist gets no further email, and neither does somebody who called one of ours spam. Every minute, notification asks Amazon for such reports.
- Templates escape every value, so a name or address cannot inject HTML.
- On our own computers, email goes to a fake inbox (Mailpit). On the servers it goes through SES with the server's own rights, and there are no stored keys.
- Email bodies and recipients never appear in logs.

## Interface

`NotificationApi` has one `send` method for each kind of email. It takes a dedupe key, the address and a record with the values:

| Record | What it is for |
|---|---|
| `ConfirmAddressEmail` | Asks a new shopper to show that an address is theirs |
| `AlreadyRegisteredEmail` | Tells somebody that their address was entered to register, and has an account already |
| `ResetPasswordEmail` | Leads somebody who forgot their password to a new one |
| `PasswordChangedEmail` | Tells somebody that their password was changed, in case it was not they who did it |
| `AuthenticatorSetUpEmail` | Tells an admin that an app shows codes for their account now, in case it was not they who set it up |
| `DataExportedEmail` | Tells a shopper that a copy of their data was downloaded, in case it was not they (#166) |
| `AccountDeletedEmail` | The last email of an account: it was deleted, and what the shop keeps (#167) |
| `OrderPlacedEmail` | Thanks a shopper for an order paid in cash, with what they ordered, the sums and the address (#135) |
| `PaymentConfirmedEmail` | Tells a shopper that the payment of an order paid online is through, with the same parts (#135) |
| `OrderReturnRequestedEmail` | Tells a shopper that the shop has their request to return an order, why, and that the way back costs them nothing (#151) |
| `OrderReturnDeclinedEmail` | Tells a shopper that the shop could not accept the return of an order, with the admin's reason as they wrote it (#151) |
| `ReplacementDueEmail` | Tells a shopper that the shop accepted the return of an order with a replacement of the same item at no charge, and that nothing is refunded (#403) |

Both hold an `EmailedOrder`: every amount as the order saved it, and the state already written in words.
`Formats` writes the amounts as the website does, such as ₹1,23,456.50, and `parts/order.txt` and `parts/order.html` lay the order out once for both emails.

A record names a page of the shop, such as `/verify-email#...`, and notification puts the address of the shop in front.

The key has the form `service.what_it_is/id`, such as `order.order_placed/0198f0a2`. It is logged, so it never holds an address or a name.

`SuppressionsApi.lift` allows emails to an address again, and the command `allow-email` calls it ([runbook.md](../../platform/runbook.md)).
`SuppressionsApi.of` says whether emails to an address are stopped, why and since when, for the shopper's copy of their data (#166). When an account is deleted, identity takes its address off the list with `lift` (#167).

To add an email: a record and a method in `api`, one line in `Notifications`, two files in `src/main/resources/email/`, and an example in `EmailTemplatesTest`.
The HTML file holds only the sentences and one button. `parts/layout.html` does the rest, `${shop}` is the shop's name (#352), and the test refuses colours that are not the theme's and whatever an email would load.
The test also writes every email into `target/emails/`, to look at in a browser.
How it works inside: [sending](../../design/low-level/issue-101-email-outbox.md), [bounces](../../design/low-level/issue-102-email-bounces-complaints.md) and [the look](../../design/low-level/issue-103-email-templates.md).

## Endpoints

None. Amazon's reports wait in a queue, and notification asks for them.

## Events

None consumed. notification depends on no other service, so it cannot listen to their events.
identity, order, payment, invoice and review call `NotificationApi` from their own after-commit listeners, with a dedupe key.

## Refuses

- Sending to a suppressed address.
- Sending the same dedupe key twice.

## See also (do not follow recursively)

- [../identity/README.md](../identity/README.md) - security emails
