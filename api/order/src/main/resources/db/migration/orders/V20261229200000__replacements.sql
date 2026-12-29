-- A return accepted with a replacement of the same item in place of a refund (#403).
--
-- An admin who has the item back and checked it moves the order from RETURN_REQUESTED to REPLACEMENT_DUE. In the
-- transaction of that move: what passed the check of each line, in orders.returned_lines as for a refund (#401), and
-- the replacement, in orders.replacements, with the reservation in inventory that holds its units. No money moves:
-- the payment stays as it was, and an order in cash keeps its cash collected. The first invoice stays, and the
-- replacement travels with a delivery challan when it ships (#434, #435).
-- The rules below are the second door: the code keeps them already.

-- The new status, everywhere that the statuses are named.
ALTER TABLE orders.orders DROP CONSTRAINT orders_status_known;
ALTER TABLE orders.orders ADD CONSTRAINT orders_status_known CHECK (status IN (
    'PENDING_PAYMENT', 'CONFIRMED', 'PACKED', 'SHIPPED', 'DELIVERED', 'RTO',
    'RETURN_REQUESTED', 'RETURNED', 'REPLACEMENT_DUE', 'CANCELLED'));
ALTER TABLE orders.status_moves DROP CONSTRAINT status_moves_from_known;
ALTER TABLE orders.status_moves ADD CONSTRAINT status_moves_from_known CHECK (from_status IN (
    'PENDING_PAYMENT', 'CONFIRMED', 'PACKED', 'SHIPPED', 'DELIVERED', 'RTO',
    'RETURN_REQUESTED', 'RETURNED', 'REPLACEMENT_DUE', 'CANCELLED'));
ALTER TABLE orders.status_moves DROP CONSTRAINT status_moves_to_known;
ALTER TABLE orders.status_moves ADD CONSTRAINT status_moves_to_known CHECK (to_status IN (
    'PENDING_PAYMENT', 'CONFIRMED', 'PACKED', 'SHIPPED', 'DELIVERED', 'RTO',
    'RETURN_REQUESTED', 'RETURNED', 'REPLACEMENT_DUE', 'CANCELLED'));

-- The move, by an admin, with no note required. Transitions in the order service says the same, and a test keeps the
-- two equal.
INSERT INTO orders.status_moves (from_status, to_status, actor, note_required) VALUES
    ('RETURN_REQUESTED', 'REPLACEMENT_DUE', 'ADMIN', false);

-- An order whose replacement is due is not finished: its shopper waits for a parcel (#167).
CREATE OR REPLACE FUNCTION orders.is_under_way(status text) RETURNS boolean LANGUAGE sql IMMUTABLE AS $$
    SELECT status IN ('PENDING_PAYMENT', 'CONFIRMED', 'PACKED', 'SHIPPED', 'RETURN_REQUESTED', 'REPLACEMENT_DUE')
$$;

-- What came back of each line is recorded for a return accepted either way, with a refund or with a replacement.
CREATE OR REPLACE FUNCTION orders.returned_lines_as_found() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    sold integer;
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM orders.orders WHERE id = NEW.order_id AND status IN ('RETURNED', 'REPLACEMENT_DUE')) THEN
        RAISE EXCEPTION 'order % was not returned (returned_lines_of_an_order_returned)', NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'returned_lines_of_an_order_returned';
    END IF;
    SELECT quantity INTO sold FROM orders.order_items WHERE order_id = NEW.order_id AND position = NEW.position;
    IF NEW.units_back < 0 OR NEW.units_back > coalesce(sold, 0) THEN
        RAISE EXCEPTION 'line % of order % holds % units, not % (returned_lines_within_the_line)',
                NEW.position, NEW.order_id, sold, NEW.units_back
            USING ERRCODE = 'check_violation', CONSTRAINT = 'returned_lines_within_the_line';
    END IF;
    RETURN NEW;
END $$;

-- And a move to either is checked when its transaction ends: every line has its row, and a note says why when any
-- unit is written off.
DROP TRIGGER order_status_history_return_checked ON orders.order_status_history;
CREATE CONSTRAINT TRIGGER order_status_history_return_checked AFTER INSERT ON orders.order_status_history
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.to_status IN ('RETURNED', 'REPLACEMENT_DUE'))
    EXECUTE FUNCTION orders.order_status_history_return_checked();

-- One row for each order whose return was accepted with a replacement: its move, and the reservation in inventory
-- that holds the replacement's units. No foreign key to the reservation, because inventory is another service.
-- #435 records the replacement's parcel and challan beside it.
CREATE TABLE orders.replacements (
    order_id       uuid PRIMARY KEY REFERENCES orders.orders (id),
    move_id        uuid NOT NULL UNIQUE REFERENCES orders.order_status_history (id),
    reservation_id uuid NOT NULL UNIQUE
);
-- A replacement stays as it was accepted: the running shop adds rows and reads them, and nothing else.
REVOKE UPDATE, DELETE ON orders.replacements FROM pk_app;

-- A row is written only in the transaction of its order's move to REPLACEMENT_DUE, which holds the order's row, and
-- its units are held by a reservation of their own, never the one whose parcel left.
CREATE FUNCTION orders.replacements_as_moved() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM orders.orders o
          JOIN orders.order_status_history h ON h.order_id = o.id
         WHERE o.id = NEW.order_id AND o.status = 'REPLACEMENT_DUE'
           AND h.id = NEW.move_id AND h.to_status = 'REPLACEMENT_DUE') THEN
        RAISE EXCEPTION 'move % is no replacement due of order % (replacements_as_moved)', NEW.move_id, NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'replacements_as_moved';
    END IF;
    IF EXISTS (SELECT 1 FROM orders.orders WHERE id = NEW.order_id AND reservation_id = NEW.reservation_id) THEN
        RAISE EXCEPTION 'the replacement of order % holds the stock of the parcel that left (replacements_hold_new_stock)',
                NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'replacements_hold_new_stock';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER replacements_as_moved BEFORE INSERT ON orders.replacements
    FOR EACH ROW EXECUTE FUNCTION orders.replacements_as_moved();

-- A move to REPLACEMENT_DUE is checked when its transaction ends: it has its replacement. So no replacement is due
-- without units held for it.
CREATE FUNCTION orders.order_status_history_replacement_held() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM orders.replacements WHERE move_id = NEW.id) THEN
        RAISE EXCEPTION 'the replacement of order % is due with no stock held for it (order_status_history_replacement_held)',
                NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'order_status_history_replacement_held';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER order_status_history_replacement_held AFTER INSERT ON orders.order_status_history
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.to_status = 'REPLACEMENT_DUE')
    EXECUTE FUNCTION orders.order_status_history_replacement_held();

-- An order paid in cash is replaced only once its cash was collected, and keeps it so, checked when the transaction
-- ends. With orders_cash_owed_when_returned (#401), a replaced cash order owes nothing back.
CREATE FUNCTION orders.orders_cash_collected_when_replacing() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    now_status  text;
    now_payment text;
BEGIN
    -- The row as the transaction leaves it, not as this one statement wrote it.
    SELECT status, payment_status INTO now_status, now_payment FROM orders.orders WHERE id = NEW.id;
    IF now_status = 'REPLACEMENT_DUE' AND now_payment <> 'COD_COLLECTED' THEN
        RAISE EXCEPTION 'order % in cash waits for its replacement with its payment %, not COD_COLLECTED (orders_cash_collected_when_replacing)',
                NEW.id, now_payment
            USING ERRCODE = 'check_violation', CONSTRAINT = 'orders_cash_collected_when_replacing';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER orders_cash_collected_when_replacing
    AFTER INSERT OR UPDATE OF status, payment_status ON orders.orders
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.payment_method = 'CASH_ON_DELIVERY')
    EXECUTE FUNCTION orders.orders_cash_collected_when_replacing();
