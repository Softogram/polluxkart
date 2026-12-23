# Parity checklist: legacy features versus the rebuild

The `legacy/` folder is deleted only when every line below is ticked.
A line is ticked when the rebuilt feature works end to end on staging, or when the owner has decided in writing to drop it.
Dropped items say why, next to the line.

"Parity" here means the new store does at least what the old one tried to do.
It does not mean copying the old behaviour, which was often wrong (see [`audit-2026-09.md`](audit-2026-09.md)).

## Storefront

- [ ] Home page with categories and featured products (real data only)
- [ ] Store listing with category, brand and price filters, sorting and pagination
- [ ] Search
- [ ] Product page with image gallery, details and reviews
- [ ] Cart
- [ ] Wishlist
- [ ] Checkout with saved addresses
- [ ] Cash on delivery
- [ ] Razorpay online payment
- [ ] Order history. Built (#136): `/account/orders` and the page of each order, ticked once it works on staging
- [ ] Re-order from a past order. Built (#356): "Buy again" on the page of each order puts the lines still on sale into the cart at today's prices, and names every line that cannot go in (delegated choice, 2026-12-23, "Buying again from a past order"). Ticked once it works on staging

## Accounts

- [ ] Register and log in with email and password
- [ ] Password reset (rebuilt securely, see audit 1.1)
- [ ] Phone OTP login (planned after launch, needs DLT registration)

## Admin

- [ ] Dashboard with order, revenue and low-stock numbers. Built (#163): `/admin` shows the orders to pack, the orders placed today and in seven days with their value by status, and low stock; no number is called revenue until the accountant says what it is (delegated choice, 2026-12-23, "The dashboard for admins"), ticked once it works on staging
- [ ] Products: create, edit, archive, images, stock
- [ ] Categories
- [ ] Brands
- [ ] Promotions and coupon codes
- [ ] Orders: list, filter, update status, tracking number
- [ ] Users: list, change role. The list is built (#164); the role changes only with a command on the server, on purpose (delegated choice, 2026-12-21, "Accounts in admin")
- [ ] Inventory with stock movement log
- [ ] Image uploads

## Emails

- [ ] Order confirmation
- [ ] Shipped notification with tracking
