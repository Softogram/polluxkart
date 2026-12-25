# Low-level designs

Parent: [design/](../README.md) | Index: [docs/](../../README.md)

One document per GitHub ticket, written **before** the ticket is built, and concrete enough to implement from: real class and method names, real file paths, real SQL, and the edge cases already found while designing.

This is part 1 of a ticket's five parts ([development-process.md](../../platform/development-process.md)).
It normally arrives in the same pull request as the code. When the owner must answer something very important first, it comes earlier, in a planning pull request that says `Plans #N`.

Naming: `issue-<N>-<short-slug>.md`.
Several issues that ship together share one document, named after all of them.

A document existing here does not mean it is built; check its status line.
No label is needed to build it (owner decision, 2026-12-20).

## What every design contains

- **Status line**, dated: `**Status: DRAFT (YYYY-MM-DD)**`, then `**Status: BUILT (YYYY-MM-DD)**`.
- **The ticket it belongs to:** `Ticket: #N`.
- **What was already decided before this document**, with dates, linking each owner decision in [decisions.md](../../platform/decisions.md), so settled questions are not re-opened.
- **Open questions for the owner**, written as questions with every term explained, only for something very important. Smaller ones are settled as delegated choices.
- **The change**, by service: interface methods and records, tables and migrations, endpoints, events, frontend routes.
- **Edge cases and failure behaviour** for every dependency the change touches.
- **What is deliberately not covered**, and why.
- **A link to the matching test plan** in `../test/`.

## Read next

- [issue-32-project-board.md](issue-32-project-board.md) - E00-02, the project board with a column per stage (DRAFT, 2026-09-14)
- [issue-33-board-label-sync.md](issue-33-board-label-sync.md) - E00-03, keeping the board in sync with stage labels (DRAFT, 2026-09-14)
- [issue-34-makefile-ci-doctor.md](issue-34-makefile-ci-doctor.md) - E00-04, `make ci` and `make doctor` (DRAFT, 2026-09-14)
- [issue-35-git-hooks.md](issue-35-git-hooks.md) - E00-05, git hooks that block direct pushes and run `make ci` (DRAFT, 2026-09-14)
- [issue-36-branch-rulesets.md](issue-36-branch-rulesets.md) - E00-06, branch rulesets on `development` and `main` (DRAFT, 2026-09-14)
- [issue-37-secret-scanning.md](issue-37-secret-scanning.md) - E00-07, secret scanning in pre-commit, CI and GitHub push protection (DRAFT, 2026-09-14)
- [issue-38-dependabot-codeql.md](issue-38-dependabot-codeql.md) - E00-08, Dependabot updates and CodeQL code scanning (DRAFT, 2026-09-14)
- [issue-39-claude-md-commands.md](issue-39-claude-md-commands.md) - E00-09, everyday commands in CLAUDE.md and a generated make help (DRAFT, 2026-09-14)
- [issue-305-merge-rules.md](issue-305-merge-rules.md) - E00-15, merging without a label, and checks on the laptop only (BUILT, 2026-12-20)
- [issue-40-41-46-legacy-teardown.md](issue-40-41-46-legacy-teardown.md) - E01-01, E01-02, E01-07, retiring the old server and publishing the maintenance page (DRAFT, 2026-09-14)
- [issue-42-aws-security-review.md](issue-42-aws-security-review.md) - E01-03, AWS account security review (DRAFT, 2026-09-15)
- [issue-43-aws-budget-alert.md](issue-43-aws-budget-alert.md) - E01-04, AWS monthly budget alert (DRAFT, 2026-09-16)
- [issue-44-retire-first-version-credentials.md](issue-44-retire-first-version-credentials.md) - E01-05, retire the first version's credentials (DRAFT, 2026-09-16)
- [issue-45-business-details.md](issue-45-business-details.md) - E01-06, business details for the site, invoices and legal pages (DRAFT, 2026-09-17)
- [issue-55-backend-versions-spike.md](issue-55-backend-versions-spike.md) - E03-01, confirming the database and versions and spiking library compatibility with Spring Boot 4.2 (SPIKE DONE, 2026-12-19)
- [issue-56-maven-module-skeleton.md](issue-56-maven-module-skeleton.md) - E03-02, the Maven multi-module skeleton with shared kernel and app modules (BUILT, 2026-12-19)
- [issue-57-service-boundary-checks.md](issue-57-service-boundary-checks.md) - E03-03, the checks that keep services independent (BUILT, 2026-12-19)
- [issue-58-contract-round-trip-harness.md](issue-58-contract-round-trip-harness.md) - E03-04, the proof that contracts can cross a network (BUILT, 2026-12-19)
- [issue-59-validated-configuration.md](issue-59-validated-configuration.md) - E03-05, settings that stop the program when they are wrong (BUILT, 2026-12-19)
- [issue-60-flyway-and-roles.md](issue-60-flyway-and-roles.md) - E03-06, database changes per service and the two database roles (BUILT, 2026-12-19)
- [issue-61-problem-details.md](issue-61-problem-details.md) - E03-07, one shape for every error (BUILT, 2026-12-19)
- [issue-62-request-id-and-json-logs.md](issue-62-request-id-and-json-logs.md) - E03-08, the request id and JSON logs (BUILT, 2026-12-19)
- [issue-63-health-endpoints.md](issue-63-health-endpoints.md) - E03-09, the health checks (BUILT, 2026-12-19)
- [issue-64-http-filter-chain.md](issue-64-http-filter-chain.md) - E03-10, what every request must pass (BUILT, 2026-12-19)
- [issue-65-rate-limiting.md](issue-65-rate-limiting.md) - E03-11, refusing whoever asks too often (BUILT, 2026-12-19)
- [issue-66-openapi.md](issue-66-openapi.md) - E03-12, the API's description (BUILT, 2026-12-19)
- [issue-67-scheduled-jobs.md](issue-67-scheduled-jobs.md) - E03-13, work the program does by itself (BUILT, 2026-12-19)
- [issue-68-durable-events.md](issue-68-durable-events.md) - E03-14, events that a restart cannot lose (BUILT, 2026-12-19)
- [issue-69-nextjs-scaffold.md](issue-69-nextjs-scaffold.md) - E04-01, the website's structure (BUILT, 2026-12-20)
- [issue-70-typed-api-client.md](issue-70-typed-api-client.md) - E04-02, how the website asks the API (BUILT, 2026-12-20)
- [issue-71-api-error-mapping-and-screens.md](issue-71-api-error-mapping-and-screens.md) - E04-03, what a shopper reads when something fails (BUILT, 2026-12-20)
- [issue-72-catalog-page-caching.md](issue-72-catalog-page-caching.md) - E04-04, fast catalog pages that never show an old price (BUILT, 2026-12-20)
- [issue-73-content-security-policy.md](issue-73-content-security-policy.md) - E04-05, what a browser may do on our pages (BUILT, 2026-12-20)
- [issue-74-seo-base.md](issue-74-seo-base.md) - E04-06, what search engines and link previews show (BUILT, 2026-12-20)
- [issue-75-website-tests.md](issue-75-website-tests.md) - E04-07, how the website is tested (BUILT, 2026-12-20)
- [issue-76-frontend-checks-and-bundle-budget.md](issue-76-frontend-checks-and-bundle-budget.md) - E04-08, what the website's checks refuse (BUILT, 2026-12-20)
- [issue-77-docker-compose-local-stack.md](issue-77-docker-compose-local-stack.md) - E05-01, the whole shop on one computer (BUILT, 2026-12-20)
- [issue-78-razorpay-stub.md](issue-78-razorpay-stub.md) - E05-02, the stand-in for Razorpay (BUILT, 2026-12-21)
- [issue-80-make-targets.md](issue-80-make-targets.md) - E05-04, short commands for the local shop (BUILT, 2026-12-20)
- [issue-81-ci-api-and-web.md](issue-81-ci-api-and-web.md) - E05-05, the backend and the whole shop in `make ci` (BUILT, 2026-12-20)
- [issue-82-playwright-axe-lighthouse-harness.md](issue-82-playwright-axe-lighthouse-harness.md) - E05-06, the shop in real browsers (BUILT, 2026-12-20)
- [issue-101-email-outbox.md](issue-101-email-outbox.md) - E08-01, how the shop sends emails (BUILT, 2026-12-20)
- [issue-102-email-bounces-complaints.md](issue-102-email-bounces-complaints.md) - E08-02, what happens after an email bounces (BUILT, 2026-12-20)
- [issue-103-email-templates.md](issue-103-email-templates.md) - E08-03, what our emails look like and say (BUILT, 2026-12-20)
- [issue-91-registration-email-verification.md](issue-91-registration-email-verification.md) - E07-01, how somebody gets an account (BUILT, 2026-12-20)
- [issue-92-sign-in-sessions.md](issue-92-sign-in-sessions.md) - E07-02, signing in, staying signed in, and signing out (BUILT, 2026-12-20)
- [issue-93-sessions-list-sign-out-all.md](issue-93-sessions-list-sign-out-all.md) - E07-03, where somebody is signed in (BUILT, 2026-12-20)
- [issue-94-password-reset.md](issue-94-password-reset.md) - E07-04, a new password by email (BUILT, 2026-12-20)
- [issue-95-password-change.md](issue-95-password-change.md) - E07-05, changing the password (BUILT, 2026-12-20)
- [issue-96-google-sign-in.md](issue-96-google-sign-in.md) - E07-06, signing in with Google (BUILT, 2026-12-20)
- [issue-97-admin-codes.md](issue-97-admin-codes.md) - E07-07, admins enter a code from their phone (BUILT, 2026-12-20)
- [issue-98-first-admin.md](issue-98-first-admin.md) - E07-08, how somebody becomes an admin (BUILT, 2026-12-20)
- [issue-99-address-book.md](issue-99-address-book.md) - E07-09, the shopper's name and addresses (BUILT, 2026-12-20)
- [issue-100-admin-authorization-sweep.md](issue-100-admin-authorization-sweep.md) - E07-10, a test that asks who may call what (BUILT, 2026-12-20)
- [issue-104-audit-log.md](issue-104-audit-log.md) - E08-04, the audit log (BUILT, 2026-12-20)
- [issue-105-categories-spec-fields.md](issue-105-categories-spec-fields.md) - E09-01, categories and their specifications (BUILT, 2026-12-20)
- [issue-106-brands.md](issue-106-brands.md) - E09-02, brands (BUILT, 2026-12-20)
- [issue-107-products-skus-admin.md](issue-107-products-skus-admin.md) - E09-03, products and their versions (BUILT, 2026-12-20)
- [issue-108-product-image-upload.md](issue-108-product-image-upload.md) - E09-04, pictures of products (BUILT, 2026-12-20)
- [issue-109-product-listing-api.md](issue-109-product-listing-api.md) - E09-05, lists of products with filters (BUILT, 2026-12-20)
- [issue-110-product-search.md](issue-110-product-search.md) - E09-06, the search (BUILT, 2026-12-20)
- [issue-111-home-page.md](issue-111-home-page.md) - E09-07, the front page (BUILT, 2026-12-20)
- [issue-112-category-listing-page.md](issue-112-category-listing-page.md) - E09-08, the page of a category, with filters (BUILT, 2026-12-20)
- [issue-113-product-page.md](issue-113-product-page.md) - E09-09, the page of a product (BUILT, 2026-12-20)
- [issue-114-brand-pages.md](issue-114-brand-pages.md) - E09-10, the page of a brand (BUILT, 2026-12-20)
- [issue-115-compare-products.md](issue-115-compare-products.md) - E09-11, up to four products side by side (BUILT, 2026-12-21)
- [issue-116-product-structured-data.md](issue-116-product-structured-data.md) - E09-12, what search engines and WhatsApp read of a product (BUILT, 2026-12-20)
- [issue-117-catalog-sitemap.md](issue-117-catalog-sitemap.md) - E09-13, the list of all pages for search engines (BUILT, 2026-12-21)
- [issue-118-header-footer.md](issue-118-header-footer.md) - E09-14, the header and the footer (BUILT, 2026-12-20)
- [issue-119-stock-receipts-adjustments.md](issue-119-stock-receipts-adjustments.md) - E10-01, stock that admins change only by receipts and adjustments, with a history nobody can change (BUILT, 2026-12-21)
- [issue-120-low-stock-view.md](issue-120-low-stock-view.md) - E10-02, a page of the versions on sale that run low, one limit for the shop, and `StockLow` once per crossing (BUILT, 2026-12-21)
- [issue-121-product-availability.md](issue-121-product-availability.md) - E10-03, "In stock" or "Out of stock" for each version on the page of a product, asked anew for every visit (BUILT, 2026-12-21)
- [issue-122-pincode-delivery-estimate.md](issue-122-pincode-delivery-estimate.md) - E10-04, the India Post pincode directory, the days of each state that admins give, and the delivery estimate on the page of a product (BUILT, 2026-12-21)
- [issue-123-stock-reservations.md](issue-123-stock-reservations.md) - E10-05, holding stock for orders: reserve, commit, release and consume, so the last unit is never sold twice (BUILT, 2026-12-21)
- [issue-124-reservation-sweeper.md](issue-124-reservation-sweeper.md) - E10-06, the sweeper: gives back the stock of reservations that never got an order, 15 minutes after their hold (BUILT, 2026-12-21)
- [issue-125-guest-cart.md](issue-125-guest-cart.md) - E11-01, the guest cart: a token in a cookie with only its hash kept, at most 10 of a version and 50 lines, every amount from the server, and "Add to cart" on pages and cards (BUILT, 2026-12-21)
- [issue-126-signed-in-cart-merge.md](issue-126-signed-in-cart-merge.md) - E11-02, the signed-in cart: one cart for each account, and the merge of a guest cart once after every way of signing in, without losing a line (BUILT, 2026-12-22)
- [issue-127-cart-notices.md](issue-127-cart-notices.md) - E11-03, notices in the cart: a line says when its price changed since the shopper chose it, with both prices and "OK", and when it cannot be ordered as it is, without a number of units (BUILT, 2026-12-22)
- [issue-128-mini-cart-drawer.md](issue-128-mini-cart-drawer.md) - E11-04, the cart drawer and the count: a panel from the right with the lines of `/cart`, opened from the header's cart button, and a count on every page from one request of the browser, newest answer first (BUILT, 2026-12-22)
- [issue-129-wishlist.md](issue-129-wishlist.md) - E11-05, the wishlist: a heart on the page of a product and on every card, which saves the whole product for whoever is signed in, and the page of the wishlist in the account with today's prices and "Move to cart" (BUILT, 2026-12-22)
- [issue-341-product-bottom-bar.md](issue-341-product-bottom-bar.md) - E09-15, the price and "Add to cart" at the bottom of a product's page on a phone, in one band with the bar of compare, once the price block is out of sight (BUILT, 2026-12-22)
- [issue-130-gst-tax-engine.md](issue-130-gst-tax-engine.md) - E12-01, the GST engine: the tax inside each line, CGST and SGST or IGST, an odd paisa to CGST, and a discount split across lines before tax (BUILT, 2026-12-21)
- [issue-131-checkout-quote-and-page.md](issue-131-checkout-quote-and-page.md) - E12-02, the checkout quote and the checkout page (BUILT, 2026-12-22)
- [issue-132-delivery-fee-rules.md](issue-132-delivery-fee-rules.md) - E12-03, the delivery fee: one rule that admins change and only the quote applies (BUILT, 2026-12-22)
- [issue-133-order-placement.md](issue-133-order-placement.md) - E12-04, placing an order: one order for each attempt, the stock held before it is saved, nothing leaked by a crash between services, and "Place order" on the checkout (BUILT, 2026-12-22)
- [issue-134-cash-on-delivery.md](issue-134-cash-on-delivery.md) - E12-05, cash on delivery at checkout: a highest total, a most of open cash orders that holds when a shopper places at once, a fee as its own line, and 409 `cod_not_available` at placement (BUILT, 2026-12-22)
- [issue-135-order-confirmation.md](issue-135-order-confirmation.md) - E12-06, the page after "Place order" that shows only the shopper's own order, `GET /api/v1/orders/{number}`, and the emails of a placed cash order and of a payment, one for each order whatever repeats (BUILT, 2026-12-22)
- [issue-136-shopper-order-history.md](issue-136-shopper-order-history.md) - E12-07, the history of a shopper's own orders at `/account/orders`, ten on a page in a stable order, and the page of one order with its status, payment and history, `GET /api/v1/orders` (BUILT, 2026-12-22)
- [issue-356-buy-again.md](issue-356-buy-again.md) - E12-09, "Buy again" on the page of a past order: the lines still on sale into the shopper's own cart at today's prices, the larger quantity kept so that a second press changes nothing, and every line that cannot go in named with its reason (BUILT, 2026-12-23)
- [issue-137-shopper-cancels-before-packing.md](issue-137-shopper-cancels-before-packing.md) - E12-08, a shopper cancels an order before it is packed: one move from the status that the page showed, the stock given back once, each captured payment refunded once with a key of the move and the attempt, one email, and the button with its confirm dialog (BUILT, 2026-12-24)
- [issue-138-create-razorpay-payment.md](issue-138-create-razorpay-payment.md) - E13-01, starting a payment of an order online: a Razorpay order for exactly the stored total, only for the shopper's own order that waits for its payment, no call inside a transaction, settings that refuse a test key in a live shop, and Razorpay's window on `/orders/<number>/pay` only, `POST /api/v1/orders/{number}/payments` (BUILT, 2026-12-23)
- [issue-139-verify-payment.md](issue-139-verify-payment.md) - E13-02, checking the payment that Razorpay's window reports: the signature over the order id that the shop stored, the payment fetched from Razorpay with no transaction open, exactly the total in INR and captured, then the stock kept and the order confirmed once, `POST /api/v1/orders/{number}/payments/verify` (BUILT, 2026-12-23)
- [issue-140-razorpay-webhooks.md](issue-140-razorpay-webhooks.md) - E13-03, Razorpay's messages to the shop: the signature over the exact bytes with the webhook secret, each message kept once under its event id and its hash, answered at once, and the payment asked from Razorpay after the answer and settled by the same method as the page's report, `POST /api/v1/webhooks/razorpay` (BUILT, 2026-12-23)
- [issue-141-retry-payment.md](issue-141-retry-payment.md) - E13-04, trying again to pay: each "Pay now" is one visit of the pay page and one new attempt, and the order's answer says with `payNow` whether the shop would start one, or why not: being checked, too late, or tried too often (BUILT, 2026-12-24)
- [issue-142-payment-expiry-job.md](issue-142-payment-expiry-job.md) - E13-05, payments that run out: a job that takes each unpaid online order after its stock hold of 30 minutes, asks Razorpay for every payment of its attempts with no transaction open, and only then confirms it, lets it wait while money is on its way, or cancels it and gives its stock back, with one email when the shopper had started paying (BUILT, 2026-12-24)
- [issue-143-payment-reconciliation.md](issue-143-payment-reconciliation.md) - E13-06, payments that hang: a job in payment that watches every attempt that is not captured from an hour after it began until Razorpay can no longer capture its money by itself, writes a capture that nobody reported, counts what is stuck for the alarm, gives up money still authorized after 4 days so that its order can be cancelled, and never captures or refunds (BUILT, 2026-12-24)
- [issue-144-late-payment-capture.md](issue-144-late-payment-capture.md) - E13-07, payments that come late or twice: each settled once by the listener of the capture, a decision written once under the order's lock with a claim per delivery, the stock held again and the order brought back from the shop's own cancel, or a full refund when the stock is gone, the shopper or an admin cancelled, a coupon went back, or the order was paid already (BUILT, 2026-12-25)
- [issue-145-refunds.md](issue-145-refunds.md) - E13-08, refunds: one captured attempt's money given back through Razorpay once and never more than was taken, the row written first under the attempt's lock with the database as a second door, the refund's id as Razorpay's receipt and key, a refund whose answer never came found by its receipt before another is asked, a job that watches each until it ends, and the order's payment status worked out from what order heard (BUILT, 2026-12-24)
- [issue-153-admin-cancels-with-refund.md](issue-153-admin-cancels-with-refund.md) - E14-08, an admin cancels a confirmed or packed order: one move from the status that the page showed, with a reason for the shopper and a note for the shop, the stock given back once, each kept payment refunded once by the listeners of #137, one email with the reason, and the button with its confirm dialog naming the order and the amount (BUILT, 2026-12-25)
- [issue-162-coupons.md](issue-162-coupons.md) - E16-03, coupons with usage limits: codes that only the server knows, the discount split across the lines before GST, limits held by the database under a row lock, and the coupon field of the checkout (BUILT, 2026-12-22)
- [issue-146-order-state-machine.md](issue-146-order-state-machine.md) - E14-01, the states of an order: one table of eleven moves, one method that makes every move with its history row, event and audit entry, and a database that refuses any other way (BUILT, 2026-12-22)
- [issue-147-admin-order-list-and-detail.md](issue-147-admin-order-list-and-detail.md) - E14-02, orders in admin: the list of all orders with filters and no person in it, and the page of one order with what is needed to pack and send it (BUILT, 2026-12-23)
- [issue-163-admin-dashboard.md](issue-163-admin-dashboard.md) - E16-04, the dashboard for admins: what waits to be packed with its cash, the orders of today and of seven days by where each stands now, and low stock, each number a link to its list and none called revenue (BUILT, 2026-12-23)
- [issue-148-couriers-and-tracking-links.md](issue-148-couriers-and-tracking-links.md) - E14-03, the couriers that admins keep, each with its tracking page, and the tracking link made safely from it (BUILT, 2026-12-22)
- [issue-149-pack-and-ship.md](issue-149-pack-and-ship.md) - E14-04, an admin packs an order and ships it with a courier and a tracking number: a ship request before the invoice, then the invoice, the parcel, the sale of the units and the move, each safe to repeat, so one invoice number, one parcel and one sale even when a step fails or two admins press at once; the email with the tracking link, the parcel on both order pages, and a daily check of invoices whose order did not leave (BUILT, 2026-12-25)
- [issue-168-consents-marketing-preferences.md](issue-168-consents-marketing-preferences.md) - E16-09, what each shopper agreed to and when, the empty box for offers at sign-up, and stopping them with one button (BUILT, 2026-12-22)
- [issue-86-container-images.md](issue-86-container-images.md) - E06-04, the images of the API and the website for the servers: `make images`, named after the commit, for ARM, every layer read for secrets, the keys of Next.js made at each start, and the system's holes judged before a release (BUILT, 2026-12-22)
- [issue-166-account-data-export.md](issue-166-account-data-export.md) - E16-07, a shopper's copy of their own data in one file from the account page, put together by `app` from each service's part, without secrets or other people's data (BUILT, 2026-12-22)
- [issue-164-admin-users-list.md](issue-164-admin-users-list.md) - E16-05, the accounts for admins: find one, see how its owner signs in, disable a shopper's; admins only on the server (BUILT, 2026-12-21)
- [issue-165-audit-log-viewer.md](issue-165-audit-log-viewer.md) - E16-06, the history of changes for admins: who did what, when, and what it was before, with filters and pages that neither repeat nor skip (BUILT, 2026-12-21)
- [issue-327-delivery-areas.md](issue-327-delivery-areas.md) - E10-07, delivery areas that admins add by states, districts, pincodes and circles, with cash on delivery area by area, in place of the zones of #122 (BUILT, 2026-12-21)
- [issue-49-theme-tokens.md](issue-49-theme-tokens.md) - E02-02, the first version's theme, unchanged (BUILT, 2026-12-20)
- [issue-354-logo.md](issue-354-logo.md) - E02-08, the power p, the logo that the owner chose: one drawing in five forms of the theme's colours, the icons painted from it, the picture that travels inside every email, and `make logo` for the copies (BUILT, 2026-12-24)
- [issue-154-store-tax-settings.md](issue-154-store-tax-settings.md) - E15-01, the shop's tax settings: what every GST invoice says about the shop, a GSTIN that is checked, a signature that never gets a public address, and the checkout taking the shop's state from there (BUILT, 2026-12-25)
- [issue-155-issue-invoices-gapless-numbering.md](issue-155-issue-invoices-gapless-numbering.md) - E15-02, GST invoices with numbers that have no gap: one invoice for an order, everything on it copied, a database that refuses a gap or a change, and the list for admins (BUILT, 2026-12-25)
- [issue-378-razorpay-logo.md](issue-378-razorpay-logo.md) - E02-11, the logo in Razorpay's payment window: how Razorpay reads its option `image`, the picture inside the options, and only the page that pays brings it (BUILT, 2026-12-25)
- [issue-51-logo.md](issue-51-logo.md) - E02-04, the logo and the icons (BUILT, 2026-12-20; the drawing superseded by #354)
- [issue-352-name-and-address.md](issue-352-name-and-address.md) - E02-09, the shop's name and its web address in `shop.json` alone, and a check that refuses a file that writes them (BUILT, 2026-12-23)
- [issue-365-kept-name-and-address.md](issue-365-kept-name-and-address.md) - E02-10, the kept name and `polluxkart.com` in the setting (BUILT, 2026-12-23)
- [issue-48-dark-text-on-teal.md](issue-48-dark-text-on-teal.md) - E02-01, dark text on the teal buttons, the badge and the count of the cart, as the owner chose, and a build that refuses white on teal (BUILT, 2026-12-23)
- [issue-50-contrast-test.md](issue-50-contrast-test.md) - E02-03, which text is easy to read on which background (BUILT, 2026-12-20)
- [issue-53-base-components.md](issue-53-base-components.md) - E02-06, buttons, links, badges and form fields (BUILT, 2026-12-20)
- [issue-52-list-states.md](issue-52-list-states.md) - E02-05, loading, empty, no matches and error (BUILT, 2026-12-20)
- [issue-309-actions-off.md](issue-309-actions-off.md) - E00-16, the repository says that GitHub Actions is off (BUILT, 2026-12-20)
- [issue-247-legacy-dependabot-alerts.md](issue-247-legacy-dependabot-alerts.md) - E00-14, stopping the `legacy/` Dependabot alerts at the source (BUILT, 2026-12-24; watched until 2027-01-06)
- [issue-370-network-change.md](issue-370-network-change.md) - E00-18, a change of the computer's network no longer fails a browser test (BUILT, 2026-12-24)

## See also (do not follow recursively)

- [../high-level/road-to-launch.md](../high-level/road-to-launch.md) - which issues come next
- [../test/README.md](../test/README.md) - the test plan that pairs with each design
