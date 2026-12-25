-- A parcel that reached its shopper (#150): the order's move to DELIVERED is saved first, and a listener of it marks
-- the parcel delivered at the move's moment. A parcel changes once, from on its way to delivered, and nothing else of
-- it ever changes. Back to the shop (#152) adds its own change.

ALTER TABLE shipping.shipments DROP CONSTRAINT shipments_status_known;
ALTER TABLE shipping.shipments
    ADD CONSTRAINT shipments_status_known CHECK (status IN ('IN_TRANSIT', 'DELIVERED')),
    ADD COLUMN delivered_at timestamptz,
    ADD CONSTRAINT shipments_delivered_when CHECK ((status = 'DELIVERED') = (delivered_at IS NOT NULL));

-- The running shop may write these two columns only, and the trigger below allows only the one change.
GRANT UPDATE (status, delivered_at) ON shipping.shipments TO pk_app;

CREATE FUNCTION shipping.shipments_only_move_on() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.status <> 'IN_TRANSIT' OR NEW.status <> 'DELIVERED'
        OR (NEW.id, NEW.order_id, NEW.shipping_key, NEW.courier_id, NEW.tracking_number, NEW.recorded_at)
           IS DISTINCT FROM (OLD.id, OLD.order_id, OLD.shipping_key, OLD.courier_id, OLD.tracking_number, OLD.recorded_at)
    THEN
        RAISE EXCEPTION 'parcel % changes only once, from on its way to delivered (shipments_only_move_on)', OLD.id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'shipments_only_move_on';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER shipments_only_move_on BEFORE UPDATE ON shipping.shipments
    FOR EACH ROW EXECUTE FUNCTION shipping.shipments_only_move_on();
