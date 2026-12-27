-- What an admin found in a parcel that came back to the shop undelivered (#152, RTO: return to origin): for each line
-- of the order, how many units passed the check and go back on sale. The others are written off, and the note of the
-- move to RTO says why. The rows are written in the transaction of that move, one for each line, and never change.
CREATE TABLE orders.sent_back_lines (
    order_id   uuid     NOT NULL,
    position   smallint NOT NULL,
    units_back smallint NOT NULL,
    PRIMARY KEY (order_id, position),
    CONSTRAINT sent_back_lines_of_an_item FOREIGN KEY (order_id, position)
        REFERENCES orders.order_items (order_id, position)
);
-- What came back stays as it was found: the running shop adds rows and reads them, and nothing else.
REVOKE UPDATE, DELETE ON orders.sent_back_lines FROM pk_app;

-- Only for an order that came back, and never more units than its line holds. The action holds the order's row while
-- it writes, so the order cannot move away while this is checked.
CREATE FUNCTION orders.sent_back_lines_as_found() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    sold integer;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM orders.orders WHERE id = NEW.order_id AND status = 'RTO') THEN
        RAISE EXCEPTION 'order % did not come back (sent_back_lines_of_an_order_back)', NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'sent_back_lines_of_an_order_back';
    END IF;
    SELECT quantity INTO sold FROM orders.order_items WHERE order_id = NEW.order_id AND position = NEW.position;
    IF NEW.units_back < 0 OR NEW.units_back > coalesce(sold, 0) THEN
        RAISE EXCEPTION 'line % of order % holds % units, not % (sent_back_lines_within_the_line)',
                NEW.position, NEW.order_id, sold, NEW.units_back
            USING ERRCODE = 'check_violation', CONSTRAINT = 'sent_back_lines_within_the_line';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER sent_back_lines_as_found BEFORE INSERT ON orders.sent_back_lines
    FOR EACH ROW EXECUTE FUNCTION orders.sent_back_lines_as_found();

-- A move to RTO is checked when its transaction ends: every line of its order has its row, and a note says why when
-- any unit is written off. So no order comes back without what the admin found in its parcel.
CREATE FUNCTION orders.order_status_history_sent_back_checked() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM orders.order_items i
          LEFT JOIN orders.sent_back_lines b ON b.order_id = i.order_id AND b.position = i.position
         WHERE i.order_id = NEW.order_id AND b.position IS NULL) THEN
        RAISE EXCEPTION 'order % came back without what was found of each line (order_status_history_sent_back_checked)',
                NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'order_status_history_sent_back_checked';
    END IF;
    IF NEW.note IS NULL AND EXISTS (
        SELECT 1 FROM orders.order_items i
          JOIN orders.sent_back_lines b ON b.order_id = i.order_id AND b.position = i.position
         WHERE i.order_id = NEW.order_id AND b.units_back < i.quantity) THEN
        RAISE EXCEPTION 'order % came back with units written off and no note why (order_status_history_sent_back_checked)',
                NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'order_status_history_sent_back_checked';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER order_status_history_sent_back_checked AFTER INSERT ON orders.order_status_history
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.to_status = 'RTO')
    EXECUTE FUNCTION orders.order_status_history_sent_back_checked();
