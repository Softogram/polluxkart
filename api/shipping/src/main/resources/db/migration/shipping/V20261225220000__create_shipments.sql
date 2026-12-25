-- The parcels that leave the shop (#149): one row for each order's parcel, with its courier and tracking number.
-- The link to follow it is made from the courier's tracking page whenever it is shown, so it is not kept here.

CREATE TABLE shipping.shipments (
    id              uuid        PRIMARY KEY DEFAULT uuidv7(),
    -- The order, in the order service's schema, which no foreign key may reach.
    order_id        uuid        NOT NULL,
    -- The same for every repeat of one shipping, so that a repeat records nothing more.
    shipping_key    uuid        NOT NULL CONSTRAINT shipments_key_once UNIQUE,
    courier_id      uuid        NOT NULL REFERENCES shipping.couriers (id),
    -- As a form tidies it: 1 to 40 signs, none of them a space at an end, and no two spaces in a row.
    tracking_number text        NOT NULL
                    CONSTRAINT shipments_tracking_number_length CHECK (char_length(tracking_number) BETWEEN 1 AND 40)
                    CONSTRAINT shipments_tracking_number_tidy
                    CHECK (tracking_number = btrim(tracking_number) AND tracking_number !~ '\s\s'),
    -- On its way. Delivered (#150) and back to the shop (#152) join this list with their tickets.
    status          text        NOT NULL DEFAULT 'IN_TRANSIT'
                    CONSTRAINT shipments_status_known CHECK (status IN ('IN_TRANSIT')),
    recorded_at     timestamptz NOT NULL
);
-- One parcel on its way for each order. One that came back (#152) no longer counts.
CREATE UNIQUE INDEX shipments_one_active_for_an_order ON shipping.shipments (order_id) WHERE status = 'IN_TRANSIT';

-- A parcel that left stays as it was recorded: nobody changes or deletes it from the running shop.
REVOKE UPDATE, DELETE ON shipping.shipments FROM pk_app;
