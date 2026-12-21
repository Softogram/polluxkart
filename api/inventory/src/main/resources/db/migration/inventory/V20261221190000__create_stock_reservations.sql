-- Units that the shop holds for orders, so that two shoppers never get the same last unit (#123).
--
-- A reservation is one row with a line for each version. Reserving it adds a RESERVE movement for each line
-- (see V20261221040000__create_stock.sql), so the stock number itself changes only by movements, as before.
-- A reservation moves one way only: from ACTIVE to COMMITTED or RELEASED, and from COMMITTED to RELEASED or
-- CONSUMED. The database refuses any other move, so a later mistake in the code cannot hold a unit twice.

CREATE TABLE inventory.stock_reservations (
    id               uuid        PRIMARY KEY DEFAULT uuidv7(),
    -- Made by the caller for one attempt, so that the same request sent again holds nothing twice.
    idempotency_key  uuid        NOT NULL CONSTRAINT stock_reservations_idempotency_key_uq UNIQUE,
    -- The id of the order in the order service. No foreign key, because order is another service.
    order_id         uuid        NOT NULL,
    status           text        NOT NULL CONSTRAINT stock_reservations_status_known
                     CHECK (status IN ('ACTIVE', 'COMMITTED', 'RELEASED', 'CONSUMED')),
    hold_minutes     integer     NOT NULL CONSTRAINT stock_reservations_hold_minutes
                     CHECK (hold_minutes BETWEEN 1 AND 60),
    -- Both from the shop's clock: when it was made, and when it stops being active.
    created_at       timestamptz NOT NULL,
    held_until       timestamptz NOT NULL,
    CONSTRAINT stock_reservations_held_after_made CHECK (held_until > created_at)
);

-- An order holds stock with one reservation at a time. A released one no longer counts, so that an order
-- whose payment came late can hold stock again.
CREATE UNIQUE INDEX stock_reservations_one_per_order ON inventory.stock_reservations (order_id)
    WHERE status <> 'RELEASED';

CREATE TABLE inventory.stock_reservation_lines (
    reservation_id   uuid        NOT NULL REFERENCES inventory.stock_reservations (id),
    sku_id           uuid        NOT NULL,
    quantity         integer     NOT NULL CONSTRAINT stock_reservation_lines_quantity
                     CHECK (quantity BETWEEN 1 AND 10000),
    PRIMARY KEY (reservation_id, sku_id)
);

-- The shop may add reservations and their lines, and change only the status of a reservation. It never
-- deletes either, and a line never changes.
REVOKE UPDATE, DELETE ON inventory.stock_reservations FROM pk_app;
GRANT UPDATE (status) ON inventory.stock_reservations TO pk_app;
REVOKE UPDATE, DELETE ON inventory.stock_reservation_lines FROM pk_app;

-- A reservation begins ACTIVE, and its status moves only along the one way. A change to the same status is
-- refused too: the code moves a status only when it changes.
CREATE FUNCTION inventory.stock_reservations_one_way() RETURNS trigger
    LANGUAGE plpgsql SET search_path = pg_catalog AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.status <> 'ACTIVE' THEN
            RAISE EXCEPTION 'a reservation begins ACTIVE, not %', NEW.status
                USING ERRCODE = 'check_violation', CONSTRAINT = 'stock_reservations_one_way';
        END IF;
    ELSIF NOT ((OLD.status = 'ACTIVE' AND NEW.status IN ('COMMITTED', 'RELEASED'))
            OR (OLD.status = 'COMMITTED' AND NEW.status IN ('RELEASED', 'CONSUMED'))) THEN
        RAISE EXCEPTION 'a reservation cannot move from % to %', OLD.status, NEW.status
            USING ERRCODE = 'check_violation', CONSTRAINT = 'stock_reservations_one_way';
    END IF;
    RETURN NEW;
END
$$;
REVOKE ALL ON FUNCTION inventory.stock_reservations_one_way() FROM PUBLIC;

CREATE TRIGGER stock_reservations_one_way BEFORE INSERT OR UPDATE ON inventory.stock_reservations
    FOR EACH ROW EXECUTE FUNCTION inventory.stock_reservations_one_way();
