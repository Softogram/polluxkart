-- What an admin found in the items of a return that the shop accepted (#401): for each line of the order, how many
-- units passed the check and go back on sale. The others are written off, and the note of the move to RETURNED says
-- why. The rows are written in the transaction of that move, one for each line, and never change. The same shape and
-- rules as orders.sent_back_lines (#152), for RETURNED in place of RTO.
CREATE TABLE orders.returned_lines (
    order_id   uuid     NOT NULL,
    position   smallint NOT NULL,
    units_back smallint NOT NULL,
    PRIMARY KEY (order_id, position),
    CONSTRAINT returned_lines_of_an_item FOREIGN KEY (order_id, position)
        REFERENCES orders.order_items (order_id, position)
);
-- What came back stays as it was found: the running shop adds rows and reads them, and nothing else.
REVOKE UPDATE, DELETE ON orders.returned_lines FROM pk_app;

-- Only for an order whose return was accepted, and never more units than its line holds. The action holds the order's
-- row while it writes, so the order cannot move away while this is checked.
CREATE FUNCTION orders.returned_lines_as_found() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    sold integer;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM orders.orders WHERE id = NEW.order_id AND status = 'RETURNED') THEN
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
CREATE TRIGGER returned_lines_as_found BEFORE INSERT ON orders.returned_lines
    FOR EACH ROW EXECUTE FUNCTION orders.returned_lines_as_found();

-- A move to RETURNED is checked when its transaction ends: every line of its order has its row, and a note says why
-- when any unit is written off. So no return is accepted without what the admin found of each line.
CREATE FUNCTION orders.order_status_history_return_checked() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM orders.order_items i
          LEFT JOIN orders.returned_lines r ON r.order_id = i.order_id AND r.position = i.position
         WHERE i.order_id = NEW.order_id AND r.position IS NULL) THEN
        RAISE EXCEPTION 'order % was returned without what was found of each line (order_status_history_return_checked)',
                NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'order_status_history_return_checked';
    END IF;
    IF NEW.note IS NULL AND EXISTS (
        SELECT 1 FROM orders.order_items i
          JOIN orders.returned_lines r ON r.order_id = i.order_id AND r.position = i.position
         WHERE i.order_id = NEW.order_id AND r.units_back < i.quantity) THEN
        RAISE EXCEPTION 'order % was returned with units written off and no note why (order_status_history_return_checked)',
                NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'order_status_history_return_checked';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER order_status_history_return_checked AFTER INSERT ON orders.order_status_history
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.to_status = 'RETURNED')
    EXECUTE FUNCTION orders.order_status_history_return_checked();

-- An order paid in cash is RETURNED exactly when the shop owes its cash back or paid it back, checked when the
-- transaction ends: the move to RETURNED and the debt are written together, under the order's lock. So a returned
-- cash order never owes nothing, and no other cash order owes anything. With orders_cash_collected_as_recorded
-- (#150), only cash that was recorded can be owed.
CREATE FUNCTION orders.orders_cash_owed_when_returned() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    now_status  text;
    now_payment text;
BEGIN
    -- The row as the transaction leaves it, not as this one statement wrote it.
    SELECT status, payment_status INTO now_status, now_payment FROM orders.orders WHERE id = NEW.id;
    IF (now_status = 'RETURNED') <> (now_payment IN ('REFUND_PENDING', 'REFUNDED')) THEN
        RAISE EXCEPTION 'order % in cash is % and its payment %: a returned cash order owes its cash back, and no other does (orders_cash_owed_when_returned)',
                NEW.id, now_status, now_payment
            USING ERRCODE = 'check_violation', CONSTRAINT = 'orders_cash_owed_when_returned';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER orders_cash_owed_when_returned AFTER INSERT OR UPDATE OF status, payment_status ON orders.orders
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.payment_method = 'CASH_ON_DELIVERY')
    EXECUTE FUNCTION orders.orders_cash_owed_when_returned();

-- The cash of an order paid in cash is owed only once it was collected, and paid back only once it was owed. With
-- orders_cash_collected_as_recorded (#150), cash that nobody recorded is never owed, and cash is never paid back twice.
CREATE FUNCTION orders.orders_cash_owed_as_collected() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.payment_method = 'CASH_ON_DELIVERY' AND NEW.payment_status <> OLD.payment_status
        AND ((NEW.payment_status = 'REFUND_PENDING' AND OLD.payment_status <> 'COD_COLLECTED')
             OR (NEW.payment_status = 'REFUNDED' AND OLD.payment_status <> 'REFUND_PENDING')) THEN
        RAISE EXCEPTION 'the cash of order % is owed only once collected, and paid back only once owed, not % after % (orders_cash_owed_as_collected)',
                NEW.id, NEW.payment_status, OLD.payment_status
            USING ERRCODE = 'check_violation', CONSTRAINT = 'orders_cash_owed_as_collected';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER orders_cash_owed_as_collected BEFORE UPDATE OF payment_status ON orders.orders
    FOR EACH ROW EXECUTE FUNCTION orders.orders_cash_owed_as_collected();
