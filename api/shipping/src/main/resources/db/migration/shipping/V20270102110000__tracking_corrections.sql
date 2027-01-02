-- The corrections of parcels' tracking numbers (#453), as the order service decided them under the order's lock. The
-- parcel's own row keeps the number that it left with, so a repeat of its shipping still finds the same parcel, and
-- the parcel is shown with the number of its last correction. A row is never changed or deleted. The design:
-- docs/design/low-level/issue-453-correct-tracking-number.md.

CREATE TABLE shipping.tracking_corrections (
    -- The key of the order's correction, so that a repeat adds nothing more.
    correction_key uuid        PRIMARY KEY,
    shipment_id    uuid        NOT NULL REFERENCES shipping.shipments (id),
    -- 1 for the parcel's first correction, then 2, and so on.
    position       integer     NOT NULL CONSTRAINT tracking_corrections_position_positive CHECK (position >= 1),
    -- Both as a form tidies a number, as the parcel's own.
    from_number    text        NOT NULL
                   CONSTRAINT tracking_corrections_from_number_length CHECK (char_length(from_number) BETWEEN 1 AND 40)
                   CONSTRAINT tracking_corrections_from_number_tidy
                   CHECK (from_number = btrim(from_number) AND from_number !~ '\s\s'),
    to_number      text        NOT NULL
                   CONSTRAINT tracking_corrections_to_number_length CHECK (char_length(to_number) BETWEEN 1 AND 40)
                   CONSTRAINT tracking_corrections_to_number_tidy
                   CHECK (to_number = btrim(to_number) AND to_number !~ '\s\s'),
    corrected_at   timestamptz NOT NULL,
    CONSTRAINT tracking_corrections_change CHECK (to_number <> from_number),
    CONSTRAINT tracking_corrections_position_once UNIQUE (shipment_id, position)
);
REVOKE UPDATE, DELETE ON shipping.tracking_corrections FROM pk_app;

-- Each correction starts from the number now: the first from the parcel's own number, each next one from the number
-- that the one before made. The shipping service takes a correction of a parcel delivered since, because the order
-- decided it while the parcel was on its way.
CREATE FUNCTION shipping.tracking_correction_from_the_number_now() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    number_now text;
BEGIN
    IF NEW.position = 1 THEN
        SELECT tracking_number INTO number_now FROM shipping.shipments WHERE id = NEW.shipment_id;
    ELSE
        SELECT to_number INTO number_now FROM shipping.tracking_corrections
         WHERE shipment_id = NEW.shipment_id AND position = NEW.position - 1;
    END IF;
    IF number_now IS DISTINCT FROM NEW.from_number THEN
        RAISE EXCEPTION 'correction % of parcel % starts from another number than the number now (tracking_corrections_chain)',
                NEW.position, NEW.shipment_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'tracking_corrections_chain';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER tracking_corrections_chain BEFORE INSERT ON shipping.tracking_corrections
    FOR EACH ROW EXECUTE FUNCTION shipping.tracking_correction_from_the_number_now();
