-- How many of each version of a product the shop has, and every change to that number (#119).
-- Flyway has already created the schema, and pk_migrator owns it.
--
-- The one rule: a stock number changes only by a movement. The shop adds a movement, and the database
-- itself applies it to the stock row, in the same statement. The shop may read the stock rows and has no
-- right to change them, and it may never change or delete a movement. So the numbers always equal the
-- sum of the movements, whatever the code does.
GRANT USAGE ON SCHEMA inventory TO pk_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA inventory GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO pk_app;

CREATE TABLE inventory.stock (
    -- The id of the version in catalog. No foreign key, because catalog is another service.
    sku_id   uuid    PRIMARY KEY,
    -- Units in the shop.
    on_hand  integer NOT NULL CONSTRAINT stock_on_hand_not_negative CHECK (on_hand >= 0),
    -- Units of those that are held for orders that have not left yet.
    reserved integer NOT NULL DEFAULT 0 CONSTRAINT stock_reserved_not_negative CHECK (reserved >= 0),
    -- Counts the changes.
    version  bigint  NOT NULL DEFAULT 0,
    CONSTRAINT stock_reserved_within_on_hand CHECK (reserved <= on_hand)
);

CREATE TABLE inventory.stock_movements (
    -- Both are set by the database once it holds the stock row, see apply_stock_movement. So the ids of
    -- one version grow in the order in which its movements happened, and a page of the history never
    -- misses one that came while somebody was reading.
    id               uuid        PRIMARY KEY DEFAULT uuidv7(),
    created_at       timestamptz NOT NULL DEFAULT clock_timestamp(),
    sku_id           uuid        NOT NULL,
    reason           text        NOT NULL CONSTRAINT stock_movements_reason_known
                     CHECK (reason IN ('RECEIPT', 'ADJUSTMENT', 'RESERVE', 'RELEASE', 'SALE', 'RETURN', 'RTO')),
    delta_on_hand    integer     NOT NULL,
    delta_reserved   integer     NOT NULL DEFAULT 0,
    -- The numbers right after it, filled in by the database.
    on_hand_after    integer     NOT NULL,
    reserved_after   integer     NOT NULL,
    -- Why an admin adjusted the number.
    cause            text        CONSTRAINT stock_movements_cause_known
                     CHECK (cause IN ('DAMAGED', 'LOST', 'COUNT_CORRECTION', 'OTHER')),
    -- The admin who did it. Empty for what the shop did by itself, such as holding units for an order.
    actor_id         uuid,
    order_id         uuid,
    note             text        CONSTRAINT stock_movements_note_length
                     CHECK (char_length(note) BETWEEN 1 AND 500),
    -- Made by the admin's form, so that sending it twice counts once.
    idempotency_key  uuid        CONSTRAINT stock_movements_idempotency_key_uq UNIQUE,
    CONSTRAINT stock_movements_changes_something CHECK (delta_on_hand <> 0 OR delta_reserved <> 0),
    -- What each reason may change, as in the table of docs/design/high-level/data-model.md.
    CONSTRAINT stock_movements_shape CHECK (CASE reason
        WHEN 'RECEIPT'    THEN delta_on_hand > 0 AND delta_reserved = 0
        WHEN 'ADJUSTMENT' THEN delta_on_hand <> 0 AND delta_reserved = 0
        WHEN 'RESERVE'    THEN delta_on_hand = 0 AND delta_reserved > 0
        WHEN 'RELEASE'    THEN delta_on_hand = 0 AND delta_reserved < 0
        WHEN 'SALE'       THEN delta_on_hand < 0 AND delta_reserved = delta_on_hand
        ELSE                   delta_on_hand > 0 AND delta_reserved = 0
    END),
    -- An admin's change says who made it, and is made only once. What the shop does belongs to an order.
    CONSTRAINT stock_movements_by_whom CHECK (CASE
        WHEN reason IN ('RECEIPT', 'ADJUSTMENT') THEN actor_id IS NOT NULL AND idempotency_key IS NOT NULL
                                                      AND order_id IS NULL
        ELSE order_id IS NOT NULL
    END),
    -- Only an adjustment has a cause, damage or loss only take units away, and "other" says what.
    CONSTRAINT stock_movements_cause_fits CHECK (CASE
        WHEN reason <> 'ADJUSTMENT' THEN cause IS NULL
        WHEN cause IN ('DAMAGED', 'LOST') THEN delta_on_hand < 0
        WHEN cause = 'OTHER' THEN note IS NOT NULL
        ELSE cause IS NOT NULL
    END)
);
-- The history of one version, newest first.
CREATE INDEX stock_movements_sku ON inventory.stock_movements (sku_id, id DESC);

-- The shop may read the numbers, and change them only by adding a movement.
REVOKE INSERT, UPDATE, DELETE ON inventory.stock FROM pk_app;
-- Nobody rewrites the history with the shop's rights.
REVOKE UPDATE, DELETE ON inventory.stock_movements FROM pk_app;

-- Applies a movement to its stock row before the movement is saved. It runs with the rights of
-- pk_migrator, which owns the tables, because the shop has no right to change a stock row itself.
-- When a number would break a rule of inventory.stock, the database refuses the movement and the change.
-- Never add a movement with ON CONFLICT DO NOTHING: this runs before PostgreSQL looks for the conflict,
-- and would count a movement that is then not saved.
CREATE FUNCTION inventory.apply_stock_movement() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog AS $$
BEGIN
    UPDATE inventory.stock
       SET on_hand = on_hand + NEW.delta_on_hand,
           reserved = reserved + NEW.delta_reserved,
           version = version + 1
     WHERE sku_id = NEW.sku_id
    RETURNING on_hand, reserved INTO NEW.on_hand_after, NEW.reserved_after;
    IF NOT FOUND THEN
        -- The first movement of a version. Another one may begin at the same moment.
        INSERT INTO inventory.stock (sku_id, on_hand, reserved) VALUES (NEW.sku_id, 0, 0)
            ON CONFLICT (sku_id) DO NOTHING;
        UPDATE inventory.stock
           SET on_hand = on_hand + NEW.delta_on_hand,
               reserved = reserved + NEW.delta_reserved,
               version = version + 1
         WHERE sku_id = NEW.sku_id
        RETURNING on_hand, reserved INTO NEW.on_hand_after, NEW.reserved_after;
    END IF;
    -- Now that this transaction holds the row, so that a later movement always gets a later id.
    NEW.id := uuidv7();
    NEW.created_at := clock_timestamp();
    RETURN NEW;
END
$$;
REVOKE ALL ON FUNCTION inventory.apply_stock_movement() FROM PUBLIC;

CREATE TRIGGER stock_movements_apply BEFORE INSERT ON inventory.stock_movements
    FOR EACH ROW EXECUTE FUNCTION inventory.apply_stock_movement();
