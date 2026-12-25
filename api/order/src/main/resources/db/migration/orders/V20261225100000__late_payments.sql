-- Payments that come late, and payments that come twice (#144). A payment that Razorpay captures when its order can
-- no longer take it is either kept, with the order confirmed on new stock, or given back in full, and never both.
-- Each such payment has one row here: one delivery of its event at a time holds the claim on it, the units that it
-- held are written down at once, and its decision is written once, under the order's lock, before anything follows.

-- A late payment may bring back an order that the shop cancelled when its time to pay ran out: one move more, by the
-- shop alone. The table of moves in the order service (Transitions) has the same row.
INSERT INTO orders.status_moves (from_status, to_status, actor, note_required) VALUES
    ('CANCELLED', 'CONFIRMED', 'SYSTEM', false);

CREATE TABLE orders.late_payments (
    -- The attempt, as the event PaymentCaptured names it. No foreign key, because payment is another service.
    payment_id     uuid        PRIMARY KEY,
    order_id       uuid        NOT NULL REFERENCES orders.orders (id),
    -- Until when one delivery of the event has the claim. Minus infinity before the first.
    leased_until   timestamptz NOT NULL,
    -- The units that this payment held, once, whether it was kept or not, so that they go back when it is not.
    reservation_id uuid        CONSTRAINT late_payments_reservation_once UNIQUE,
    decision       text        CONSTRAINT late_payments_decision_known CHECK (decision IN (
                                   'HELD_AGAIN', 'CAME_BACK', 'OUT_OF_STOCK', 'COUPON_GIVEN_BACK', 'CANCELLED_FIRST',
                                   'PAID_ALREADY')),
    decided_at     timestamptz,
    CONSTRAINT late_payments_decided_when CHECK ((decision IS NULL) = (decided_at IS NULL)),
    -- A payment that is kept holds the units of its order.
    CONSTRAINT late_payments_kept_with_stock CHECK (
        decision IS NULL OR decision NOT IN ('HELD_AGAIN', 'CAME_BACK') OR reservation_id IS NOT NULL)
);
CREATE INDEX late_payments_of_an_order ON orders.late_payments (order_id);
-- An order is paid by one payment: at most one late payment of it is ever kept.
CREATE UNIQUE INDEX late_payments_keep_one ON orders.late_payments (order_id)
    WHERE decision IN ('HELD_AGAIN', 'CAME_BACK');

-- The shop never forgets a late payment, and decides it once.
REVOKE DELETE, UPDATE ON orders.late_payments FROM pk_app;
GRANT UPDATE (leased_until, reservation_id, decision, decided_at) ON orders.late_payments TO pk_app;

-- What may change of a row: its lease and its units while it is not decided, its units only once, and its decision
-- once, with its moment. Nothing after that.
CREATE FUNCTION orders.late_payments_decide_once() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF (NEW.payment_id, NEW.order_id) IS DISTINCT FROM (OLD.payment_id, OLD.order_id)
        OR OLD.decision IS NOT NULL
        OR (OLD.reservation_id IS NOT NULL AND NEW.reservation_id IS DISTINCT FROM OLD.reservation_id) THEN
        RAISE EXCEPTION 'late payment % changes only once, before its decision (late_payments_decide_once)',
            OLD.payment_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'late_payments_decide_once';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER late_payments_decide_once BEFORE UPDATE ON orders.late_payments
    FOR EACH ROW EXECUTE FUNCTION orders.late_payments_decide_once();

-- An order that a late payment keeps holds new units: the shop may change its reservation, and only to the units of
-- a decision of this order that keeps the payment, together with its payment taken, while the order waited or was
-- cancelled. Every other change of what an order holds is refused, also a mistake in the code.
GRANT UPDATE (reservation_id) ON orders.orders TO pk_app;
CREATE FUNCTION orders.reservation_follows_a_late_payment() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.reservation_id IS DISTINCT FROM OLD.reservation_id AND NOT (
        OLD.payment_method = 'ONLINE'
        AND OLD.status IN ('PENDING_PAYMENT', 'CANCELLED')
        AND NEW.payment_status = 'CAPTURED'
        AND EXISTS (
            SELECT 1 FROM orders.late_payments
             WHERE order_id = NEW.id AND reservation_id = NEW.reservation_id
               AND decision IN ('HELD_AGAIN', 'CAME_BACK'))) THEN
        RAISE EXCEPTION 'order % holds only the units of a late payment that keeps it (orders_reservation_follows_a_late_payment)',
            OLD.id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'orders_reservation_follows_a_late_payment';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER orders_reservation_follows_a_late_payment BEFORE UPDATE OF reservation_id ON orders.orders
    FOR EACH ROW EXECUTE FUNCTION orders.reservation_follows_a_late_payment();
