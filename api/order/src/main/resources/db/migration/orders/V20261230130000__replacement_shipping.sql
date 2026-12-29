-- Shipping and delivering a replacement (#435).
--
-- An admin ships the replacement of an order at REPLACEMENT_DUE as #149 ships a sale: first a ship request of the
-- replacement, under the lock of the order's row, and from then on the order moves only to REPLACEMENT_SHIPPED; then,
-- with no transaction open, its delivery challan, its parcel, its units sold and the move. Then an admin marks it
-- delivered, and the order is REPLACED. The design: docs/design/low-level/issue-435-ship-replacement.md.
-- The rules below are the second door: the code keeps them already.

-- The two new statuses, everywhere that the statuses are named.
ALTER TABLE orders.orders DROP CONSTRAINT orders_status_known;
ALTER TABLE orders.orders ADD CONSTRAINT orders_status_known CHECK (status IN (
    'PENDING_PAYMENT', 'CONFIRMED', 'PACKED', 'SHIPPED', 'DELIVERED', 'RTO',
    'RETURN_REQUESTED', 'RETURNED', 'REPLACEMENT_DUE', 'REPLACEMENT_SHIPPED', 'REPLACED', 'CANCELLED'));
ALTER TABLE orders.status_moves DROP CONSTRAINT status_moves_from_known;
ALTER TABLE orders.status_moves ADD CONSTRAINT status_moves_from_known CHECK (from_status IN (
    'PENDING_PAYMENT', 'CONFIRMED', 'PACKED', 'SHIPPED', 'DELIVERED', 'RTO',
    'RETURN_REQUESTED', 'RETURNED', 'REPLACEMENT_DUE', 'REPLACEMENT_SHIPPED', 'REPLACED', 'CANCELLED'));
ALTER TABLE orders.status_moves DROP CONSTRAINT status_moves_to_known;
ALTER TABLE orders.status_moves ADD CONSTRAINT status_moves_to_known CHECK (to_status IN (
    'PENDING_PAYMENT', 'CONFIRMED', 'PACKED', 'SHIPPED', 'DELIVERED', 'RTO',
    'RETURN_REQUESTED', 'RETURNED', 'REPLACEMENT_DUE', 'REPLACEMENT_SHIPPED', 'REPLACED', 'CANCELLED'));

-- The two moves, by an admin, with no note required. Transitions in the order service says the same, and a test keeps
-- the two equal.
INSERT INTO orders.status_moves (from_status, to_status, actor, note_required) VALUES
    ('REPLACEMENT_DUE', 'REPLACEMENT_SHIPPED', 'ADMIN', false),
    ('REPLACEMENT_SHIPPED', 'REPLACED', 'ADMIN', false);

-- An order whose replacement is on its way is not finished: its shopper waits for the parcel (#167). A replaced order
-- is.
CREATE OR REPLACE FUNCTION orders.is_under_way(status text) RETURNS boolean LANGUAGE sql IMMUTABLE AS $$
    SELECT status IN (
        'PENDING_PAYMENT', 'CONFIRMED', 'PACKED', 'SHIPPED', 'RETURN_REQUESTED', 'REPLACEMENT_DUE', 'REPLACEMENT_SHIPPED')
$$;

-- One row for each order whose replacement began to ship: the parcel that it asked for, and the reservation whose
-- units leave with it. That is the replacement's own, or the one that held them again when the sweeper gave the first
-- back (replacement_lost_its_stock, #403). No foreign key to the courier or the reservation, because shipping and
-- inventory are other services.
CREATE TABLE orders.replacement_ship_requests (
    order_id        uuid        NOT NULL REFERENCES orders.replacements (order_id),
    -- The idempotency key of the press that wrote it, which the move to REPLACEMENT_SHIPPED carries too.
    request_key     uuid        NOT NULL CONSTRAINT replacement_ship_requests_key_once UNIQUE,
    courier_id      uuid        NOT NULL,
    -- As the shipping service tidied it: 1 to 40 signs.
    tracking_number text        NOT NULL
                    CONSTRAINT replacement_ship_requests_tracking_number_length
                    CHECK (char_length(tracking_number) BETWEEN 1 AND 40),
    reservation_id  uuid        NOT NULL,
    -- The admin who began the shipping, whom the move to REPLACEMENT_SHIPPED names too.
    asked_by        uuid        NOT NULL,
    asked_at        timestamptz NOT NULL,
    CONSTRAINT replacement_ship_requests_order_once PRIMARY KEY (order_id)
);
-- A request stays as it was written: the steps after it follow what it says.
REVOKE UPDATE, DELETE ON orders.replacement_ship_requests FROM pk_app;

-- A request is written only for an order at REPLACEMENT_DUE. The row of the order is share-locked, so that a move of
-- the order that is under way finishes first, and is read again then. Its units are never those whose parcel left
-- with the sale.
CREATE FUNCTION orders.replacement_ship_request_of_a_due_order() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    sold uuid;
BEGIN
    SELECT reservation_id INTO sold FROM orders.orders
     WHERE id = NEW.order_id AND status = 'REPLACEMENT_DUE' FOR SHARE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'the replacement of order % is not due (replacement_ship_requests_of_due_orders)', NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'replacement_ship_requests_of_due_orders';
    END IF;
    IF NEW.reservation_id = sold THEN
        RAISE EXCEPTION 'the replacement of order % would sell the units of the parcel that left (replacement_ship_requests_new_stock)',
                NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'replacement_ship_requests_new_stock';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER replacement_ship_requests_of_due_orders BEFORE INSERT ON orders.replacement_ship_requests
    FOR EACH ROW EXECUTE FUNCTION orders.replacement_ship_request_of_a_due_order();

-- A move to REPLACEMENT_SHIPPED is the one that the order's request asked for, with the request's key. REPLACEMENT_DUE
-- leads nowhere else, so no rule says that once shipping began the order moves only there. It runs after
-- orders.apply_status_move (the names of triggers decide their order), as order_status_history_ship_request does.
CREATE FUNCTION orders.move_follows_replacement_ship_request() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.to_status = 'REPLACEMENT_SHIPPED' AND NOT EXISTS (
        SELECT 1 FROM orders.replacement_ship_requests WHERE order_id = NEW.order_id AND request_key = NEW.move_key) THEN
        RAISE EXCEPTION 'the replacement of order % is shipped only as its request asked (order_status_history_replacement_shipped_as_asked)',
            NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'order_status_history_replacement_shipped_as_asked';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER order_status_history_replacement_ship_request BEFORE INSERT ON orders.order_status_history
    FOR EACH ROW WHEN (NEW.to_status = 'REPLACEMENT_SHIPPED')
    EXECUTE FUNCTION orders.move_follows_replacement_ship_request();

-- An order paid in cash keeps its cash collected at every status of its replacement, checked when the transaction
-- ends.
CREATE OR REPLACE FUNCTION orders.orders_cash_collected_when_replacing() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    now_status  text;
    now_payment text;
BEGIN
    -- The row as the transaction leaves it, not as this one statement wrote it.
    SELECT status, payment_status INTO now_status, now_payment FROM orders.orders WHERE id = NEW.id;
    IF now_status IN ('REPLACEMENT_DUE', 'REPLACEMENT_SHIPPED', 'REPLACED') AND now_payment <> 'COD_COLLECTED' THEN
        RAISE EXCEPTION 'order % in cash is replaced with its payment %, not COD_COLLECTED (orders_cash_collected_when_replacing)',
                NEW.id, now_payment
            USING ERRCODE = 'check_violation', CONSTRAINT = 'orders_cash_collected_when_replacing';
    END IF;
    RETURN NULL;
END $$;
