# Compliance: the rules an Indian online store must follow

Parent: [product/](README.md) | Index: [docs/](../README.md)

**Status: DRAFT (2026-09-13).**
This is an engineering checklist, not legal advice.
The legal pages need a lawyer's review, and the invoice needs a chartered accountant's sign-off, before launch.

## Glossary

- **GST (Goods and Services Tax):** India's tax on sales.
- **GSTIN:** the shop's 15-character GST registration number.
- **HSN code:** the tax category code for a product, 4 to 8 digits.
- **CGST, SGST, IGST:** central, state and integrated GST. A same-state sale splits the tax into CGST and SGST; a sale to another state charges IGST.
- **MRP (Maximum Retail Price):** the highest price a packaged product may be sold for in India.
- **DPDP Act:** the Digital Personal Data Protection Act, 2023, India's data protection law.
- **CCPA:** the Central Consumer Protection Authority, which issues consumer protection guidelines.

## 1. Pages the store must publish

Razorpay reviews the website before activating a merchant account, and consumer protection rules expect these to be easy to find.

| Page | Path (planned) | Must contain |
|---|---|---|
| About | `/about` | Who runs the store |
| Contact | `/contact` | Email, phone, registered address |
| Grievance officer | `/grievance` | Name, designation, contact; acknowledges complaints within 48 hours and resolves within one month |
| Terms and conditions | `/terms` | Terms of sale and use |
| Privacy policy | `/privacy` | What data is collected, why, who processes it, how to exercise rights |
| Returns and refunds | `/returns-refunds` | Return window, condition, refund method and timeline |
| Cancellation | `/cancellation` | When and how an order can be cancelled |
| Shipping and delivery | `/shipping-delivery` | Delivery areas, times, fees, cash on delivery rules |
| Warranty | `/warranty` | How brand warranty claims work |

The footer of every page shows the seller's legal name, address, GSTIN and contact details.
**Built (#171, 2026-12-29):** the footer of every page for shoppers shows the legal name, the registered address with its state, the GSTIN, the email and mobile number of customer care, and the name, designation, email and mobile number of the grievance officer.
Admins type them in at `/admin/tax-settings`, and no value stands in the code.
Until all of it is there, the footer shows no seller at all, and that page says what is missing.
Design: [../design/low-level/issue-171-seller-details-footer.md](../design/low-level/issue-171-seller-details-footer.md).

## 2. Consumer Protection (E-Commerce) Rules, 2020

- Seller details (legal name, address, GSTIN, contact) visible on the site.
  Rule 4(2) asks every e-commerce entity for its legal name, the address of its headquarters and branches, the name and details of its website, and the contact of customer care and of the grievance officer, "in a clear and accessible manner on its platform".
  Rule 4(4) asks it to display the grievance officer's name, contact details and designation.
  The shop sells its own goods, so it is an "inventory e-commerce entity" (rule 3(1)(f)), and rule 5, about marketplaces, does not apply.
  These rules do not ask for the GSTIN; it is shown anyway (#171).
- A grievance officer with the timelines above.
- Return, refund, exchange, warranty, delivery and payment terms shown before purchase.
- Country of origin shown on each product page.
- The total price shown as a single figure with its breakdown before payment.
- No pre-ticked consent boxes.
- No manipulated prices or fake reviews.

## 3. Legal Metrology (Packaged Commodities) Rules

These rules say what must stand on a box. Since 2018 an online shop must show nearly the same (rule 6(10)), and only the month of manufacture may be left out.
Read on 2026-12-20 in [a law firm's copy of the rules with all changes up to February 2026](https://www.khaitanco.com/sites/default/files/2026-03/Legal%20Metrology%20%28Packaged%20Commodities%29%20Rules%202011.pdf).
The lawyer who reviews the legal pages should confirm this table.

| What shoppers must see | Where the shop has it from | State |
|---|---|---|
| MRP, with all taxes | Each version of a product. The selling price never exceeds it, and the database enforces that | Built (#107) |
| Name and address of the manufacturer or importer | A field of the product. Without it, the product cannot be on sale | Built (#107) |
| Country of origin | A field of the product, chosen from a list. Without it, the product cannot be on sale | Built (#107) |
| What kind of thing it is | The name of the category, which every product has | Built (#105) |
| How many pieces are in the box | A field of the product. It is 1 when nobody says anything | Built (#113) |
| Their size, where it matters | A specification of the category, such as "Length" for a cable | The admin who sets up the category adds it |

**Imported goods need a filter by country of origin, and shoppers must be able to sort by it** (rule 6(10-A), in force since 2026-07-01).
That is why the country is a choice from a list: with free text, "China" and "Made in china" would be two countries.
The page of a product shows all of the table (#113).
The API has both since #109. The pages of categories (#112) and brands (#114) and the search offer them.

## 4. CCPA guidelines on dark patterns, 2023

The store never uses:
- False urgency ("only 2 left" when it is not true, fake countdown timers).
- Drip pricing (fees revealed only at the last step).
- Basket sneaking (adding items or donations without asking).
- Confirm shaming (guilt-tripping text on a "no thanks" button).
- Fake reviews or ratings.

## 5. GST invoices

- The invoice is issued when goods leave the shop, which the system treats as the moment an order is marked shipped.
- Invoice numbers are sequential with no gaps within a financial year (April to March), unique, and at most 16 characters.
- The invoice carries the fields GST Rule 46 requires: supplier name, address and GSTIN; invoice number and date; buyer name and address; place of supply; HSN code, description, quantity, taxable value, rate and tax amounts per line; total; signature.
- Parcels that come back and accepted returns after invoicing produce credit notes, not edited invoices. A credit note has a number of its own series, without a gap (built in #157, [the design](../design/low-level/issue-157-credit-notes.md)).
- The credit note is a PDF for the buyer and for admins, with the fields that Rule 53(1A) of the CGST Rules requires: supplier name, address and GSTIN; the words "Credit note"; its number and date; buyer name and address with the state and its code; number and date of the invoice; taxable value, rate and tax; signature (built in #388, [the design](../design/low-level/issue-388-credit-note-pdf.md)).
- A credit note lowers the tax only until 30 November after the financial year of the sale (Section 34 of the CGST Act). A later one is issued and marked, and the accountant decides.
- The data for the GSTR-1 return is exported for the accountant, for a month or a quarter: sales to another state above ₹1 lakh one by one (Rule 59(4), since 1 August 2024), all others by state and rate, credit notes, the summary by HSN code, and the numbers that were used (built in #158, [the design](../design/low-level/issue-158-gstr1-export.md)).
  The shop files nothing itself.
- Invoices are kept for the retention period GST law requires, even when a shopper deletes their account (built in #167).
- E-invoicing (IRN generation) applies only above a turnover threshold and is out of launch scope.

The calculation rules live in [../design/high-level/data-model.md](../design/high-level/data-model.md).

## 6. DPDP Act, 2023

- A plain-language notice at sign-up and in the privacy policy listing what is collected, why, and which processors see it (AWS, Razorpay, Google, and Sentry for reports of errors).
  A report holds no personal data, and is kept in the EU (#178). The notice names Sentry anyway (owner decision, 2026-12-22).
- Consent for marketing is separate from what is needed to fulfil an order, and withdrawing it is as easy as giving it.
- Shoppers can download their data (built in #166, [the design](../design/low-level/issue-166-account-data-export.md)), correct it, and delete their account (built in #167, [the design](../design/low-level/issue-167-account-deletion.md)).
  What stays is the order with its invoice and credit note, for 8 years. Two questions about it are asked on #167: whether a part of an order may go sooner, and whether something of the account must be kept for a year.
- A named contact for data requests.
- A breach response runbook and a data retention schedule.
- Personal data never appears in logs.

## 7. Payments

- Razorpay requires the pages in section 1 on the registered website, visible products and prices in rupees.
- Card data never touches our servers; Razorpay's checkout handles it.
- Refunds go back through Razorpay to the original payment method.

## See also (do not follow recursively)

- [../platform/security.md](../platform/security.md) - how personal data is protected in the system
- [../services/invoice/README.md](../services/invoice/README.md) - the service that issues invoices
