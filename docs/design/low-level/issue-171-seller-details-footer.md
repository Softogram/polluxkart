# E17-03 Seller details in the footer

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-29), in `api/invoice/`, `api/catalog/`, `api/app/`, `web/src/components/store/` and `web/src/app/admin/tax-settings/`.**
Ticket: #171 (E17-03), part of epic #27.
Test plan: [../test/issue-171-seller-details-footer.md](../test/issue-171-seller-details-footer.md)

## Words used below

- **Seller details:** who sells in this shop: the legal name, the registered address and the GSTIN.
- **Legal name:** the name on the GST certificate, which may differ from the shop's brand, PolluxKart.
- **GSTIN:** the 15 letters and digits under which the tax office knows a business.
- **Customer care:** where a shopper asks a question, here one email address and one phone number.
- **Grievance officer:** the person whom the law names for complaints. A grievance is a complaint.
- **Designation:** a person's job title, such as "Proprietor".
- **Footer:** what stands below every page for shoppers (`ShopFooter`, #118).
- **Kept answer:** an answer of the API that the website's server keeps and shows to everybody, under a name called a tag (#72).
- **Event:** a note that one part of the API writes in the same transaction as its change, and that another part acts on afterwards. It is kept until that part has acted on it.
- **Audit entry:** a line in the history of changes that says who changed what, from what, to what (#104).

## What was already decided before this document

- **Shoppers see the legal name as on the GST certificate, beside the brand** (owner decision, 2026-09-17, [decisions.md](../../platform/decisions.md), "Business details for the site, invoices and legal pages").
- **Shoppers see a support email and phone, and no opening hours** (owner decision, 2026-09-17).
- **The owner is the grievance officer and the contact for personal data,** with the printed name and designation of the GST certificate (owner decision, 2026-09-17, [#45](issue-45-business-details.md)).
- **The values stand only in the owner's private operations reference** (owner decision, 2026-09-17), and were checked against the GST certificate on 2026-12-23. They never stand in this repository, a ticket, a test or a log: an admin types them in.
- **The footer reads the seller from the tax settings,** so there is one place to change them (delegated choice, 2026-12-25, "The shop's tax settings").
- **Shoppers see a change at once,** never an old copy (delegated choice, 2026-12-20, "How quickly shoppers see a change", #72).
- **Rule 7 of the [service boundaries](../high-level/service-boundaries.md):** invoice may depend only on notification and audit, and only catalog tells the website about a change.

## What the law asks

The Consumer Protection (E-Commerce) Rules, 2020 (G.S.R. 462(E) of 23 July 2020), read on 2026-12-29 in [a copy of the rules with their later changes](https://www.legitquest.com/act/consumer-protection-e-commerce-rules-2020/91C8):

- **Rule 3(1)(f):** a shop that owns its goods and sells them itself is an "inventory e-commerce entity". That is PolluxKart.
  Rule 5, about marketplaces that sell for others, does not apply to it.
- **Rule 4(2):** every e-commerce entity provides, "in a clear and accessible manner on its platform", its legal name, the address of its headquarters and of every branch, the name and details of its website, and the contact details of customer care and of the grievance officer, "like e-mail address, fax, landline and mobile numbers".
- **Rule 4(4):** it names a grievance officer, and "shall display the name, contact details, and designation of such officer on its platform".
- **Rule 4(5):** that officer acknowledges a complaint within 48 hours and settles it within one month. That is the process of #172, not of this ticket.

So:

- **The grievance officer stands in the footer directly,** with the name, the designation, the email and the phone.
  The rules ask to "display" them on the platform. A link to a page is not plainly that, and `/grievance` does not exist before #170.
- **The GSTIN is not asked by these rules** for a shop that sells its own goods.
  It is shown anyway, as [compliance.md](../../product/compliance.md) says, because a careful shopper and Razorpay's review of the website look for it, and it costs one line.
- **The website's name is the logo with the shop's name,** which stands above the details, and its address is the one in the browser.
- **What the text leaves open** is asked on #171 for the owner's lawyer (#173), and nobody waits: whether a footer on every page counts as "clear and accessible", and whether one email and one mobile number are enough contact details.

## The change

```
+--------------------------------------------------------------------------+
| PolluxKart                   What we sell          Your account           |
| who we are                   Audio, ...            My account, ...        |
+--------------------------------------------------------------------------+
| Who sells                    Customer care         Grievance officer      |
| Legal name     ...           Email   ...           Name          ...      |
| Address        ...           Phone   ...           Designation   ...      |
| GSTIN          ...                                 Email         ...      |
|                                                    Phone         ...      |
+--------------------------------------------------------------------------+
```

| Part | What it does |
|---|---|
| `invoice.store_contact` | One row: the email and phone of customer care, and the name and designation of the grievance officer, with a version of its own |
| `PUT /api/v1/admin/invoices/settings/contact?version=N` | An admin changes them |
| `GET /api/v1/seller` | What every page shows about the seller, for everybody, or nothing while a part is missing |
| `SellerChanged`, `SellerOutdated` | Events that bring the news of a change to the website at once |
| `sellerIfAny()` | The website's server asks for the seller once for all visitors, and keeps the answer under the tag `seller` |
| `SellerDetails` | The part of the footer that shows them |
| "Customer care and complaints" | A third form on `/admin/tax-settings` |

### Where the values are kept

The legal name, the GSTIN, the registered address and its state are those of the tax settings (#154), so the footer and the invoices can never disagree.
What the footer needs beyond them is kept beside them, in the invoice service, in a new table of one row:

| Field | Rule |
|---|---|
| Customer care email | An email address, as the browser's email field takes it, of at most 254 signs |
| Customer care phone | A mobile number of 10 digits, beginning with 6, 7, 8 or 9. `+91`, `0`, spaces and hyphens in front or between are put right |
| Grievance officer's name | At most 100 letters |
| Their designation | At most 100 letters |

- **All four or none,** like the details, so no page ever shows half a contact.
  The database refuses anything else (`store_contact_all_or_none`), and the running shop may neither add a row nor delete one.
- **A version of its own,** like the signature's.
  So saving the contact never makes another admin's open form of the details look old, and **a form of the details that does not know the contact can never empty it.**
  That matters for one release, while the old website still runs beside the new API: its form sends what it knows, and the contact is not part of it.
- **The grievance officer is reached at the email and phone of customer care.**
  The owner is both (owner decision, 2026-09-17), and #45 recorded the same email and phone for the officer.
  The public answer still names the officer's own email and phone, so that another person with other contact details later changes the settings and not the website.
- **The contact is the shop's,** printed on every page by law, so the history of changes may show it, as it shows the legal name and the GSTIN.

### The API

| Address | Who | Answers |
|---|---|---|
| `GET /api/v1/admin/invoices/settings` | An admin with the code | Also `contact {supportEmail, supportPhone, grievanceOfficerName, grievanceOfficerDesignation, version}`, each null until typed in |
| `PUT /api/v1/admin/invoices/settings/contact?version=N` | An admin with the code | 204. An old version is 409 `concurrent_update`, and nothing changes |
| `GET /api/v1/seller` | Everybody | `{"seller": null}`, or the legal name, the GSTIN, the address with its state, customer care and the grievance officer |

- **`GET /api/v1/seller` answers only when all of it is there:** the details of #154 and the contact of this ticket.
  Until then it answers `{"seller": null}` with 200, because a missing seller is no error of the shop's pages, and a refusal would fill the browser's list of errors.
- **It never names the invoice prefix, the signature, its fingerprint, the versions, or whether something is missing.** Those are for admins.
- **One query,** of three tables of one row each, whatever the visitor.
- **Every change of the contact writes one audit entry** in the same transaction, `SELLER_CONTACT_CHANGED`, with each field that changed. A save that changes nothing leaves no trace.
- **A field that breaks its rule is named** with 400 `validation_failed` and `errors[].field`, as every form of the API does.

### A change reaches every page at once

The website keeps the answer of `GET /api/v1/seller` for everybody, so no page waits for it.
After a change the website must forget it at once, or a shopper would read the old address for up to five minutes.

```
invoice ---SellerChanged---> app ---SellerOutdated---> catalog ---"seller"---> website
```

1. **invoice publishes `SellerChanged`** in the transaction of a change of the contact, and of a change of the details that a page shows: the legal name, the GSTIN, the address or the state.
   A new invoice prefix or signature changes nothing on a page, and tells nobody.
2. **`app` passes it on as catalog's `SellerOutdated`.** invoice may not depend on catalog (Rule 7), and the program may hear everybody, as it does for a deleted account's reviews (#160).
3. **catalog tells the website the tag `seller`,** as it does for a new price, and tries again later when the website does not answer.

Each step is an event that is kept until it was acted on, so a news is never lost when the API stops in between.
Without any news the website still asks again after five minutes (#72).

### The footer

- **`ShopFrame` asks for the categories and the seller at the same time,** with one kept answer each, so a page's number of calls does not grow with the shop.
- **A page opens without the seller when the API does not answer,** as it does without the categories (#118), and the problem is written into the log.
  A page that was kept goes on showing what was kept.
- **It never reads a cookie,** because it stands on pages that are kept for everybody.
- **Three groups under the links:** "Who sells", "Customer care" and "Grievance officer", each a list of a label and its value, so a screen reader says "GSTIN" before the number.
- **The email opens the email app (`mailto:`), and the phone calls (`tel:+91...`).** Each link is 44 pixels high, and a long address breaks rather than making the page wider than a phone.
- **The phone is written as in the address book,** "98765 43210", and the link carries `+91`, so it calls from abroad too.
- **The state is written in words,** as everywhere else in the shop.
- **Every page for shoppers has it,** because the frame stands around every page in `(shop)/` and around the page "not found" (#118).
  **No page of admin has it.** Admin has a frame of its own.

### What admins see

`/admin/tax-settings` gets a third form, "Customer care and complaints", after "The details" and before "The signature".

- The page's first sentences say what an invoice still needs, as before, and now also what every page still needs: "The pages of the shop do not say who sells yet. They still need the details and customer care and the grievance officer."
  Once everything is there: "Every page of the shop shows who sells."
- The hints say where each value appears: on every page, with a tap that calls or writes.
- A mistake stands at its field, what was typed stays, and after 409 the form says that somebody else was faster, like the other forms of the page.
- The history of changes has the new action in the group "Invoices", and leads to the page.

### A criterion of the ticket, changed

The ticket asked that "a missing value stops the build or start-up instead of showing a blank".
The values are typed in on a running shop, after it started, so nothing can be missing at the build or the start.
In its place:

- **A page never shows half a seller:** all of it or nothing (`GET /api/v1/seller` and the rule of the table).
- **The admin page says in words what is missing,** until all of it is there.
- **The launch checks it:** a line on #186 says that the footer must show the seller on the real shop before it opens.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A new shop | No seller in the footer. `/admin/tax-settings` says what is missing |
| The details are there, the contact is not, or the other way round | No seller in the footer, and the page names the part that is missing |
| The API does not answer | The page opens without the seller and without the categories, or shows what was kept |
| The news of a change gets lost | The website asks again after five minutes |
| The old website runs beside the new API during a release | Its form of the details does not send the contact, and the contact stays. It does not know the tag `seller`, refuses that news with 400, and the news is tried again until the new website runs |
| Two admins save the contact at once | Exactly one wins. The other gets 409, and their typing stays in the form |
| A long legal name, email or address | It goes on in the next line, also on a phone of 320 pixels |
| An admin types `+91 98765-43210` | It is kept as `9876543210` |
| An admin saves what the shop keeps already, typed in another way | Nothing changes, and nothing is written down. The page says "Saved.", and the form shows what was typed until the page is opened again, as the form of the details does |
| A landline or a toll-free number | Refused: the form asks for a mobile number. See "What is cut" |
| An issued invoice | Keeps the seller that it was issued with. Nothing here touches the papers |

## Questions on the ticket, and how they were settled

The ticket's four questions, all settled as delegated choices (2026-12-29) in [decisions.md](../../platform/decisions.md), "Seller details in the footer":

1. **Where do the values come from?** From the tax settings that admins type in for the invoices (#154), with the contact beside them.
2. **The grievance officer directly, or a link?** Directly: the rules say "display" (rule 4(4)), and the page `/grievance` comes with #170.
3. **On admin pages too?** No. They have a frame of their own, and nobody buys there.
4. **Do the phone and the email open an app when tapped?** Yes, with `tel:` and `mailto:`.

**Asked on #171 for the owner's lawyer (#173), and nobody waits:** whether the footer of every page is "clear and accessible" enough, and whether one email and one mobile number are enough contact details for both customer care and the grievance officer.

## What later tickets must do

- **#170 (the legal pages):** `/contact` and `/grievance` take their values from `sellerIfAny()` in `web/src/lib/seller.ts`, and say nothing while it is null.
  Their links join the footer with them.
- **#172 (complaints):** the 48 hours and the month of rule 4(5), and the number that rule 7(1)(f) gives each complaint, are its process.
- **#181 (the guide for the owner's family):** typing in the details and the contact.
- **#186 (launch):** an admin types the real values in at `/admin/tax-settings` on the real shop, and somebody looks at the footer of a page on a phone before the shop opens.
- **Emails** name the shop only. Whether they show the seller too is a later wish.

## What is cut

- **A separate email and phone for the grievance officer.** The owner is the officer, and the answer of the API has room for them when another person takes over.
- **Landline and toll-free numbers.** The shop's number is a mobile one; another kind needs a rule for how it is written.
- **Opening hours** (owner decision, 2026-09-17), fax, WhatsApp and social media.
- **The seller in emails and on admin pages.**
- **Branches.** The shop has one address.
