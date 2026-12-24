# End-to-end test plans

Parent: [design/](../README.md) | Index: [docs/](../../README.md)

One file per ticket, `issue-<N>-<slug>.md`, with the same naming as `../low-level/`.
Written alongside that ticket's design, by whoever writes the design, as part 2 of the ticket's five parts ([development-process.md](../../platform/development-process.md)).
The tests it plans are written in the same implementation pull request as the feature, and the ticket is only done after a verified test run.
It is a plan for what real, full-request coverage the feature needs, not the test code itself.

## What goes in a plan

For each request flow the feature exposes:

- **The flow:** method, path, and in one sentence what it is for.
- **The happy path:** a representative request, the expected status code, and the shape of the response.
- **The error paths that matter:** the specific refusals the issue's acceptance criteria call out, such as "another user's order", "out of stock", "price changed", "illegal transition". Point each back at its acceptance criterion.
- **Fixtures or seed state** a test needs first, and how to create it through real interfaces rather than raw SQL.
- **What the user gets when a dependency fails:** for every dependency the flow touches (database, Razorpay, SES, S3, another service), what happens when it is unreachable, slow, or returns an error.
- **The reachability check:** for every new database write, the real request that causes it, and that the test reads the table back.
- **Concurrency and replay,** where money, stock, coupons or invoice numbers are involved.
- **What is deliberately not covered, and why.**

**A plan containing only happy paths is not finished.**

## Read next

- [issue-32-project-board.md](issue-32-project-board.md) - E00-02, the project board with a column per stage (DRAFT, 2026-09-14)
- [issue-33-board-label-sync.md](issue-33-board-label-sync.md) - E00-03, keeping the board in sync with stage labels (DRAFT, 2026-09-14)
- [issue-34-makefile-ci-doctor.md](issue-34-makefile-ci-doctor.md) - E00-04, `make ci` and `make doctor` (DRAFT, 2026-09-14)
- [issue-35-git-hooks.md](issue-35-git-hooks.md) - E00-05, git hooks that block direct pushes and run `make ci` (DRAFT, 2026-09-14)
- [issue-36-branch-rulesets.md](issue-36-branch-rulesets.md) - E00-06, branch rulesets on `development` and `main` (DRAFT, 2026-09-14)
- [issue-37-secret-scanning.md](issue-37-secret-scanning.md) - E00-07, secret scanning in pre-commit, CI and GitHub push protection (DRAFT, 2026-09-14)
- [issue-38-dependabot-codeql.md](issue-38-dependabot-codeql.md) - E00-08, Dependabot updates and CodeQL code scanning (DRAFT, 2026-09-14)
- [issue-39-claude-md-commands.md](issue-39-claude-md-commands.md) - E00-09, everyday commands in CLAUDE.md and a generated make help (DRAFT, 2026-09-14)
- [issue-305-merge-rules.md](issue-305-merge-rules.md) - E00-15, merging without a label, and checks on the laptop only (RUN, 2026-12-20)
- [issue-40-41-46-legacy-teardown.md](issue-40-41-46-legacy-teardown.md) - E01-01, E01-02, E01-07, retiring the old server and publishing the maintenance page (DRAFT, 2026-09-14)
- [issue-42-aws-security-review.md](issue-42-aws-security-review.md) - E01-03, AWS account security review (DRAFT, 2026-09-15)
- [issue-43-aws-budget-alert.md](issue-43-aws-budget-alert.md) - E01-04, AWS monthly budget alert (DRAFT, 2026-09-16)
- [issue-44-retire-first-version-credentials.md](issue-44-retire-first-version-credentials.md) - E01-05, retire the first version's credentials (DRAFT, 2026-09-16)
- [issue-45-business-details.md](issue-45-business-details.md) - E01-06, business details for the site, invoices and legal pages (DRAFT, 2026-09-17)
- [issue-55-backend-versions-spike.md](issue-55-backend-versions-spike.md) - E03-01, confirming the database and versions and spiking library compatibility with Spring Boot 4.2 (DRAFT, 2026-09-27, revised 2026-12-19)
- [issue-56-maven-module-skeleton.md](issue-56-maven-module-skeleton.md) - E03-02, the Maven multi-module skeleton with shared kernel and app modules (RUN, 2026-12-19)
- [issue-57-service-boundary-checks.md](issue-57-service-boundary-checks.md) - E03-03, the checks that keep services independent (RUN, 2026-12-19)
- [issue-58-contract-round-trip-harness.md](issue-58-contract-round-trip-harness.md) - E03-04, the proof that contracts can cross a network (RUN, 2026-12-19)
- [issue-59-validated-configuration.md](issue-59-validated-configuration.md) - E03-05, settings that stop the program when they are wrong (RUN, 2026-12-19)
- [issue-60-flyway-and-roles.md](issue-60-flyway-and-roles.md) - E03-06, database changes per service and the two database roles (RUN, 2026-12-19)
- [issue-61-problem-details.md](issue-61-problem-details.md) - E03-07, one shape for every error (RUN, 2026-12-19)
- [issue-62-request-id-and-json-logs.md](issue-62-request-id-and-json-logs.md) - E03-08, the request id and JSON logs (RUN, 2026-12-19)
- [issue-63-health-endpoints.md](issue-63-health-endpoints.md) - E03-09, the health checks (RUN, 2026-12-19)
- [issue-64-http-filter-chain.md](issue-64-http-filter-chain.md) - E03-10, what every request must pass (RUN, 2026-12-19)
- [issue-65-rate-limiting.md](issue-65-rate-limiting.md) - E03-11, refusing whoever asks too often (RUN, 2026-12-19)
- [issue-66-openapi.md](issue-66-openapi.md) - E03-12, the API's description (RUN, 2026-12-19)
- [issue-67-scheduled-jobs.md](issue-67-scheduled-jobs.md) - E03-13, work the program does by itself (RUN, 2026-12-19)
- [issue-68-durable-events.md](issue-68-durable-events.md) - E03-14, events that a restart cannot lose (RUN, 2026-12-19)
- [issue-69-nextjs-scaffold.md](issue-69-nextjs-scaffold.md) - E04-01, the website's structure (RUN, 2026-12-20)
- [issue-70-typed-api-client.md](issue-70-typed-api-client.md) - E04-02, how the website asks the API (RUN, 2026-12-20)
- [issue-71-api-error-mapping-and-screens.md](issue-71-api-error-mapping-and-screens.md) - E04-03, what a shopper reads when something fails (RUN, 2026-12-20)
- [issue-72-catalog-page-caching.md](issue-72-catalog-page-caching.md) - E04-04, fast catalog pages that never show an old price (RUN, 2026-12-20)
- [issue-73-content-security-policy.md](issue-73-content-security-policy.md) - E04-05, what a browser may do on our pages (RUN, 2026-12-20)
- [issue-74-seo-base.md](issue-74-seo-base.md) - E04-06, what search engines and link previews show (RUN, 2026-12-20)
- [issue-75-website-tests.md](issue-75-website-tests.md) - E04-07, how the website is tested (RUN, 2026-12-20)
- [issue-76-frontend-checks-and-bundle-budget.md](issue-76-frontend-checks-and-bundle-budget.md) - E04-08, what the website's checks refuse (RUN, 2026-12-20)
- [issue-77-docker-compose-local-stack.md](issue-77-docker-compose-local-stack.md) - E05-01, the whole shop on one computer (RUN, 2026-12-20)
- [issue-78-razorpay-stub.md](issue-78-razorpay-stub.md) - E05-02, the stand-in for Razorpay (RUN, 2026-12-21)
- [issue-80-make-targets.md](issue-80-make-targets.md) - E05-04, short commands for the local shop (RUN, 2026-12-20)
- [issue-81-ci-api-and-web.md](issue-81-ci-api-and-web.md) - E05-05, the backend and the whole shop in `make ci` (RUN, 2026-12-20)
- [issue-82-playwright-axe-lighthouse-harness.md](issue-82-playwright-axe-lighthouse-harness.md) - E05-06, the shop in real browsers (RUN, 2026-12-20)
- [issue-101-email-outbox.md](issue-101-email-outbox.md) - E08-01, how the shop sends emails (RUN, 2026-12-20)
- [issue-102-email-bounces-complaints.md](issue-102-email-bounces-complaints.md) - E08-02, what happens after an email bounces (RUN, 2026-12-20)
- [issue-103-email-templates.md](issue-103-email-templates.md) - E08-03, what our emails look like and say (RUN, 2026-12-20)
- [issue-91-registration-email-verification.md](issue-91-registration-email-verification.md) - E07-01, how somebody gets an account (RUN, 2026-12-20)
- [issue-92-sign-in-sessions.md](issue-92-sign-in-sessions.md) - E07-02, signing in, staying signed in, and signing out (RUN, 2026-12-20)
- [issue-93-sessions-list-sign-out-all.md](issue-93-sessions-list-sign-out-all.md) - E07-03, where somebody is signed in (RUN, 2026-12-20)
- [issue-94-password-reset.md](issue-94-password-reset.md) - E07-04, a new password by email (RUN, 2026-12-20)
- [issue-95-password-change.md](issue-95-password-change.md) - E07-05, changing the password (RUN, 2026-12-20)
- [issue-96-google-sign-in.md](issue-96-google-sign-in.md) - E07-06, signing in with Google (RUN, 2026-12-20)
- [issue-97-admin-codes.md](issue-97-admin-codes.md) - E07-07, admins enter a code from their phone (RUN, 2026-12-20)
- [issue-98-first-admin.md](issue-98-first-admin.md) - E07-08, how somebody becomes an admin (RUN, 2026-12-20)
- [issue-99-address-book.md](issue-99-address-book.md) - E07-09, the shopper's name and addresses (RUN, 2026-12-20)
- [issue-100-admin-authorization-sweep.md](issue-100-admin-authorization-sweep.md) - E07-10, a test that asks who may call what (RUN, 2026-12-20)
- [issue-104-audit-log.md](issue-104-audit-log.md) - E08-04, the audit log (RUN, 2026-12-20)
- [issue-105-categories-spec-fields.md](issue-105-categories-spec-fields.md) - E09-01, categories and their specifications (RUN, 2026-12-20)
- [issue-106-brands.md](issue-106-brands.md) - E09-02, brands (RUN, 2026-12-20)
- [issue-107-products-skus-admin.md](issue-107-products-skus-admin.md) - E09-03, products and their versions (RUN, 2026-12-20)
- [issue-108-product-image-upload.md](issue-108-product-image-upload.md) - E09-04, pictures of products (RUN, 2026-12-20)
- [issue-109-product-listing-api.md](issue-109-product-listing-api.md) - E09-05, lists of products with filters (RUN, 2026-12-20)
- [issue-110-product-search.md](issue-110-product-search.md) - E09-06, the search (RUN, 2026-12-20)
- [issue-111-home-page.md](issue-111-home-page.md) - E09-07, the front page (RUN, 2026-12-20)
- [issue-112-category-listing-page.md](issue-112-category-listing-page.md) - E09-08, the page of a category, with filters (RUN, 2026-12-20)
- [issue-113-product-page.md](issue-113-product-page.md) - E09-09, the page of a product (RUN, 2026-12-20)
- [issue-114-brand-pages.md](issue-114-brand-pages.md) - E09-10, the page of a brand (RUN, 2026-12-20)
- [issue-115-compare-products.md](issue-115-compare-products.md) - E09-11, up to four products side by side (RUN, 2026-12-21)
- [issue-116-product-structured-data.md](issue-116-product-structured-data.md) - E09-12, what search engines and WhatsApp read of a product (RUN, 2026-12-20)
- [issue-117-catalog-sitemap.md](issue-117-catalog-sitemap.md) - E09-13, the list of all pages for search engines (RUN, 2026-12-21)
- [issue-118-header-footer.md](issue-118-header-footer.md) - E09-14, the header and the footer (RUN, 2026-12-20)
- [issue-119-stock-receipts-adjustments.md](issue-119-stock-receipts-adjustments.md) - E10-01, stock that admins change only by receipts and adjustments, with a history nobody can change (RUN, 2026-12-21)
- [issue-120-low-stock-view.md](issue-120-low-stock-view.md) - E10-02, a page of the versions on sale that run low, one limit for the shop, and `StockLow` once per crossing (RUN, 2026-12-21)
- [issue-121-product-availability.md](issue-121-product-availability.md) - E10-03, "In stock" or "Out of stock" for each version on the page of a product, asked anew for every visit (RUN, 2026-12-21)
- [issue-122-pincode-delivery-estimate.md](issue-122-pincode-delivery-estimate.md) - E10-04, the India Post pincode directory, the days of each state that admins give, and the delivery estimate on the page of a product (RUN, 2026-12-21)
- [issue-123-stock-reservations.md](issue-123-stock-reservations.md) - E10-05, holding stock for orders: races for the last units, repeats, every move, and the database guards (RUN, 2026-12-21)
- [issue-124-reservation-sweeper.md](issue-124-reservation-sweeper.md) - E10-06, the sweeper: which reservations, the edge of the grace period, two sweepers and a commit at once, and its log lines (RUN, 2026-12-21)
- [issue-125-guest-cart.md](issue-125-guest-cart.md) - E11-01, the guest cart: adding, limits, refusals, whose cart, how long it is kept, and a guest's cart in real browsers (RUN, 2026-12-21)
- [issue-126-signed-in-cart-merge.md](issue-126-signed-in-cart-merge.md) - E11-02, the signed-in cart and the merge: the rules, replays, two tabs at once, every way of signing in, and the merge in real browsers (RUN, 2026-12-22)
- [issue-127-cart-notices.md](issue-127-cart-notices.md) - E11-03, notices in the cart: when the price seen moves, "OK", stock of each line, inventory that does not answer, what a screen reader hears, and the notices in real browsers (RUN, 2026-12-22)
- [issue-128-mini-cart-drawer.md](issue-128-mini-cart-drawer.md) - E11-04, the cart drawer and the count: the newest answer wins, the count's name, the drawer's four states, its keyboard and focus, the size of the scripts, and the drawer in real browsers (RUN, 2026-12-22)
- [issue-129-wishlist.md](issue-129-wishlist.md) - E11-05, the wishlist: whose wishlist, the limit of 100 at once, products not on sale, the heart's names and states, saving after sign-in, the page's states, and the wishlist in real browsers (RUN, 2026-12-22)
- [issue-341-product-bottom-bar.md](issue-341-product-bottom-bar.md) - E09-15, the bar at the bottom of a phone: when it shows, its price and button, the band with the bar of compare, the room for the focus, and the bar in real browsers (RUN, 2026-12-22)
- [issue-130-gst-tax-engine.md](issue-130-gst-tax-engine.md) - E12-01, the GST engine: every worked example, every rate from 0 to 4000, the split of a discount, and nothing but whole numbers (RUN, 2026-12-21)
- [issue-131-checkout-quote-and-page.md](issue-131-checkout-quote-and-page.md) - E12-02, the checkout quote and the checkout page: every amount, the six problems, another shopper's address, one call of each kind for 1 line or 10, the page's states and choices, and checkout by keyboard in real browsers (RUN, 2026-12-22)
- [issue-132-delivery-fee-rules.md](issue-132-delivery-fee-rules.md) - E12-03, the delivery fee: its edge at the value, exactly, one paisa below and above; a change between two quotes; two admins at once; the admin page and the checkout's sentence (RUN, 2026-12-22)
- [issue-133-order-placement.md](issue-133-order-placement.md) - E12-04, placing an order: fifty shoppers for five units, one attempt sent ten times at once, a crash after each step, the rules of the tables, the button and the browsers (RUN, 2026-12-22)
- [issue-134-cash-on-delivery.md](issue-134-cash-on-delivery.md) - E12-05, cash on delivery: each limit at its boundary, ten placements of one shopper at once over five rounds, a lock held by the test, the rule of ₹2 lakh, the fee as a line, and the reasons on the page (RUN, 2026-12-22)
- [issue-135-order-confirmation.md](issue-135-order-confirmation.md) - E12-06, the confirmation page and the order emails: another shopper's number as a missing one, one outbox row for an event that comes twice or ten listeners at once, no other order in an email, the fee for cash as its own line, amounts written as on the website (RUN, 2026-12-22)
- [issue-136-shopper-order-history.md](issue-136-shopper-order-history.md) - E12-07, the history of orders and the order's page: nobody else's order in the list or by number, every order on exactly one page also with ties of time, one query for a page however many orders, words for every status and payment (RUN, 2026-12-22)
- [issue-356-buy-again.md](issue-356-buy-again.md) - E12-09, buying again: another shopper's number as a missing one with no cart touched, ten presses at once that put each line in once, lines off sale, out of stock and past a full cart named, today's prices with the order's as the price seen, and the press in real browsers (RUN, 2026-12-23)
- [issue-138-create-razorpay-payment.md](issue-138-create-razorpay-payment.md) - E13-01, starting a payment: the stored total and never the page's, nothing written for another shopper's order or one that does not wait, a late answer or a lost connection closed with a clean 503 and never sent twice, no open transaction during the call, a live shop that refuses the stand-in's key, and Razorpay's script on one page only (RUN, 2026-12-23)
- [issue-139-verify-payment.md](issue-139-verify-payment.md) - E13-02, checking a payment: Razorpay's published signature and every one-letter change of it, another order's payment, another amount or currency, one report ten times at once, a late or lost answer, a cancelled order, and no second payment while one is checked (RUN, 2026-12-23, every row passed in the full check of #139)
- [issue-140-razorpay-webhooks.md](issue-140-razorpay-webhooks.md) - E13-03, Razorpay's messages: Razorpay's published signature and every changed byte, the same JSON written again, ten copies at once, the message before and after the page's report, another amount or currency, a Razorpay that does not answer, and nothing kept of a forged message (RUN, 2026-12-23, every row passed in the full check of #140)
- [issue-141-retry-payment.md](issue-141-retry-payment.md) - E13-04, trying again to pay: a dismissed attempt and a failed one, then the next, a late capture of the first, two tabs at once, refusals that ask Razorpay nothing, `payNow` for every state and its agreement with the endpoint, and the dismissed-then-retried payment in the browser (PLANNED, 2026-12-24)
- [issue-162-coupons.md](issue-162-coupons.md) - E16-03, coupons: fifty shoppers for the last five uses, a crash after the use is held, every reason a code does not work, the worked example to the paisa, and no code in the built website (RUN, 2026-12-22)
- [issue-146-order-state-machine.md](issue-146-order-state-machine.md) - E14-01, the states of an order: every pair of statuses for every mover, two moves at once of which one wins, one key twice, a rolled-back move, the rules of the database, and one way only (RUN, 2026-12-22)
- [issue-147-admin-order-list-and-detail.md](issue-147-admin-order-list-and-detail.md) - E14-02, orders in admin: every filter alone and together, the edges of an India day, ties on pages in both orders, the exact fields with no person in the list, one query for a page and three for an order, and no second door (RUN, 2026-12-23)
- [issue-163-admin-dashboard.md](issue-163-admin-dashboard.md) - E16-04, the dashboard for admins: every number equal to its list, counted and summed, the edges of an India day, one query, each part of the page failing alone, and an order placed in real browsers that the tiles count (RUN, 2026-12-23)
- [issue-148-couriers-and-tracking-links.md](issue-148-couriers-and-tracking-links.md) - E14-03, couriers and tracking links: every rule of a tracking page, every sign of a tracking number, hiding, races, and the screen (RUN, 2026-12-22)
- [issue-168-consents-marketing-preferences.md](issue-168-consents-marketing-preferences.md) - E16-09, consents: both ways to sign up, a stranger's form, the rules of the table, one-step stopping, races, and boxes that open empty (RUN, 2026-12-22)
- [issue-86-container-images.md](issue-86-container-images.md) - E06-04, the images for the servers: what Docker gets, the names, every layer, the keys of Next.js, the holes of the system, and the shop on those images (RUN, 2026-12-22)
- [issue-166-account-data-export.md](issue-166-account-data-export.md) - E16-07, a shopper's copy of their data: two shoppers with data of every kind and nothing of one in the other's file, no secret, the limit of a day in India, ten at once, and the download in real browsers (RUN, 2026-12-22)
- [issue-164-admin-users-list.md](issue-164-admin-users-list.md) - E16-05, the accounts for admins: find one, see how its owner signs in, disable a shopper's; admins only on the server (RUN, 2026-12-21)
- [issue-165-audit-log-viewer.md](issue-165-audit-log-viewer.md) - E16-06, the history of changes for admins: filters, days in India, pages while entries arrive, plain words for every value (RUN, 2026-12-21)
- [issue-327-delivery-areas.md](issue-327-delivery-areas.md) - E10-07, delivery areas that admins add, the points of pincodes, the preview, and cash on delivery on the page of a product (RUN, 2026-12-21)
- [issue-49-theme-tokens.md](issue-49-theme-tokens.md) - E02-02, the first version's theme, unchanged (RUN, 2026-12-20)
- [issue-51-logo.md](issue-51-logo.md) - E02-04, the logo and the icons (RUN, 2026-12-20)
- [issue-352-name-and-address.md](issue-352-name-and-address.md) - E02-09, the shop's name and web address: another name in every page, title and email, and the check that finds a written one (RUN, 2026-12-23)
- [issue-365-kept-name-and-address.md](issue-365-kept-name-and-address.md) - E02-10, the kept address in the setting: the real shop listed, every copy closed (RUN, 2026-12-23)
- [issue-48-dark-text-on-teal.md](issue-48-dark-text-on-teal.md) - E02-01, dark text on teal: measured from the theme, white on teal refused in the code and on real pages, and the four kept pairs still let through (RUN, 2026-12-24)
- [issue-50-contrast-test.md](issue-50-contrast-test.md) - E02-03, which text is easy to read on which background (RUN, 2026-12-20)
- [issue-53-base-components.md](issue-53-base-components.md) - E02-06, buttons, links, badges and form fields (RUN, 2026-12-20)
- [issue-52-list-states.md](issue-52-list-states.md) - E02-05, loading, empty, no matches and error (RUN, 2026-12-20)
- [issue-309-actions-off.md](issue-309-actions-off.md) - E00-16, the repository says that GitHub Actions is off (RUN, 2026-12-20)
- [issue-247-legacy-dependabot-alerts.md](issue-247-legacy-dependabot-alerts.md) - E00-14, stopping the `legacy/` Dependabot alerts at the source (RUN in part, 2026-12-24)

## See also (do not follow recursively)

- [../../platform/testing.md](../../platform/testing.md) - the kinds of test and the bar for a pull request
