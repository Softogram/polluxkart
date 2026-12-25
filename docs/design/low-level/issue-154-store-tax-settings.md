# E15-01 The shop's tax settings

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-25), in `api/invoice/`, `api/order/` and `web/src/app/admin/tax-settings/`.**
Ticket: #154 (E15-01), part of epic #25.
Test plan: [../test/issue-154-store-tax-settings.md](../test/issue-154-store-tax-settings.md)

## Words used below

- **GST (Goods and Services Tax):** India's tax on sales, inside every price of the shop.
- **CGST and SGST, or IGST:** GST in two halves, for the country and for the state, when the goods stay in the shop's state; or in one part when they go to another one.
- **UTGST:** what takes the place of SGST in five union territories. It is not built.
- **GSTIN:** the 15 letters and digits under which the tax office knows a business.
  Two digits name the state, ten are the business's number for income tax (PAN), one counts its registrations in that state, one is a Z, and the last is a check character.
- **Check character:** a letter or digit worked out from all the others, so that a mistyped number gives itself away.
- **Invoice prefix:** what every invoice number begins with, such as `PK` in `PK/26-27/000123`.
- **Legal name:** the name on the GST certificate, which may differ from the shop's brand.
- **SHA-256:** a fingerprint of a file, 64 letters and digits.
  In practice, two different files never have the same one, and nobody can make the file from it.
- **Version:** a number that grows with each change, so an admin cannot undo, without noticing, what another one saved a moment before.
- **Audit entry:** a line in the history of changes that says who changed what, from what, to what (#104).

## What was already decided before this document

- **The shop has a GSTIN and issues GST invoices** (owner decision, 2026-09-13).
- **The shop is registered in Uttar Pradesh:** CGST and SGST inside it, IGST elsewhere (owner decision, 2026-09-17).
- **Invoices show the legal name,** and carry a picture of a signature (owner decision, 2026-09-17).
- **The settings belong to the invoice service,** and others read them only through `InvoiceApi` (owner decision, 2026-09-13, "Services are independent").
- **A placed order keeps what it was sold with,** its taxes and the shop's state too (#133).

## Why

GST Rule 46 lists what an invoice must say about the seller: name, address, GSTIN and signature ([compliance](../../product/compliance.md), section 5).
The first version had no place for them, and no invoice.
Until now, the shop's state was a constant in the code of the checkout.

The real values are the owner's.
They never stand in this repository, a ticket, a test or a log: an admin types them in.

## The change

### What is kept

| Field | Rule |
|---|---|
| State | One of the 36, but not one of the five that charge UTGST. A new shop has Uttar Pradesh |
| Legal name | At most 100 letters |
| GSTIN | Its form, its check character, and its first two digits those of the state |
| Registered address | Two lines of at most 100 letters, the second may be empty; a town of at most 50; a pincode of 6 digits, not beginning with 0 |
| Invoice prefix | 1 to 3 capital letters or digits |
| Signature | A JPEG whose longer side has 200 to 600 pixels |

- **The state is always there,** because the checkout needs it before an admin has typed anything in.
- **The other typed fields come all together or not at all.**
  So no part of the shop ever meets a name without a GSTIN, and "complete" has one meaning: the details and the signature are there.
- **Small letters and spaces are put right,** because people copy a number with them.
- **Three characters for the prefix:** an invoice number has at most 16 signs, and `/26-27/000123` takes 13.

### The check character of a GSTIN

Each of the first 14 signs counts as its place in `0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ`, and every second one counts twice.
A result above 35 counts as its two digits to the base of 36.
The last sign fills the sum up to a multiple of 36.

One wrong sign is always noticed, and two neighbours that changed places nearly always.
It says nothing about whether the number exists: only the tax office knows that.
`GstinTest` compares it with numbers that a separate program worked out.

### Where it is kept

Two tables in the schema `invoice`, the first of this service:

- **`store_settings`:** one row with the typed fields and a `version`.
- **`store_signature`:** one row with the picture (`bytea`), its SHA-256 and a `version` of its own.

The migration adds both rows.
The running shop (`pk_app`) may read and change them, but neither add a second one nor delete the first.
Every rule of the table above stands in the database too, but for the check character.

**Two versions,** because they are two forms: with one version, saving a new picture would make a half-typed form of another admin look old, or worse, make an old form look new.

### The signature

Whoever has a picture of the signature can sign as the shop.

- **It never gets a public address.** The pictures of products lie in a store that everybody can read (#108), so the signature is not there but in the database.
  Only an admin who entered their code gets it back, with `Cache-Control: no-store`, so no copy stays behind.
  It comes from the shop's own address, which product pictures never do. That is safe because the file is our own painting and every answer says `X-Content-Type-Options: nosniff`, so no browser takes it for a page or a script.
- **The history says that it changed, with its SHA-256,** never the picture.
- **The browser makes a small JPEG of whatever the admin chose** (`asJpeg`, which the pictures of products use too).
  Printed 5 cm wide, 600 pixels are as fine as a printer prints.
- **The server paints it anew.** So nothing else of the file is kept, such as where a phone took it, or something hidden that every invoice would then carry.
  It reads the size before it paints, refuses a file that ends too early, and one with more than 20 passes, which would keep the server busy.
- **The reading of a JPEG is a small copy of media's.** The invoice service may not call media, and the shared kernel holds no logic of a service.
- The API takes at most 128 KB, its limit for every request but the upload of a product's picture.

### The API

| Address | Does | Answers |
|---|---|---|
| `GET /api/v1/admin/invoices/settings` | Reads everything but the picture | The fields, `version`, `signature {sha256, version}`, `complete` |
| `PUT /api/v1/admin/invoices/settings?version=N` | Changes the typed fields | 204 |
| `GET /api/v1/admin/invoices/settings/signature` | The picture | `image/jpeg`, or 404 `signature_not_found` |
| `PUT /api/v1/admin/invoices/settings/signature?version=N` | Another picture | 204 |

- **Only admins who entered their code** may call them, because they begin with `/api/v1/admin/`.
- **An old version answers 409 `concurrent_update`,** and nothing changes. The change holds the row, so of two at once exactly one wins.
- **Every change writes one audit entry** in the same transaction: `TAX_SETTINGS_CHANGED` with each field that changed, before and after, or `TAX_SIGNATURE_CHANGED`.
  A save that changes nothing leaves no trace.
- **What is wrong is named by its field.** A field that breaks its own rule answers 400 `validation_failed` with `errors[].field`.
  What the fields say together has a code that begins with the field:

| Code | Means |
|---|---|
| `state_charges_utgst` | A shop in this union territory charges UTGST |
| `gstin_mistyped` | The check character does not fit |
| `gstin_of_another_state` | The first two digits are not those of the state |
| `signature_unreadable` | Not a whole JPEG |
| `signature_wrong_size` | The longer side has fewer than 200 or more than 600 pixels |

A refused GSTIN is not written into the log.

### What other services read

`InvoiceApi.taxDetails()` answers `StoreTaxDetails`: the state, the seller (legal name, GSTIN and address, or null) and whether everything is complete.
It has no signature, because only the invoice needs that.

### The checkout

`Quotes` asks `InvoiceApi` for the state in place of its constant `Quotes.SHOP`.
That is one more call for each quote, whatever the number of lines.

- **The quote keeps the state that it was taxed with** (`Quote.shop()`), and the order stores that one.
  Read a second time, the state could have changed in between, and an order would name another state than its taxes.
- **A change counts from the next quote on.** A placed order keeps its taxes.
  The total does not change, because prices hold the GST already. Only its parts do.
- **When the settings cannot be read, there is no quote,** as with every other part of it. Guessing a state would charge the wrong tax.

### What admins do

`/admin/tax-settings`, "Tax settings" in the admin menu after "Coupons":

- One sentence says what an invoice still needs, or that everything is there.
- "The details" is a form with a hint at each field that needs one, and "The signature" shows the picture and takes another one.
- A mistake stands at its field, and what was typed stays.
- **No question before saving,** unlike the delivery fee: the state is the only field that changes a checkout, and a wrong one is refused, because the GSTIN names the state too.

The history of changes has a new group, "Invoices", and leads from each entry to the page.

## Edge cases

- **A new shop:** the checkout works, with Uttar Pradesh. `InvoiceApi` says "not complete".
- **The shop moves to another state:** its GSTIN changes too, so both are saved together, and one without the other is refused.
- **A form that was open while another admin uploaded a signature** can still be saved.
- **The same picture once more:** the same file comes out of the painter, so nothing changes.
- **An empty second line of the address** is kept as none, never as an empty text.

## Questions on the ticket, and how they were settled

**Asked on #154 (2026-12-25), because they are about the law or the owner's to choose.** Nobody waits for the answers:

1. **May the prefix change once invoices exist?** Recommended: only before the first invoice of a financial year.
   There are none yet, so the page lets an admin change it, and #155 enforces the rule.
2. **Which prefix?** Recommended `PK`. An admin types it in.
3. **Refuse to ship while the settings are incomplete?** Recommended: yes. #155 and #149 refuse; here `InvoiceApi` says whether they are complete.

**Answered by the owner before:** a picture of the signature, and a shop in a state (2026-09-17).

**Settled as delegated choices** ([decisions.md](../../platform/decisions.md), "The shop's tax settings (2026-12-25)"): the check of the GSTIN, the five territories refused, the footer that reads from here, and how the signature is kept.

## What later tickets must do

- **#155, invoice numbers:** BUILT (2026-12-25), see [its design](issue-155-issue-invoices-gapless-numbering.md). Take the prefix from the settings, refuse to issue an invoice while they are not complete, and refuse another prefix once the financial year has an invoice.
  Copy the seller's details into the invoice, so a later change never alters it.
  With a prefix of three signs, a number has room for six digits and no more, so the invoice after number 999999 of a year needs an answer: #155 refuses it.
- **#156, the PDF:** BUILT (2026-12-25), see [its design](issue-156-invoice-pdf-download.md). It draws the signature that the invoice kept (`signatures`, #155), inside this service, without an address.
- **#149, shipping:** refuse to ship while the settings are not complete, before anything else happens.
- **#171, the footer:** read the seller from `InvoiceApi.taxDetails()` through a public address of its own, without the prefix and without the signature.
- **#181 and the launch (#185, #186):** an admin types the real values in before the shop opens, because every new database starts without them.

## What is cut

- **Several GSTINs or branches.** The shop has one.
- **UTGST.** The shop is in a state.
- **Asking the tax office whether a GSTIN exists.** It needs a contract with a provider, and the owner has the certificate.
- **Taking the signature away without a new one.** An invoice needs one.
- **Cutting the picture to the signature.** The hint asks for a picture with nothing else on it.
