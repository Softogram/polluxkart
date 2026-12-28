-- A return asked for (#151): at launch the shopper asks the shop, and an admin records the request on the order's
-- page, so the table of moves names the admin for it, not the shopper (docs/design/low-level/issue-151-returns.md).
-- Transitions in the order service says the same, and a test keeps the two equal. E20-05 brings the shopper back.
UPDATE orders.status_moves SET actor = 'ADMIN'
 WHERE from_status = 'DELIVERED' AND to_status = 'RETURN_REQUESTED' AND actor = 'SHOPPER';

-- Why the return was asked for: one row for each move to RETURN_REQUESTED, written in the move's transaction, with one
-- of the owner's three reasons (#169). It never changes, also after the return is declined or accepted.
CREATE TABLE orders.return_requests (
    move_id  uuid PRIMARY KEY REFERENCES orders.order_status_history (id),
    order_id uuid NOT NULL REFERENCES orders.orders (id),
    reason   text NOT NULL CONSTRAINT return_requests_reason_known CHECK (reason IN ('DAMAGED', 'FAULTY', 'WRONG_ITEM'))
);
CREATE INDEX return_requests_of_an_order ON orders.return_requests (order_id);
-- A reason stays as it was given: the running shop adds rows and reads them, and nothing else.
REVOKE UPDATE, DELETE ON orders.return_requests FROM pk_app;

-- A row belongs to a move of its own order to RETURN_REQUESTED.
CREATE FUNCTION orders.return_requests_of_a_request() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM orders.order_status_history
         WHERE id = NEW.move_id AND order_id = NEW.order_id AND to_status = 'RETURN_REQUESTED') THEN
        RAISE EXCEPTION 'move % is no return asked for of order % (return_requests_of_a_request)', NEW.move_id, NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'return_requests_of_a_request';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER return_requests_of_a_request BEFORE INSERT ON orders.return_requests
    FOR EACH ROW EXECUTE FUNCTION orders.return_requests_of_a_request();

-- A move to RETURN_REQUESTED is checked when its transaction ends: it has its reason. So no return is asked for
-- without one.
CREATE FUNCTION orders.order_status_history_return_asked_why() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM orders.return_requests WHERE move_id = NEW.id) THEN
        RAISE EXCEPTION 'the return of order % was asked for without a reason (order_status_history_return_asked_why)',
                NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'order_status_history_return_asked_why';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER order_status_history_return_asked_why AFTER INSERT ON orders.order_status_history
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW WHEN (NEW.to_status = 'RETURN_REQUESTED')
    EXECUTE FUNCTION orders.order_status_history_return_asked_why();
