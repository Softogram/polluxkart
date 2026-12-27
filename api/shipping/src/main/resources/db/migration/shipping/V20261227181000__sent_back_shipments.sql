-- A parcel that comes back to the shop undelivered (#152, RTO: return to origin): the order's move to RTO is saved
-- first, and a listener of it marks the parcel come back at the move's moment. A parcel changes once, from on its way
-- to delivered or to come back, and nothing else of it ever changes. A delivered parcel never comes back, and one that
-- came back is never delivered.

ALTER TABLE shipping.shipments DROP CONSTRAINT shipments_status_known;
ALTER TABLE shipping.shipments
    ADD CONSTRAINT shipments_status_known CHECK (status IN ('IN_TRANSIT', 'DELIVERED', 'SENT_BACK')),
    ADD COLUMN sent_back_at timestamptz,
    ADD CONSTRAINT shipments_sent_back_when CHECK ((status = 'SENT_BACK') = (sent_back_at IS NOT NULL));

-- The running shop may write these three columns only, and the trigger below allows only the two changes.
GRANT UPDATE (sent_back_at) ON shipping.shipments TO pk_app;

CREATE OR REPLACE FUNCTION shipping.shipments_only_move_on() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.status <> 'IN_TRANSIT' OR NEW.status NOT IN ('DELIVERED', 'SENT_BACK')
        OR (NEW.id, NEW.order_id, NEW.shipping_key, NEW.courier_id, NEW.tracking_number, NEW.recorded_at)
           IS DISTINCT FROM (OLD.id, OLD.order_id, OLD.shipping_key, OLD.courier_id, OLD.tracking_number, OLD.recorded_at)
    THEN
        RAISE EXCEPTION 'parcel % changes only once, from on its way to delivered or come back (shipments_only_move_on)',
                OLD.id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'shipments_only_move_on';
    END IF;
    RETURN NEW;
END $$;
