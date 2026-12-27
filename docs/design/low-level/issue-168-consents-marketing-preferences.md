# E16-09 Consents and the marketing preference

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22), in `api/identity/` (the records, sign-up by email and by Google, the account's addresses and `ConsentsApi`) and `web/` (the forms to make an account, the Google button and `/account`).**
Ticket: #168 (E16-09), part of epic #26.
Test plan: [../test/issue-168-consents-marketing-preferences.md](../test/issue-168-consents-marketing-preferences.md)

## Words used below

- **DPDP Act:** India's Digital Personal Data Protection Act, 2023, the law about personal data.
- **Consent:** a person's "yes" to one use of their data, such as offers by email. Under the DPDP Act it must be given freely, by a clear act of the person, and it can be withdrawn as easily as it was given.
- **Purpose:** what a consent is for. Here there are two: the terms and the privacy policy, and offers and news by email.
- **Withdraw:** to take a consent back. The earlier "yes" stays written down, with the time it ended.
- **Policy version:** the name of one wording of the terms and the privacy policy, so a record says which text a shopper agreed to.
- **Pre-ticked box:** a box that is already ticked when the page opens. The Consumer Protection (E-Commerce) Rules, 2020 forbid them for consent.
- **Marketing:** messages that sell, such as offers and news of new products. An email about an order is not marketing.
- **Registration:** what somebody filled in on the form to make an account, kept until they open the link in our email (#91).
- **Audit log:** the list of who changed what in the shop, which admins read on "History of changes" (#104, #165).
- **Interface:** the Java methods that one service offers the others (`ConsentsApi` here), so they never read its tables.
- **CSRF token:** a secret that the website sends with every change, so another website cannot make a change in a shopper's name.
- **Migration:** a file of SQL that changes the tables of the database once, when a new version of the shop starts.

## Why

The DPDP Act and the consumer rules ask three things of a shop ([compliance.md](../../product/compliance.md), sections 2 and 6):

1. It can show what each person agreed to, which text it was, and when.
2. Marketing is a separate "yes", never ticked beforehand, and never a condition of an account or an order.
3. Taking a "yes" back is as easy as giving it.

Before this ticket the shop kept none of it.
An account began with an email address and a password, and nothing said that its owner had agreed to anything.

## The change in one paragraph

Every new account now writes down that its owner agreed to the terms and the privacy policy, with the version and the time, both for the form with email and password and for the first sign-in with Google.
The form to make an account has one more box, empty when it opens: "Send me offers and news by email."
Only a tick in it writes down a "yes" to marketing.
On the account page a shopper reads what they agreed to, and says yes to offers or stops them with one button.
Stopping keeps the earlier "yes" and adds the time it ended.
Other services ask `ConsentsApi` whether a shopper agrees now, and every change of the marketing choice is in the audit log, without the shopper's address.

## The table

### `identity.consents`

| Column | What it holds |
|---|---|
| `id` | A `uuid`, made by the database |
| `user_id` | Whose consent it is. Deleting the account deletes it too, as with addresses. #167 kept it so |
| `purpose` | `TERMS_AND_PRIVACY` or `MARKETING_EMAILS` |
| `policy_version` | The version of the terms and privacy policy that stood when it was given, such as `draft` |
| `granted_at` | When the person said yes |
| `withdrawn_at` | When they took it back, or empty while it holds |

One row is one "yes", from its start to its end.
Saying yes again after stopping writes a new row, so the history is every row of a shopper, oldest first.

### What the database refuses itself

Our own code never tries any of it.
The database refuses it anyway, whatever the code does, because these records are the shop's proof:

- a purpose that is not one of the two;
- a version that is empty, longer than 40 signs, or holds anything but small letters, digits, `.` and `-`;
- an end before its start;
- **two rows of one purpose that both hold at once,** for one shopper (a unique index on `user_id` and `purpose` for the rows without an end);
- **changing a row,** except to write the end of one that has none. A trigger refuses any other change: a new start, a new version, a new purpose, another shopper, or a second end.

`pk_app`, the shop's own database login, may read and add rows, may change only `withdrawn_at`, and **may not delete a row**.

### What the registrations keep

A registration waits up to 24 hours for its link (#91), so the choices of the form wait with it.
`identity.registrations` gets three columns:

| Column | What it holds |
|---|---|
| `asked_at` | When the form was sent, which is when the person agreed |
| `policy_version` | The version that stood then |
| `marketing_emails` | Whether the box for offers and news was ticked |

When the link and the password make the account, the same transaction writes `TERMS_AND_PRIVACY`, and `MARKETING_EMAILS` only when the box was ticked, both with `asked_at` and that version.

Somebody who fills in the form for an address that has an account already changes nothing for that account, also not its marketing choice.
This matters: anybody can type somebody else's address.
A registration whose link nobody opens is deleted after 24 hours with its choices, as before.

## The policy version

`TermsAndPrivacy.VERSION` in `identity.internal` is the version that stands now.
It is a constant in the code and not a setting, because the texts are pages of the website (#170), in the same repository, and a page and its version must change in one pull request.
A setting could let a running shop claim a version that its pages do not show.

Until the texts exist (E17-01, #170) the version is `draft`.
The pull request that publishes the first texts sets it to the day they take effect, such as `2027-01-15`.
No real shopper has an account before the launch, so nothing needs to be asked again then.

**A change of the texts after the launch** asks every shopper to accept the new version when they next sign in (delegated choice, see Decisions).
That screen is built with the first such change, because until then there is only one version to accept.
The comment on `TermsAndPrivacy.VERSION` says so, where anybody who changes it reads it.

## Signing up

### By email and password

The form on `/register` has, in this order:

1. "Email address" and "Password", as before.
2. A box, **empty when the page opens**: "Send me offers and news by email", with the hint "You can stop them at any time on your account page."
3. The sentence: "By creating an account, you agree to our Terms and conditions and our Privacy policy." Each name is a link, to `/terms` and `/privacy`.
4. The button "Create account".

`POST /api/v1/auth/register` takes two more fields:

| Field | What it says |
|---|---|
| `acceptsTerms` | Must be `true`. Anything else, or nothing, is 400 `validation_failed` on the field `acceptsTerms`, and no email is sent |
| `marketingEmails` | `true` only when the box was ticked. Nothing means `false` |

The website sends `acceptsTerms: true` when the shopper presses "Create account" under the sentence, which is the agreement (option 1 of the owner's question, below).
So the shop never writes down an agreement that the request did not state.

### By Google

The button "Continue with Google" stands on `/login` and on `/register`, because the first sign-in with Google makes an account.
Under it, on both pages: "By continuing with Google, you agree to our Terms and conditions and our Privacy policy."

When Google's answer makes a new account, the same transaction writes `TERMS_AND_PRIVACY` with the version and the time.
An account that existed already, also one that is linked to Google just now, gets no new record: it agreed when it was made.
There is no box for offers on this way in.
A Google shopper says yes to them on their account page.

### Accounts from before

Accounts made before this change have no record, because nothing asked them.
None of them belongs to a real shopper: the shop opens later.
The account page then says nothing about the terms, and the marketing choice is "no".

## The account page

`/account` gets a part "Your choices" under the name, so stopping the offers is one step from the account page, and not a page further.

- **Offers and news by email.** One sentence says where the shopper stands, and one button changes it:
  - "You have not asked for offers and news by email." and the button "Send me offers and news by email".
  - "You asked for offers and news by email on 22 December 2026." and the button "Stop offers and news by email".
  Both buttons look the same (`kind="outline"`), so neither answer is pushed.
  After the press the sentence changes and a status line says "Saved.".
- **The terms and privacy policy:** "You agreed to our Terms and conditions and our Privacy policy on 22 December 2026." with both links.
  Nothing is said about them for an account without a record.

There is no box on this page.
A box with a separate "Save" button would make stopping two steps, and a box that saves by itself surprises people who use a keyboard.

## The addresses of the API

For whoever is signed in, with their CSRF token for the change:

| Method and address | What it does | Answer |
|---|---|---|
| `GET /api/v1/me/consents` | What the shopper agreed to now | `{terms: {version, acceptedAt} or null, marketingEmails: {given, since}}` |
| `PUT /api/v1/me/consents/marketing-emails` | `{given: true}` says yes, `{given: false}` stops | 204 |

- `since` is the start of the "yes" while it holds, the end of the last one after it stopped, and `null` for somebody who never said yes.
- `given` must be `true` or `false`.
  Without it the answer is 400 `validation_failed`, and with `"yes"`, `1` or `""` it is 400 `malformed_body`.
- **The whole API now takes only `true` or `false` where it expects one of them** (`JsonConfiguration.onlyTrueOrFalse`).
  Until now its reader of JSON (Jackson) also turned the text `"true"` and the number `1` into true.
  For a "yes" that the law asks to be clear, a form that sends `"false"` or `"no"` must never be read as anything but a mistake.
  Every other form of the API gets the same rule, because one rule for all of them is simpler than one exception, and the whole API suite passed with it.
- **A choice that is so already changes nothing:** no new row, no end written, and no entry in the audit log. Two presses at the same moment write one row, because of the unique index.
- **Each address reads and writes only the signed-in shopper's own records.** It takes no id at all, so there is nothing of somebody else to ask for.
- **At most 20 changes in an hour for one account** (`marketing_choices_per_account`), then 429 `rate_limited` with `Retry-After`. Each change writes a row that is kept for years, so a script that presses the button all day must not fill the database.
- There is no address to withdraw the terms. Taking them back means deleting the account, on `/account/delete` since #167.

The records in Java have names that are unique in the whole API: `ConsentsView`, `TermsAccepted`, `MarketingEmailsChoice`, `MarketingEmailsForm`.

## The interface for other services

```java
public interface ConsentsApi {
  /** Whether the shopper agrees to this now. False for somebody who never did, and after they stopped. */
  boolean holds(UserId user, ConsentPurpose purpose);
}
```

`ConsentPurpose` is the enum of the two purposes, in `identity.api`.
Whoever sends offers one day asks this right before each message, and never keeps a copy of the answer, so a "stop" counts at once.
Nobody calls it at launch, because the shop sends no offers yet.
`ServiceContractsTest` checks that its types can cross a network.

#166 (the export) adds a way to read the whole history.

## The audit log

| Action | When | Actor |
|---|---|---|
| `USER_MARKETING_EMAILS_ALLOWED` | A shopper said yes to offers and news by email | The shopper |
| `USER_MARKETING_EMAILS_STOPPED` | A shopper stopped them | The shopper |

The subject is the account's id, and nothing else is in the entry: no address, no name, no version.
"History of changes" shows them in the group "Accounts", with the words "Asked for offers and news by email" and "Stopped offers and news by email".
The yes of the form to make an account is not in the audit log, because the account did not exist before it, and its record is the proof.

## Personal data

- The new rows hold an id, a purpose, a version and times. No email address, name or address.
- No log line names a purpose of a shopper together with their address. The log lines of a change hold the account's id and `marketing_emails_allowed` or `marketing_emails_stopped`.
- The answers of `GET /api/v1/me/consents` are for the signed-in shopper only, and carry `Cache-Control: no-store`, as every answer of the API that does not say otherwise.

## The owner's question, and how either answer changes the build

Asked on #168 on 2026-12-22: is the sentence enough, or must the shopper tick a box to make an account?
Nobody waits for the answer.
Until it comes, option 1 is built.

- **Option 1, the sentence (built):** as above.
- **Option 2, a box:** on `/register` the sentence becomes a box "I accept the Terms and conditions and the Privacy policy", empty when the page opens, marked `required`, whose value is sent as `acceptsTerms`.
  The API refuses `false` already, so it does not change.
  For Google, a new account would wait for a short page after Google's answer, with the same box, before it is made.
  That needs a small change in `GoogleSignIn`: keep Google's answer for some minutes, as the registrations do for the form, and make the account when the box comes.

Either way the records, the account page, the interface and the audit log stay as they are.

## What is cut

- **Sending offers.** The shop sends none at launch, and nothing here sends any.
- **The texts of the terms and the privacy policy** (E17-01) and their pages (#170). The links lead to `/terms` and `/privacy`, which answer "not found" until #170 builds them, before the launch.
- **Asking again for a new version** of the texts after the launch: see "The policy version".
- **WhatsApp and SMS,** which need phone numbers that the shop does not send to yet.
- **A banner about cookies.** The shop sets only the cookies that it needs to work, and no analytics yet ([stack.md](../../platform/stack.md)).
- **Admins reading a shopper's choices** on the page of an account. The history of changes shows when a shopper said yes or stopped.
- **The whole history for the shopper.** The account page shows where they stand now; #166 puts every record into the export.

## What a later ticket uses

- **#166 (the export):** every record of the shopper, from a new method on `ConsentsApi`, also those that ended.
- **#167 (deleting an account):** BUILT (2026-12-27). The records go with the account. Whether the law wants them kept for a year is asked on #167: [issue-167-account-deletion.md](issue-167-account-deletion.md).
- **#170 (legal pages):** build `/terms` and `/privacy`, and set `TermsAndPrivacy.VERSION` to the day the texts take effect.
- **Whoever sends offers first:** call `ConsentsApi.holds(user, MARKETING_EMAILS)` for each shopper right before each message, add a link to stop them in every message, and add the service to Rule 7 of [service-boundaries.md](../high-level/service-boundaries.md) if it may not depend on `identity` yet.

## Decisions

The choices of this ticket are delegated choices in [decisions.md](../../platform/decisions.md), "Consents and the marketing preference (2026-12-22)".
The owner's question about the box is on #168.
