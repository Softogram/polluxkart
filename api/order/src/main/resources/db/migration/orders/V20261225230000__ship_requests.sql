-- Shipping an order (#149). Before the invoice is asked for, an admin's shipping writes its ship request, under the
-- lock of the order's row, and from then on the order moves only to SHIPPED. So of a ship and a cancel at the same
-- moment exactly one wins, and a cancelled order never has an invoice. The design:
-- docs/design/low-level/issue-149-pack-and-ship.md.

CREATE TABLE orders.ship_requests (
    order_id        uuid        NOT NULL REFERENCES orders.orders (id),
    -- The idempotency key of the press that wrote it, which the move to SHIPPED carries too.
    request_key     uuid        NOT NULL CONSTRAINT ship_requests_key_once UNIQUE,
    -- The courier, in the shipping service's schema, which no foreign key may reach.
    courier_id      uuid        NOT NULL,
    -- As the shipping service tidied it: 1 to 40 signs.
    tracking_number text        NOT NULL
                    CONSTRAINT ship_requests_tracking_number_length
                    CHECK (char_length(tracking_number) BETWEEN 1 AND 40),
    -- The admin who began the shipping, whom the move to SHIPPED names too.
    asked_by        uuid        NOT NULL,
    asked_at        timestamptz NOT NULL,
    CONSTRAINT ship_requests_order_once PRIMARY KEY (order_id)
);
-- A ship request stays as it was written: the steps after it follow what it says.
REVOKE UPDATE, DELETE ON orders.ship_requests FROM pk_app;

-- A ship request is written only for an order that is PACKED. The row of the order is shared-locked, so that a move
-- of the order that is under way finishes first, and is read again then.
CREATE FUNCTION orders.ship_request_of_a_packed_order() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM 1 FROM orders.orders WHERE id = NEW.order_id AND status = 'PACKED' FOR SHARE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'order % is not packed (ship_requests_of_packed_orders)', NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'ship_requests_of_packed_orders';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER ship_requests_of_packed_orders BEFORE INSERT ON orders.ship_requests
    FOR EACH ROW EXECUTE FUNCTION orders.ship_request_of_a_packed_order();

-- Once shipping began, the order moves only to SHIPPED; and a move to SHIPPED is the one that its ship request asked
-- for, with the request's key. It runs after orders.apply_status_move (the names of triggers decide their order), so
-- a move that waited for the order's row reads the request that was written meanwhile.
CREATE FUNCTION orders.move_follows_ship_request() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.from_status = 'PACKED' AND NEW.to_status <> 'SHIPPED'
       AND EXISTS (SELECT 1 FROM orders.ship_requests WHERE order_id = NEW.order_id) THEN
        RAISE EXCEPTION 'shipping of order % began, so it moves only to SHIPPED (order_status_history_shipping_began)',
            NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'order_status_history_shipping_began';
    END IF;
    IF NEW.to_status = 'SHIPPED' AND NOT EXISTS (
        SELECT 1 FROM orders.ship_requests WHERE order_id = NEW.order_id AND request_key = NEW.move_key) THEN
        RAISE EXCEPTION 'order % is shipped only as its ship request asked (order_status_history_shipped_as_asked)',
            NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'order_status_history_shipped_as_asked';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER order_status_history_ship_request BEFORE INSERT ON orders.order_status_history
    FOR EACH ROW EXECUTE FUNCTION orders.move_follows_ship_request();
