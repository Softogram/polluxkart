# notification

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: sending is BUILT (#101, 2026-12-20). Bounces (#102) and the final templates (#103) are PROPOSED (2026-09-13).**

## Owns

Email templates, the email outbox, sending through AWS SES, and handling bounces and complaints.
Schema: `notification`.

## Promises

- Other services never send email directly; they call `NotificationApi` after their own change commits, and notification writes an outbox row with a unique dedupe key, so a repeated call sends one email.
- A job sends what waits every 5 seconds. An email that fails is tried 30 times in 24 hours and then given up.
- In rare cases an email arrives twice, and that is better than never.
- The address and the text are encrypted while an email waits, and erased once it is sent.
- Bounces and complaints reported by SES (through a signature-verified notification) add the address to a suppression list, and suppressed addresses are never emailed again.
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

A record names a page of the shop, such as `/verify-email#...`, and notification puts the address of the shop in front.

The key has the form `service.what_it_is/id`, such as `order.confirmation_email/0198f0a2`. It is logged, so it never holds an address or a name.

To add an email: a record and a method in `api`, one line in `Notifications`, and two files in `src/main/resources/email/`.
How it works inside: [the design of #101](../../design/low-level/issue-101-email-outbox.md).

## Endpoints (planned)

`POST /api/v1/webhooks/ses` (SES bounce and complaint notifications, signature-verified).

## Events

None consumed. notification depends on no other service, so it cannot listen to their events.
identity, order, payment, invoice and review call `NotificationApi` from their own after-commit listeners, with a dedupe key.

## Refuses

- Sending to a suppressed address.
- Sending the same dedupe key twice.

## See also (do not follow recursively)

- [../identity/README.md](../identity/README.md) - security emails
