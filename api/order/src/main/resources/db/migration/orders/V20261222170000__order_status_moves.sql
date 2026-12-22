-- The states of an order (#146): the status of an order changes only by a new row of its history, which this
-- database applies itself, and only along the table of moves. The table that decides lives in Transitions in the
-- order service; orders.status_moves is its copy here, and a test keeps the two the same.

-- Every move that the shop allows: from, to, and who may make it. A row whose note is required needs a few words of
-- why, because the shopper is told the reason. Only a migration changes this table.
CREATE TABLE orders.status_moves (
    from_status   text    NOT NULL CONSTRAINT status_moves_from_known CHECK (from_status IN (
                              'PENDING_PAYMENT', 'CONFIRMED', 'PACKED', 'SHIPPED', 'DELIVERED', 'RTO',
                              'RETURN_REQUESTED', 'RETURNED', 'CANCELLED')),
    to_status     text    NOT NULL CONSTRAINT status_moves_to_known CHECK (to_status IN (
                              'PENDING_PAYMENT', 'CONFIRMED', 'PACKED', 'SHIPPED', 'DELIVERED', 'RTO',
                              'RETURN_REQUESTED', 'RETURNED', 'CANCELLED')),
    actor         text    NOT NULL CONSTRAINT status_moves_actor_known CHECK (actor IN ('SHOPPER', 'ADMIN', 'SYSTEM')),
    note_required boolean NOT NULL,
    PRIMARY KEY (from_status, to_status, actor),
    CONSTRAINT status_moves_change_something CHECK (from_status <> to_status)
);
REVOKE INSERT, UPDATE, DELETE ON orders.status_moves FROM pk_app;

INSERT INTO orders.status_moves (from_status, to_status, actor, note_required) VALUES
    ('PENDING_PAYMENT', 'CONFIRMED', 'SYSTEM', false),
    ('PENDING_PAYMENT', 'CANCELLED', 'SYSTEM', false),
    ('PENDING_PAYMENT', 'CANCELLED', 'SHOPPER', false),
    ('CONFIRMED', 'PACKED', 'ADMIN', false),
    ('CONFIRMED', 'CANCELLED', 'SHOPPER', false),
    ('CONFIRMED', 'CANCELLED', 'ADMIN', true),
    ('PACKED', 'SHIPPED', 'ADMIN', false),
    ('PACKED', 'CANCELLED', 'ADMIN', true),
    ('SHIPPED', 'DELIVERED', 'ADMIN', false),
    ('SHIPPED', 'RTO', 'ADMIN', false),
    ('DELIVERED', 'RETURN_REQUESTED', 'SHOPPER', false),
    ('RETURN_REQUESTED', 'RETURNED', 'ADMIN', false),
    ('RETURN_REQUESTED', 'DELIVERED', 'ADMIN', true);

-- A move says why, in the words of the shopper or the admin, and carries the key that makes a repeat of it count
-- once. The first row of an order, written when it is placed (#133), has neither.
ALTER TABLE orders.order_status_history
    ADD COLUMN note     text CONSTRAINT order_status_history_note_form
                             CHECK (note IS NULL OR char_length(note) BETWEEN 1 AND 500),
    ADD COLUMN move_key uuid,
    ADD CONSTRAINT order_status_history_key_given CHECK ((from_status IS NULL) = (move_key IS NULL)),
    ADD CONSTRAINT order_status_history_key_once UNIQUE (order_id, move_key),
    ADD CONSTRAINT order_status_history_first_move CHECK (
        from_status IS NOT NULL OR (to_status IN ('PENDING_PAYMENT', 'CONFIRMED') AND actor = 'SHOPPER'));
-- An order starts once.
CREATE UNIQUE INDEX order_status_history_starts_once ON orders.order_status_history (order_id)
    WHERE from_status IS NULL;

-- A new order starts as it is placed: waiting for its payment online, or confirmed for cash on delivery, before any
-- move. Checked after the row's own checks, so that a status that nobody knows is still refused by its name.
CREATE FUNCTION orders.order_starts_placed() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.version <> 0 OR NOT (
        (NEW.status = 'PENDING_PAYMENT' AND NEW.payment_status = 'AWAITING')
        OR (NEW.status = 'CONFIRMED' AND NEW.payment_status = 'COD_PENDING')) THEN
        RAISE EXCEPTION 'order % does not start as an order is placed (orders_start_placed)', NEW.id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'orders_start_placed';
    END IF;
    RETURN NULL;
END
$$;
CREATE TRIGGER orders_start_placed AFTER INSERT ON orders.orders
    FOR EACH ROW EXECUTE FUNCTION orders.order_starts_placed();

-- And its history starts with it: by the end of the transaction that placed it, it has its first row.
CREATE FUNCTION orders.order_starts_in_history() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM orders.order_status_history WHERE order_id = NEW.id AND from_status IS NULL) THEN
        RAISE EXCEPTION 'order % has no first row in its history (orders_start_in_history)', NEW.id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'orders_start_in_history';
    END IF;
    RETURN NULL;
END
$$;
CREATE CONSTRAINT TRIGGER orders_start_in_history AFTER INSERT ON orders.orders
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION orders.order_starts_in_history();

-- The shop changes the status of an order only by adding a row of its history. It keeps the right to change the
-- payment status, which the payments will use (E13), and which also lets it lock the row of an order.
REVOKE UPDATE (status, version) ON orders.orders FROM pk_app;

-- Applies a new row of the history to its order before the row is saved. It runs with the rights of pk_migrator,
-- which owns the tables, because the shop has no right to change a status itself. The status changes only from
-- the row's from_status, so a row that names any other status than the order's own is refused, and the history
-- always says what the order really was before.
CREATE FUNCTION orders.apply_status_move() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog AS $$
DECLARE
    needs_note boolean;
BEGIN
    IF NEW.from_status IS NULL THEN
        -- The first row, written with the order: it names the status that the order was placed with.
        IF NOT EXISTS (
            SELECT 1 FROM orders.orders WHERE id = NEW.order_id AND status = NEW.to_status AND version = 0) THEN
            RAISE EXCEPTION 'order % does not start as % (order_status_history_starts_with_the_order)',
                NEW.order_id, NEW.to_status
                USING ERRCODE = 'check_violation', CONSTRAINT = 'order_status_history_starts_with_the_order';
        END IF;
        RETURN NEW;
    END IF;
    SELECT note_required INTO needs_note FROM orders.status_moves
     WHERE from_status = NEW.from_status AND to_status = NEW.to_status AND actor = NEW.actor;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'an order does not move from % to % by % (order_status_history_move_allowed)',
            NEW.from_status, NEW.to_status, NEW.actor
            USING ERRCODE = 'check_violation', CONSTRAINT = 'order_status_history_move_allowed';
    END IF;
    IF needs_note AND NEW.note IS NULL THEN
        RAISE EXCEPTION 'a move from % to % by % says why (order_status_history_note_given)',
            NEW.from_status, NEW.to_status, NEW.actor
            USING ERRCODE = 'check_violation', CONSTRAINT = 'order_status_history_note_given';
    END IF;
    UPDATE orders.orders SET status = NEW.to_status, version = version + 1
     WHERE id = NEW.order_id AND status = NEW.from_status;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'order % is not % (order_status_history_from_holds)', NEW.order_id, NEW.from_status
            USING ERRCODE = 'check_violation', CONSTRAINT = 'order_status_history_from_holds';
    END IF;
    RETURN NEW;
END
$$;
REVOKE ALL ON FUNCTION orders.apply_status_move() FROM PUBLIC;

CREATE TRIGGER order_status_history_applies BEFORE INSERT ON orders.order_status_history
    FOR EACH ROW EXECUTE FUNCTION orders.apply_status_move();
