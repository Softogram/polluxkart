-- Payments that run out (#142): the job payment_expiry asks Razorpay what became of the money of each online order
-- whose stock hold is over, with no transaction open, so it cannot hold the order's row while it asks. Instead it
-- writes here when it will look at the order next. A run takes an order by moving that moment past the time that one
-- look can last, which is its lease, and puts it back when it is done. Every due order gets its row when a run
-- begins, at minus infinity, so the claim is one locked row of this table. An order whose money was taken after its
-- stock went back is never looked at again: infinity, until #144 handles it.
CREATE TABLE orders.payment_expiry_checks (
    order_id      uuid        PRIMARY KEY REFERENCES orders.orders (id),
    next_check_at timestamptz NOT NULL
);
-- The shop writes and changes the moments, and never forgets an order: the row says that it was looked at.
REVOKE DELETE ON orders.payment_expiry_checks FROM pk_app;
