# E08-03 What our emails look like and say

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/notification/src/main/resources/email/`. Waiting for review.**
Ticket: #103 (E08-03), part of epic #18.
Test plan: [../test/issue-103-email-templates.md](../test/issue-103-email-templates.md)

## Words used below

- **Template:** the text of an email with gaps, which the shop fills in.
- **Layout:** what all emails share: the name at the top, the colours and the last line.
- **Open tracking:** a picture that the email loads from the sender, who then knows when and where it was opened.

## What was already decided

- The shop's colours, fonts and logo stay as they are (owner decision, 2026-09-13).
- Each kind of email is a record and two files, one with HTML and one with plain text (#101).

## The change

Each HTML file now holds only its own sentences. `parts/layout.html` puts them into one look:

| Part | What it is |
|---|---|
| At the top | "PolluxKart" in the two colours of the logo, as text. **Revised 2026-12-24:** the power p stands beside it, carried inside the email ([issue-354-logo.md](issue-354-logo.md)) |
| The heading | In Space Grotesk where the reader has it, otherwise in Arial |
| The text | In Inter, otherwise in Arial, 16 pixels |
| The button | Dark text on our teal. One for each email, for the one thing it asks for |
| At the end | "PolluxKart never asks for your password or a code, not by email and not by phone." |

**An email loads nothing,** no picture and no font. So it looks right at once in apps that block pictures, and nobody learns when it was opened.
**Revised 2026-12-24:** the logo's picture travels inside each email, so an email still loads nothing ([issue-354-logo.md](issue-354-logo.md)).

**Dark text on teal, not white as on the website today.** White on teal is too faint to read well (2.2 to 1, where 4.5 is the minimum), and dark text has 6.9 to 1. Emails are new, so nothing that shoppers know changes. Both colours are the theme's. The buttons of the website wait for the owner's answer to #48. **Revised 2026-12-23:** the owner chose dark text on teal for the website's buttons too ([issue-48-dark-text-on-teal.md](issue-48-dark-text-on-teal.md)).

**The whole email is the main region of its page,** so a screen reader that jumps there reads the heading too.

**Why the styles stand at each element:** many email apps ignore style sheets. The layout has them all, so no other file needs one.

### To see them

Run `./mvnw test -pl notification -am` in `api/` and open the files in `api/notification/target/emails/` in a browser.
Or run `make up`, do what sends an email, and open its inbox at the address that `make up` prints.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A name or a product has HTML in it | It is shown as text |
| The app shows no HTML | It shows the text version, with the same sentences and the same links |
| The phone is in dark mode | The email asks to stay light, as the shop does. Some apps change the colours anyway, and the text stays readable |
| A new email has no example in the test | The test fails and says so |

## The wording

The five emails that the shop sends today are in the files. These are the drafts for the others.
Each is built by the ticket that sends it, because only that ticket knows what there is to say.

| Email | Subject | What it says |
|---|---|---|
| Order placed, cash on delivery | Your order PK-1042 is placed | The products, the address, and the sum to pay in cash at the door. Until when it can be cancelled |
| Payment confirmed | We have your payment for order PK-1042 | The sum, the products, the address, and what happens next |
| Shipped | Your order PK-1042 is on its way | The courier, the tracking number with a link, and a link to the GST invoice |
| Delivered | Your order PK-1042 has arrived | Until when it can be returned, and how to reach us when something is wrong |
| Cancelled | Your order PK-1042 is cancelled | Who cancelled it and why. If it was paid: the sum that comes back, to where, and how many days the bank takes |
| Returned to sender | We could not deliver order PK-1042 | That the parcel came back to us, and the refund if it was paid |
| Return requested | We have your return request for order PK-1042 | Which product, and what happens next |
| Return accepted | Your return for order PK-1042 is accepted | The sum that comes back, to where, and how many days it takes |
| Return declined | About your return for order PK-1042 | The reason in plain words, and how to reach us |
| Refund paid | Your refund for order PK-1042 is paid | The sum, the date, and the bank's reference number |

## What later tickets must do

- **Each ticket that sends an email:** use the layout, with one button, and add an example to `EmailTemplatesTest`.
- **E12 (orders), first of them:** a way to write a sum in a template, as `₹1,29,999.00`.
- **E15 (invoices):** link to the invoice on the order's page.
- **E17 (legal pages):** a link to the contact page in the layout, once that page exists.
- **#89 (the mail service):** look at one real email in Gmail, in Outlook and on an iPhone.

## Questions on the ticket, and how they were settled

All are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "What our emails look like and say". The owner can change them.

1. **What names the shop in an email?** The name PolluxKart. The registered name, address and GSTIN stand on the website and on each invoice.
2. **The wording:** as in the files, and the drafts above.
3. **Which languages?** English, like the website.
4. **Is the invoice attached to the email, or linked?** Linked.
5. **Open tracking?** No.
6. **Other fonts where ours are missing?** Yes, Arial.
