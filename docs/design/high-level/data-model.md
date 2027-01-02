# Data model

Parent: [high-level/](README.md) | Index: [docs/](../../README.md)

**Status: PROPOSED (2026-09-13).** Written from the plan the owner approved on 2026-09-13. Owner decisions are marked in [decisions.md](../../platform/decisions.md); everything else here is confirmed or changed in its GitHub ticket before anything is built on it. Tables are created ticket by ticket as Flyway migrations. So far `platform` (#60), `notification` (#101) and the first two tables of `identity` (#91) exist.

## Conventions for every table (decided 2026-09-13)

- **One schema per service.** No foreign key or join crosses schemas; cross-service references are ids only. See [service-boundaries.md](service-boundaries.md).
- **Ids** are UUIDv7 (`uuid` columns defaulting to PostgreSQL 18's `uuidv7()`), so they sort roughly by creation time.
- **Money** is `bigint` paise. Never `float`, `double` or a decimal in JSON.
- **Tax rates** are `integer` basis points (1800 means 18%).
- **Time** is `timestamptz`. The server runs in UTC; dates that matter to people (invoice date, financial year) are computed in `Asia/Kolkata`.
- **Status** columns are `text` with a `CHECK` constraint listing allowed values, which is easier to change than a database enum type.
- **Mutable aggregates** carry a `version` column for optimistic locking (a check that nobody else changed the row since it was read).
- **Every invariant** that can be a constraint is one: `NOT NULL`, `UNIQUE`, `CHECK`, and foreign keys within a schema.
- **Extensions:** `citext` for case-insensitive emails and codes. `pg_trgm` is installed too, and nothing uses it since the search was built without it (#110).
- **Roles:** `pk_migrator` changes the schema; `pk_app`, which the running shop uses, reads and writes rows.
- **Append-only** means that `pk_app` can add rows and never change or delete them. The database refuses, whatever the code does.

## identity

| Table | Key columns and constraints |
|---|---|
| `users` | **Built (#91, #92):** `email citext UNIQUE`, always a confirmed address, and empty exactly for a deleted account (#167), `password_hash` (empty for who only uses Google), `google_subject UNIQUE` (#96, Google's number for the person), `role CHECK IN ('CUSTOMER','ADMIN')`, `status CHECK IN ('ACTIVE','DISABLED','DELETED')`, `created_at`. `name` (#99, optional). `deleted_at` (#167): a deleted row holds nothing personal and never changes again, and a trigger deletes everything of identity that hangs on it. Planned: `phone`, `phone_verified_at` (for phone OTP later), `version` |
| `registrations` | **Built (#91).** Who filled in the form and has not used the link yet: `email citext`, `password_hash`, `token_hash UNIQUE`, `expires_at`, and since #168 `asked_at`, `policy_version` and `marketing_emails`, the choices of the form until the account begins. Deleted once used or over |
| `password_resets` | **Built (#94).** Links to a new password: `user_id`, `token_hash UNIQUE`, `expires_at`. Deleted once one is used, or over |
| `user_sessions` | **Built (#92, #93).** Who is signed in, once for each browser: `user_id`, `token_hash UNIQUE`, `browser` (a name such as "Chrome on Android"), `created_at`, `last_used_at`, `code_entered` (#97, for admins). Both limits are computed from the two moments. Deleted at sign-out or once over |
| `authenticators` | **Built (#97).** The app on an admin's phone: `user_id` (primary key), `app_key` (encrypted), `last_step` (the last code that was used, empty until the first one), `created_at` |
| `addresses` | **Built (#99).** `user_id`, `name`, `phone`, `line1`, `line2`, `landmark`, `city`, `state` (an `IndianState` in the code, which knows the GST number), `pincode CHECK (pincode ~ '^[1-9][0-9]{5}$')`, `created_at`, `chosen_at` (the last choice is the default) |
| `consents` | **Built (#168).** `user_id`, `purpose CHECK IN ('TERMS_AND_PRIVACY','MARKETING_EMAILS')`, `policy_version`, `granted_at`, `withdrawn_at` (only this may change, and only once), at most one without an end for each shopper and purpose |
| `data_requests` | **Built (#166, #167).** Each request for a copy of a shopper's data, or for the deletion of their account: `user_id`, `kind CHECK IN ('EXPORT','DELETE')` (`DELETE` since #167), `status CHECK IN ('STARTED','DONE','FAILED')`, `asked_at`, `answered_at` (empty while `STARTED`, never before `asked_at`). Only the answer may change, and only once; the shop never deletes a row, and it stays when its account is deleted |
| `farewells` | **Built (#167).** `user_id` (primary key), `email citext`, `created_at`: where the last email of a deleted account goes. A row is there for some moments, and at most a week when the email cannot be written |

## catalog

| Table | Key columns and constraints |
|---|---|
| `categories` | **Built (#105).** `parent_id` (within schema, and the parent has none itself), `slug UNIQUE` (never changes), `name`, `hsn_code` and `gst_rate_bps` (what a new product begins with), `version`. **#436:** `icon` (one of 24 names, or none) and `picture_id` (a picture of media, without a foreign key), only for a category at the top |
| `spec_fields` | **Built (#105).** `category_id`, `key` (never changes), `label`, `kind CHECK IN ('TEXT','NUMBER','YES_NO','CHOICE')` (never changes), `unit` (only for a number), `group_name`, `choices` (only for a choice, in order), `filterable` (not for a text), `comparable`, `is_variant` (only for a choice), `position`, `version`, `UNIQUE (category_id, key)` |
| `brands` | **Built (#106).** `slug UNIQUE` (never changes), `name` (unique in any letters, `UNIQUE (lower(name))`), `version` |
| `products` | **Built (#107).** `slug UNIQUE` (never changes), `brand_id`, `category_id`, `name` (unique in any letters for each brand), `model_number`, `description` (as it was typed), `hsn_code` (4, 6 or 8 digits), `gst_rate_bps CHECK (gst_rate_bps BETWEEN 0 AND 4000)`, `warranty_months`, `country_of_origin` (two letters, such as `IN`), `maker` (manufacturer or importer), `pieces CHECK (pieces BETWEEN 1 AND 1000)` (in one box, #113), `status CHECK IN ('DRAFT','PUBLISHED','ARCHIVED')`, `published_at` (the first time; from then on it is never deleted), `version`. What the law asks for may be missing only as long as it is not `PUBLISHED`. |
| `skus` | **Built (#107).** `product_id`, `code UNIQUE`, `mrp_paise`, `price_paise`, `CHECK (price_paise > 0 AND price_paise <= mrp_paise)`, `weight_grams`, `is_active`, `position` |
| `sku_option_values` | **Built (#107),** named `sku_options`. `sku_id`, `field_id`, `value`, one for each specification that makes versions |
| `product_specs` | **Built (#107).** `product_id`, `field_id`, and exactly one of `text`, `number` and `yes_no` |
| `product_images` | **Built (#108),** named `product_pictures`. `product_id`, `position` (1 to 12), `picture_id` (id from media, once for each product), `alt` (1 to 200 letters), and for a picture of some versions only `field_id` and `value`, such as the colour and "Blue" |
| `news_bar` | **Built (#438).** One row (`id` is true): `sentence` (null without a bar, or 1 to 120 letters) and `version`. The running shop may read and change it, and never add a row or delete it |

GST rates are stored per product rather than as a fixed list of slabs, because the slabs were rationalized in 2025 and can change again.

## media

| Table | Key columns and constraints |
|---|---|
| `media_assets` | **Built (#108),** named `pictures`. `sha256 UNIQUE` (the names of the files begin with it), `width` and `height` of what was sent, `uploaded_at`. The running shop may add rows, and never change or delete one. Who uploaded it is in the audit log |

## inventory

| Table | Key columns and constraints |
|---|---|
| `stock` | **Built (#119).** `sku_id PRIMARY KEY` (id from catalog), `on_hand`, `reserved`, `CHECK (on_hand >= 0 AND reserved >= 0 AND reserved <= on_hand)`, `version`. The running shop may only read it: every change comes from a movement |
| `stock_reservations` | **Built (#123).** One row for each reservation: `idempotency_key UNIQUE`, `order_id`, `status CHECK IN ('ACTIVE','COMMITTED','RELEASED','CONSUMED','SENT_BACK')`, `hold_minutes` (1 to 60), `created_at`, `held_until`. At most one reservation of an order that is not `RELEASED`. A trigger lets a status move only from `ACTIVE` to `COMMITTED` or `RELEASED`, from `COMMITTED` to `RELEASED` or `CONSUMED`, and from `CONSUMED` to `SENT_BACK` when the parcel came back (#152). The running shop may change only `status`, and never delete a row |
| `stock_reservation_lines` | **Built (#123).** `reservation_id`, `sku_id`, `quantity` (1 to 10,000), `PRIMARY KEY (reservation_id, sku_id)`. The running shop may only add and read them |
| `stock_movements` | **Built (#119).** Append-only: `sku_id`, `reason CHECK IN ('RECEIPT','ADJUSTMENT','RESERVE','RELEASE','SALE','RETURN','RTO')`, `delta_on_hand`, `delta_reserved`, `on_hand_after`, `reserved_after`, `cause` (adjustments only), `actor_id` (admin changes) or `order_id` (the others), `note` (1 to 500 letters), `idempotency_key UNIQUE`, `created_at`. A check for each reason says what it may change. A trigger applies each new row to `stock` in the same statement |
| `low_stock_limit` | **Built (#120).** One row: `id boolean PRIMARY KEY CHECK (id)`, `units CHECK (units BETWEEN 0 AND 1000)`, 3 at the start, `version`. The running shop may read and change it, but not add or delete a row |
| `states` | **Built (#122, renamed in #327).** One row for each of the 36 states and union territories, `state PRIMARY KEY`, so that every pincode names one. Until #327 it was `delivery_zones` with the days of each state. The running shop may only read it |
| `delivery_areas` | **Built (#327).** The areas that admins add: `name` (1 to 60 letters, unique in any letters), `everywhere_else` (exactly one row, always last, with no parts), `position` (unique, none for "Everywhere else"), `rule CHECK IN ('NOT_DECIDED','IN_DAYS','NOT_DELIVERED')`, `fewest_days` and `most_days` (both with `IN_DAYS`, otherwise neither, `1 <= fewest_days <= most_days <= 30`), `cash_on_delivery` (only with `IN_DAYS`), `version`. The first area of the list that covers a pincode answers for it |
| `delivery_area_parts` | **Built (#327).** What an area covers, each row one of four kinds: `STATE` (a state), `DISTRICT` (a state and a district name), `PINCODE` (one pincode, which the directory may not have yet) or `CIRCLE` (a middle point in India and a radius of 1 to 500 km). Never of "Everywhere else". Deleted with its area |
| `delivery_area_list` | **Built (#327).** One row: which area is "Everywhere else", and the `version` of the order, which every move names |
| `pincodes` | **Built (#122, points in #327).** `pincode PRIMARY KEY CHECK (pincode ~ '^[1-9][0-9]{5}$')`, `district` (1 to 80 letters), `state REFERENCES states`, `latitude` and `longitude` (both or neither, inside India, the median of the pincode's post offices), imported from the India Post directory. The running shop may add and change a row, but never delete one |

### The reservation rule

Reserving stock is one new movement per SKU, built in #119:

```sql
INSERT INTO inventory.stock_movements (sku_id, reason, delta_on_hand, delta_reserved, order_id)
VALUES (:sku_id, 'RESERVE', 0, :quantity, :order_id);
```

The trigger `stock_movements_apply` adds the change to the `stock` row, which takes the lock of that row.
When `reserved` would grow above `on_hand`, the check of `stock` refuses, and neither the movement nor the change is saved.
That SKU is then out of stock and the whole reservation is rolled back.
SKUs are always processed in sorted id order, as PostgreSQL sorts a `uuid`, so two orders can never lock each other.
Built in #123: the reservation, its lines and its movements are one transaction, and commit, release and consume first lock the reservation's row ([issue-123-stock-reservations.md](../low-level/issue-123-stock-reservations.md)).
The design of #119 says why a trigger, and not an `UPDATE` in Java: [issue-119-stock-receipts-adjustments.md](../low-level/issue-119-stock-receipts-adjustments.md).

| Event | `on_hand` | `reserved` | Reservation status |
|---|---|---|---|
| Any order placed | unchanged | `+ quantity` | `ACTIVE`, with a hold time (30 minutes for online payment) |
| Cash on delivery order saved, or payment captured | unchanged | unchanged | `COMMITTED` |
| Order shipped | `- quantity` | `- quantity` | `CONSUMED` |
| Cancelled before shipping, expired by order's job, or orphaned and swept by inventory | unchanged | `- quantity` | `RELEASED` |
| RTO, after the shop's check (#152) | `+` the units that passed, one `RTO` movement for each version; none for units written off | unchanged | `SENT_BACK` |
| Returned, after the shop's check (#151) | `+ quantity` | unchanged | stays `CONSUMED`, movement recorded |
| Admin receipt or adjustment | `+/- quantity` through a movement | unchanged | not applicable |

The database's `CHECK` constraint stops an admin adjustment from dropping `on_hand` below `reserved`.

## cart

| Table | Key columns and constraints |
|---|---|
| `carts` | `user_id UNIQUE` (nullable), `token_hash UNIQUE` (nullable), exactly one of the two (`CHECK (num_nonnulls(user_id, token_hash) = 1)`), `left_out` (versions that did not fit at the last merge, #126) |
| `cart_items` | `cart_id`, `sku_id`, `quantity CHECK (quantity BETWEEN 1 AND 10)`, `merged_quantity` (what both carts held together at a merge, #126), `price_seen_paise` (only to tell the shopper a price changed, #127), `PRIMARY KEY (cart_id, sku_id)` |
| `wishlists` | `user_id PRIMARY KEY`: the one row of an account that every change of its wishlist holds first, so two adds at once cannot pass the limit of 100 (#129) |
| `wishlist_items` | `user_id` of `wishlists` (`ON DELETE CASCADE`), `product_id` (catalog's, no foreign key), `added_at`, `PRIMARY KEY (user_id, product_id)`. `pk_app` may add and delete a wish, never change one |

The cart stores no price it will charge; the quote always uses current prices.

## orders

| Table | Key columns and constraints |
|---|---|
| `orders` | **Built (#133).** `id` (the order id that the reservation names), `number UNIQUE` from the sequence `order_numbers` (`PK2612-00042`), `user_id`, `status`, `payment_method CHECK IN ('ONLINE','CASH_ON_DELIVERY')`, `payment_status`, `reservation_id`, `units`, `goods_paise`, `discount_paise`, `coupon_code` (#162, and a discount only with a code), the delivery fee with its taxable value and taxes, `total_paise`, `taxable_paise`, `cgst_paise`, `sgst_paise`, `igst_paise`, `supply`, `place_of_supply`, `shop_state`, the address as it was with its district, the promised days, `placed_at`, `version`. Named rules: the total is goods less discount plus fee, and also taxable value plus taxes; IGST or CGST and SGST as `supply` says; the way to pay fits the payment status; a new order starts as placing makes it, with its first history row (#146). `pk_app` may change only `payment_status`, and never delete a row: the status and the version change only by a new row of `order_status_history` (#146) |
| `order_items` | **Built (#133).** `PRIMARY KEY (order_id, position)`, `UNIQUE (order_id, sku_id)`, the product's `slug`, `name`, `brand`, `choices` and `picture` (its files and words) as bought, `hsn_code`, `gst_rate_bps`, `mrp_paise`, `unit_price_paise`, `quantity` (1 to 10), `amount_paise = unit_price_paise * quantity`, `discount_paise`, `taxable_paise`, `cgst_paise`, `sgst_paise`, `igst_paise`, `CHECK (taxable_paise + cgst_paise + sgst_paise + igst_paise = amount_paise - discount_paise)`, IGST or CGST and SGST, never both. `pk_app` may only add and read them |
| `order_status_history` | **Built (#133, #146).** Append-only: `order_id`, `from_status` (empty for the first), `to_status`, `actor` (`SHOPPER`, `ADMIN` or `SYSTEM`), `actor_id` (empty exactly for `SYSTEM`), `note` (1 to 500 characters, or empty), `move_key` (the idempotency key of a move, empty exactly for the first row, once for each order), `at`, `delivered_on` (#455: the day of India on which the courier delivered, exactly for a delivery of the sale or of its replacement, from the day the parcel left to the day of the move). One first row for each order, by its shopper, with its status as placed. A trigger applies each other row to its order, from `from_status` only, and refuses a move that `status_moves` does not hold |
| `status_moves` | **Built (#146).** The database's copy of the transition table: `from_status`, `to_status`, `actor`, `note_required`, `PRIMARY KEY (from_status, to_status, actor)`. Only a migration changes it; `pk_app` reads it |
| `attempts` | **Built (#133),** in place of a general `idempotency_keys` table. `PRIMARY KEY (user_id, idempotency_key)`, `fingerprint` (SHA-256 of the body), `state CHECK IN ('PLACING','PLACED','STOPPED')`, `order_id UNIQUE` and `reservation_key UNIQUE` of the run, `started_at`. A trigger refuses any change of a `PLACED` row, and `pk_app` never deletes one |
| `refunds_heard` | **Built (#145, 2026-12-24).** The refunds of an order that order heard of from payment's events: `refund_id` (the key), `order_id`, `amount_paise`, and `processed_at`, set once. Order works out `REFUND_PENDING` and `REFUNDED` from it under a hold of the order's row. `pk_app` may only add rows and set `processed_at`, never delete one |
| `leaving_shoppers` | **Built (#167).** `user_id` (primary key), `closed_until`: until then no order of a shopper who deletes their account begins. A trigger on `orders` makes the row when it is missing, and holds it until the order is saved. `pk_app` never deletes one |
| `delivery_fee_rule` | **Built (#132).** One row for the whole shop (`id boolean PRIMARY KEY CHECK (id)`): `fee_paise CHECK (fee_paise BETWEEN 0 AND 1000000)`, `free_from_paise` (empty for none) `CHECK (free_from_paise BETWEEN 1 AND 100000000)`, `version`. A new shop has 0 and none. `pk_app` may read and change it, never add or delete a row |

An order adds up with its lines, checked when the transaction ends (`orders_add_up`): at least one line, and its units, goods, discount, taxable value and each tax are its lines' plus the delivery fee's.

Prices include GST, so `total_paise` already contains the taxes; the tax is shown as a breakdown, not added on top.

### The GST calculation rule

**Built (#130, 2026-12-21):** `TaxEngine` in the order service, with these rules as delegated choices until the owner and a chartered accountant confirm ([decisions.md](../../platform/decisions.md), "The GST engine").
Design: [../low-level/issue-130-gst-tax-engine.md](../low-level/issue-130-gst-tax-engine.md).

Calculated per order line, on the line's amount after its share of any discount.

1. `taxable_paise = round_half_up(line_amount_paise * 10000 / (10000 + gst_rate_bps))`
2. `tax_paise = line_amount_paise - taxable_paise`
3. Same state as the shop: `cgst_paise = ceil(tax_paise / 2)`, `sgst_paise = tax_paise - cgst_paise`. Another state: `igst_paise = tax_paise`.

Worked example, a phone at ₹1,18,000 including 18% GST:
- line amount 1,18,00,000 paise
- taxable = 1,18,00,000 x 10000 / 11800 = 1,00,00,000 paise (₹1,00,000)
- tax = 18,00,000 paise (₹18,000)
- same state: CGST ₹9,000 and SGST ₹9,000; another state: IGST ₹18,000

Worked example with an odd paisa, a cable at ₹999 including 18%:
- line amount 99,900 paise
- taxable = round_half_up(99,900 x 10000 / 11800) = round_half_up(84,661.02) = 84,661 paise
- tax = 15,239 paise
- same state: CGST 7,620 paise, SGST 7,619 paise

**Discounts** are split across lines in proportion to line amounts, rounded down, with leftover paise given one each to the lines with the largest remainders (ties by line order).

**To confirm with the chartered accountant before launch:** the rounding mode, which half receives the odd paisa, and whether shipping charges carry GST on the invoice.
Asked on #130 on 2026-12-21, with a recommendation for each.

## payment

| Table | Key columns and constraints |
|---|---|
| `payables` | **Built (#138).** `order_id` (the key), `amount_paise` and `currency`: what the order costs, once for all its attempts |
| `payments` | **Built (#138, #139).** `UNIQUE (order_id, attempt)`, `UNIQUE (order_id, idempotency_key)`, `amount_paise`, `currency`, `razorpay_order_id UNIQUE`, `razorpay_payment_id UNIQUE`, `captured_at`, what was wrong with a payment (`mismatch`, `mismatch_paise`, `mismatch_currency`, `mismatch_at`), `status CHECK IN ('CREATING','CREATED','NOT_CREATED','AUTHORIZED','CAPTURED','MISMATCHED')`; the trigger `payments_only_move_on` allows eight moves and no other |
| `payment_events` | **Built (#140, 2026-12-23).** Razorpay's messages whose signature fits, as they came: `razorpay_event_id UNIQUE`, `event`, `body` (the exact bytes), `body_sha256 UNIQUE` (worked out by the database), `razorpay_payment_id`, `razorpay_order_id`, `razorpay_refund_id` (#145, for `refund.processed` and `refund.failed`), `received_at`, and `outcome` with `handled_at`, written once. Nothing else changes, and a row goes only after 90 days. A message whose signature does not fit is never kept. Design: [../low-level/issue-140-razorpay-webhooks.md](../low-level/issue-140-razorpay-webhooks.md) |
| `refunds` | **Built (#145, 2026-12-24).** Money given back of one captured attempt: `id` (also Razorpay's receipt and idempotency key), `payment_id` with its `order_id`, referring to the attempt by both, `idempotency_key` (the caller's, `UNIQUE (payment_id, idempotency_key)`), `amount_paise` (at least ₹1), `currency`, `reason CHECK IN ('CANCELLED','SENT_BACK','RETURNED','PAID_LATE','PAID_TWICE')`, `status CHECK IN ('REQUESTED','PENDING','PROCESSED','FAILED','REFUSED')`, `razorpay_refund_id UNIQUE` (set once), `requested_at`, `ended_at`, `next_check_at` (infinity once ended). The trigger `refunds_within_the_capture` refuses a refund of an attempt that is not captured, and refunds that are not failed or refused adding up past its amount; `refunds_only_move_on` allows six moves. `pk_app` never deletes one. Design: [../low-level/issue-145-refunds.md](../low-level/issue-145-refunds.md) |

## invoice

| Table | Key columns and constraints |
|---|---|
| `store_settings` | **Built (#154, 2026-12-25).** One row: `state` (always there, never one that charges UTGST), `legal_name`, `gstin`, `address_line1`, `address_line2`, `city`, `pincode`, `invoice_prefix` (1 to 3 signs, never `CN`), all but the second line together or not at all, and `version`. `pk_app` neither adds nor deletes a row. Design: [../low-level/issue-154-store-tax-settings.md](../low-level/issue-154-store-tax-settings.md) |
| `store_signature` | **Built (#154, 2026-12-25).** One row: `picture` (a JPEG that our own code painted, never given a public address), its `sha256`, and a `version` of its own |
| `invoice_sequences` | **Built (#155, 2026-12-25).** `financial_year PRIMARY KEY` (the calendar year in which it begins, so 2026 for 2026-27), `prefix` (that of the year's first invoice), `last_number`. Only the trigger `count_the_invoice` writes here. Design: [../low-level/issue-155-issue-invoices-gapless-numbering.md](../low-level/issue-155-issue-invoices-gapless-numbering.md) |
| `invoices` | **Built (#155).** `order_id UNIQUE`, `number UNIQUE` (for example `PK/26-27/000123`, at most 16 characters), `financial_year`, `sequence_number`, `UNIQUE (financial_year, sequence_number)`, `issued_at`, `ordered_at` and `payment_method` (both #156), copies of the seller and the buyer, `signature_sha256`, `place_of_supply`, discount, total, taxable value and each tax. Never changed or deleted: `pk_app` has no right to, and the trigger `issued_stays` stops everybody else |
| `invoice_lines` | **Built (#155).** `PRIMARY KEY (invoice_id, position)`, `kind CHECK IN ('GOODS','DELIVERY_FEE','CASH_FEE')`, a copy of the product, `hsn_code`, `gst_rate_bps`, price, quantity, discount, taxable value and each tax. The trigger `invoices_add_up` compares their sums with the invoice when the transaction ends |
| `signatures` | **Built (#155).** `sha256 PRIMARY KEY`, `picture`: each signature that an invoice carries, kept once |
| `invoice_pdfs` | **Built (#156, 2026-12-25).** `invoice_id PRIMARY KEY`, `sha256` (the file in the private store is `<sha256>.pdf`), `stored_at`. Written after the file, and never changed or deleted. Design: [../low-level/issue-156-invoice-pdf-download.md](../low-level/issue-156-invoice-pdf-download.md) |
| `credit_note_sequences` | **Built (#157, 2026-12-25).** `financial_year PRIMARY KEY`, `last_number`: the numbers of credit notes, apart from those of invoices. Only the trigger `count_the_credit_note` writes here. Design: [../low-level/issue-157-credit-notes.md](../low-level/issue-157-credit-notes.md) |
| `credit_notes` | **Built (#157).** `invoice_id UNIQUE`, `number UNIQUE` (for example `CN/26-27/000012`), `financial_year`, `sequence_number`, `issued_at`, `reason CHECK IN ('SENT_BACK','RETURNED')`, and copies of the invoice's discount, total, taxable value and each tax. Never changed or deleted, as an invoice |
| `credit_note_lines` | **Built (#157).** `PRIMARY KEY (credit_note_id, position)` and every column of `invoice_lines`. The trigger `credit_notes_equal_the_invoice` compares the sums and each line with the invoice when the transaction ends |
| `credit_note_pdfs` | **Built (#388, 2026-12-25).** `credit_note_id PRIMARY KEY`, `sha256`, `stored_at`: the PDF of a credit note, in the same store and with the same rules as `invoice_pdfs`. Design: [../low-level/issue-388-credit-note-pdf.md](../low-level/issue-388-credit-note-pdf.md) |
| `challan_sequences` | **Built (#434, 2026-12-29).** `financial_year PRIMARY KEY`, `last_number`: the numbers of delivery challans, apart from those of invoices and credit notes. Only the trigger `count_the_challan` writes there |
| `challans` | **Built (#434).** `invoice_id UNIQUE`, `number UNIQUE` (for example `DC/26-27/000001`), `financial_year`, `sequence_number`, `issued_at`, copies of the consigner of that moment, `signature_sha256`, and `taxable_paise`, the value of the goods. One for the invoice of a replaced order, never for one that a credit note took back. Never changed or deleted |
| `challan_lines` | **Built (#434).** `PRIMARY KEY (challan_id, position)`, and the name, brand, choices, HSN code, quantity and taxable value of a line of goods of the invoice. The trigger `challans_carry_the_goods_of_the_invoice` compares them with the invoice when the transaction ends |
| `challan_pdfs` | **Built (#434).** `challan_id PRIMARY KEY`, `sha256`, `stored_at`: the PDF of a challan, in the same store and with the same rules as `invoice_pdfs` |

The next number is taken while holding the row of `store_settings`, inside the same transaction that writes the invoice, so numbers have no gaps.
The lock lies there because an admin who changes the prefix must wait too, and because a year has no row in `invoice_sequences` before its first invoice.
The database refuses an invoice with any other number than the next one (#155), and a credit note too (#157), which takes the same lock.

## shipping

| Table | Key columns and constraints |
|---|---|
| `couriers` | `name` unique without regard to case, `tracking_page` (the template with `{number}`, `https://` only, or empty), `status CHECK IN ('OFFERED','HIDDEN')`, `version`; never deleted (#148) |
| `shipments` | `order_id`, `provider CHECK IN ('MANUAL','SHIPROCKET')`, `courier_id`, `tracking_number`, `packed_at`, `shipped_at`, `delivered_at`, `status` |

## promotion

| Table | Key columns and constraints |
|---|---|
| `coupons` | `code UNIQUE CHECK (code ~ '^[A-Z0-9]{3,20}$')`, kept in capitals, `kind CHECK IN ('PERCENT','FIXED')`, `percent` (1 to 90) or `amount_paise` (₹1 to ₹1 lakh) as the kind says, `minimum_order_paise`, `maximum_discount_paise` (only for `PERCENT`), `starts_at`, `ends_at` (midnight in India), `total_limit`, `per_shopper_limit` (1 to 100), `uses` (changed only by triggers), `CHECK (total_limit IS NULL OR uses <= total_limit)`, `status CHECK IN ('ACTIVE','PAUSED')`, `version`; never deleted (#162) |
| `coupon_redemptions` | `order_id PRIMARY KEY` (one coupon for each order), `coupon_id`, `user_id`, `discount_paise`, `status CHECK IN ('HELD','USED','RELEASED')`, moving one way only, `held_until` (30 minutes), `released_at`; a trigger refuses a shopper's use past their limit (#162) |

## review

| Table | Key columns and constraints |
|---|---|
| `purchases` | `PRIMARY KEY (order_id, sku_id)`, `user_id`, `product_id`, `version`, `delivered_at`: a line of an order that was delivered, written from `OrderDelivered` (#160) |
| `reviews` | `product_id`, `user_id`, a foreign key `(order_id, sku_id, user_id, product_id)` to its purchase with `ON DELETE CASCADE` (verified purchase), `rating CHECK (rating BETWEEN 1 AND 5)`, `title`, `body`, `shown_as`, `status CHECK IN ('PENDING','PUBLISHED','REJECTED')`, `published_at` exactly while published, `UNIQUE (user_id, product_id)` (#160) |

No `rating_summaries`: the summary is counted from the published reviews with each question (#160, delegated choice 2026-12-27).

## notification

| Table | Key columns and constraints |
|---|---|
| `email_outbox` | `dedupe_key UNIQUE`, `template`, `content bytea` (address and text, encrypted, and `NULL` once sent or suppressed), `status CHECK IN ('PENDING','SENT','FAILED','SUPPRESSED')`, `attempts`, `next_attempt_at`, `provider_message_id`, `created_at` |
| `email_suppressions` | `email citext PRIMARY KEY`, `reason CHECK IN ('BOUNCE','COMPLAINT')`, `created_at`. The address of a deleted account leaves it (#167) |

## audit

| Table | Key columns and constraints |
|---|---|
| `audit_log` | **Built (#104).** Append-only: `happened_at`, `actor CHECK IN ('ADMIN','CUSTOMER','STRANGER','SHOP','OPERATOR')`, `actor_id` (for the first two), `action`, `subject` (an id), `changes jsonb` (a list of fields, each with its value before and after), `request_id`. Indexes for reading the newest first, by subject and by actor (#165) |

## Framework tables

`shedlock` (scheduled job locks) and Spring Modulith's `event_publication` (events awaiting delivery, and finished ones for 30 days) live in a `platform` schema owned by the `app` module.

## See also (do not follow recursively)

- [order-lifecycle.md](order-lifecycle.md) - how order status and payment status change
- [../../product/compliance.md](../../product/compliance.md) - the invoice fields GST law requires
