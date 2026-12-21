-- The couriers that the shop books, and where shoppers follow a parcel (#148).
-- Flyway has already created the schema, and pk_migrator owns it.
GRANT USAGE ON SCHEMA shipping TO pk_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA shipping GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO pk_app;

CREATE TABLE shipping.couriers (
    id            uuid   PRIMARY KEY DEFAULT uuidv7(),
    -- Shoppers read it next to their tracking number.
    name          text   NOT NULL
                  CONSTRAINT couriers_name_length CHECK (char_length(name) BETWEEN 1 AND 60),
    -- The courier's tracking page for one parcel, with {number} where its tracking number goes. Empty for a
    -- courier without one. The shop makes every link from it, so the rules of TrackingPage stand here too:
    -- https only, plain printable signs, {number} once and after the end of the name of the website, no other
    -- curly bracket, and no user name before an @ that would hide which website it is.
    tracking_page text
                  CONSTRAINT couriers_tracking_page_length CHECK (char_length(tracking_page) <= 500)
                  CONSTRAINT couriers_tracking_page_printable CHECK (tracking_page ~ '^[!-~]+$')
                  CONSTRAINT couriers_tracking_page_form
                  CHECK (tracking_page ~ '^https://[^/?#{}@]+[/?#][^{}]*\{number\}[^{}]*$'),
    -- A hidden courier is not offered for new parcels. Those that it carried keep their links.
    status        text   NOT NULL DEFAULT 'OFFERED'
                  CONSTRAINT couriers_status_known CHECK (status IN ('OFFERED', 'HIDDEN')),
    -- Counts the changes of the name and the tracking page, so that an admin cannot undo what another one
    -- saved a moment before.
    version       bigint NOT NULL DEFAULT 0
);
-- One courier must not stand in the list twice in other letters.
CREATE UNIQUE INDEX couriers_name_uq ON shipping.couriers (lower(name));

-- A parcel names its courier by id, from the shipments of #149 and from a log of years ago. So a courier stays,
-- also after a mistake in our code: it is hidden, never deleted.
REVOKE DELETE ON shipping.couriers FROM pk_app;
