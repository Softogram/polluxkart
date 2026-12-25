-- What every GST invoice prints about the shop (#154). The first tables of the invoice service.
-- Flyway has already created the schema, and pk_migrator owns it.
GRANT USAGE ON SCHEMA invoice TO pk_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA invoice GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO pk_app;

CREATE TABLE invoice.store_settings (
    -- One shop, so the table holds exactly one row, and this column makes sure.
    id             boolean PRIMARY KEY DEFAULT true CONSTRAINT store_settings_one_row CHECK (id),
    -- Where the shop is registered, by the name of our own list of states. The checkout works out the GST from it, so
    -- it is always there. In these five union territories a sale carries UTGST in place of SGST, which is not built.
    state          text    NOT NULL DEFAULT 'UTTAR_PRADESH'
                   CONSTRAINT store_settings_state_without_utgst CHECK (state NOT IN (
                       'ANDAMAN_AND_NICOBAR_ISLANDS', 'CHANDIGARH', 'DADRA_AND_NAGAR_HAVELI_AND_DAMAN_AND_DIU',
                       'LADAKH', 'LAKSHADWEEP')),
    -- As on the GST certificate, which may differ from the name of the shop.
    legal_name     text    CONSTRAINT store_settings_legal_name_length CHECK (length(legal_name) BETWEEN 1 AND 100),
    gstin          text    CONSTRAINT store_settings_gstin_form
                           CHECK (gstin ~ '^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$'),
    -- The registered address. Its state is the one above.
    address_line1  text    CONSTRAINT store_settings_address_line1_length CHECK (length(address_line1) BETWEEN 1 AND 100),
    address_line2  text    CONSTRAINT store_settings_address_line2_length CHECK (length(address_line2) BETWEEN 1 AND 100),
    city           text    CONSTRAINT store_settings_city_length CHECK (length(city) BETWEEN 1 AND 50),
    pincode        text    CONSTRAINT store_settings_pincode_form CHECK (pincode ~ '^[1-9][0-9]{5}$'),
    -- What every invoice number begins with, such as PK in PK/26-27/000123. A number has at most 16 signs.
    invoice_prefix text    CONSTRAINT store_settings_invoice_prefix_form CHECK (invoice_prefix ~ '^[A-Z0-9]{1,3}$'),
    -- Counts the changes, so that two admins cannot overwrite each other without noticing.
    version        bigint  NOT NULL DEFAULT 0,
    -- An admin types them in together. So nothing ever meets a shop with a name and no GSTIN.
    CONSTRAINT store_settings_all_or_none
        CHECK (num_nonnulls(legal_name, gstin, address_line1, city, pincode, invoice_prefix) IN (0, 6)),
    CONSTRAINT store_settings_address_line2_not_alone CHECK (address_line2 IS NULL OR address_line1 IS NOT NULL)
);
-- A new shop knows only its state, so that the checkout works before an admin has typed anything in.
INSERT INTO invoice.store_settings DEFAULT VALUES;

-- The picture of the signature that every invoice carries. Whoever has it could sign as the shop, so it is not in the
-- store for pictures, which everybody can read, but here, and no query that reads the settings brings it along.
CREATE TABLE invoice.store_signature (
    id      boolean PRIMARY KEY DEFAULT true CONSTRAINT store_signature_one_row CHECK (id),
    -- A JPEG that our own code painted.
    picture bytea   CONSTRAINT store_signature_picture_size CHECK (octet_length(picture) BETWEEN 1 AND 524288),
    -- Names the picture in the history of changes without showing it.
    sha256  text    CONSTRAINT store_signature_sha256_form CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    version bigint  NOT NULL DEFAULT 0,
    CONSTRAINT store_signature_both_or_none CHECK ((picture IS NULL) = (sha256 IS NULL))
);
INSERT INTO invoice.store_signature DEFAULT VALUES;

-- The shop reads and changes the one row of each. It never adds a second one, and never takes the first away.
REVOKE INSERT, DELETE ON invoice.store_settings, invoice.store_signature FROM pk_app;
