-- Correcting a mistyped tracking number while the parcel is on its way (#453). An admin's press writes one row under
-- the lock of the order's row, from the number that the page showed to the right one, and the shipping service is
-- then told of it. A row is never changed or deleted, so the history keeps both numbers. The design:
-- docs/design/low-level/issue-453-correct-tracking-number.md.

CREATE TABLE orders.tracking_corrections (
    -- Names the correction's email to the shopper.
    id             uuid        PRIMARY KEY DEFAULT uuidv7(),
    -- The idempotency key of the press that wrote it, so a second press of one window writes nothing more.
    correction_key uuid        NOT NULL CONSTRAINT tracking_corrections_key_once UNIQUE,
    order_id       uuid        NOT NULL REFERENCES orders.orders (id),
    -- The sale's parcel (#149), or the replacement's (#435).
    parcel         text        NOT NULL
                   CONSTRAINT tracking_corrections_parcel_known CHECK (parcel IN ('SALE', 'REPLACEMENT')),
    -- 1 for the parcel's first correction, then 2, and so on.
    position       integer     NOT NULL CONSTRAINT tracking_corrections_position_positive CHECK (position >= 1),
    -- Both as the shipping service tidies a number: 1 to 40 signs, none of them a space at an end, no two in a row.
    from_number    text        NOT NULL
                   CONSTRAINT tracking_corrections_from_number_length CHECK (char_length(from_number) BETWEEN 1 AND 40)
                   CONSTRAINT tracking_corrections_from_number_tidy
                   CHECK (from_number = btrim(from_number) AND from_number !~ '\s\s'),
    to_number      text        NOT NULL
                   CONSTRAINT tracking_corrections_to_number_length CHECK (char_length(to_number) BETWEEN 1 AND 40)
                   CONSTRAINT tracking_corrections_to_number_tidy
                   CHECK (to_number = btrim(to_number) AND to_number !~ '\s\s'),
    corrected_by   uuid        NOT NULL,
    corrected_at   timestamptz NOT NULL,
    CONSTRAINT tracking_corrections_change CHECK (to_number <> from_number),
    CONSTRAINT tracking_corrections_position_once UNIQUE (order_id, parcel, position)
);
REVOKE UPDATE, DELETE ON orders.tracking_corrections FROM pk_app;

-- A correction is written only while its parcel is on its way: the sale's while the order is SHIPPED, the
-- replacement's while it is REPLACEMENT_SHIPPED. The row of the order is shared-locked, so that a move of the order
-- that is under way finishes first, and is read again then. And each correction starts from the number now: the
-- first from the number of the parcel's ship request, each next one from the number that the one before made.
CREATE FUNCTION orders.tracking_correction_of_a_parcel_on_its_way() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    number_now text;
BEGIN
    PERFORM 1 FROM orders.orders
     WHERE id = NEW.order_id
       AND status = CASE NEW.parcel WHEN 'SALE' THEN 'SHIPPED' ELSE 'REPLACEMENT_SHIPPED' END
       FOR SHARE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'the % parcel of order % is not on its way (tracking_corrections_of_parcels_on_their_way)',
                NEW.parcel, NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'tracking_corrections_of_parcels_on_their_way';
    END IF;
    IF NEW.position = 1 AND NEW.parcel = 'SALE' THEN
        SELECT tracking_number INTO number_now FROM orders.ship_requests WHERE order_id = NEW.order_id;
    ELSIF NEW.position = 1 THEN
        SELECT tracking_number INTO number_now FROM orders.replacement_ship_requests WHERE order_id = NEW.order_id;
    ELSE
        SELECT to_number INTO number_now FROM orders.tracking_corrections
         WHERE order_id = NEW.order_id AND parcel = NEW.parcel AND position = NEW.position - 1;
    END IF;
    IF number_now IS DISTINCT FROM NEW.from_number THEN
        RAISE EXCEPTION 'correction % of order % starts from another number than the number now (tracking_corrections_chain)',
                NEW.position, NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'tracking_corrections_chain';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER tracking_corrections_of_parcels_on_their_way BEFORE INSERT ON orders.tracking_corrections
    FOR EACH ROW EXECUTE FUNCTION orders.tracking_correction_of_a_parcel_on_its_way();
