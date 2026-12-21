-- What shoppers intend to buy (#125). Flyway has already created the schema, and pk_migrator owns it.
--
-- A cart keeps which versions and how many, and never a price: the page always shows today's price from
-- catalog, so the cart and the order can never disagree about what something costs.
GRANT USAGE ON SCHEMA cart TO pk_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA cart GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO pk_app;

CREATE TABLE cart.carts (
    id         uuid        PRIMARY KEY DEFAULT uuidv7(),
    -- The account whose cart it is, once the shopper has signed in (#126). No foreign key: identity is another
    -- service.
    user_id    uuid        CONSTRAINT carts_user_uq UNIQUE,
    -- The SHA-256 hash of the token in the guest's cookie, never the token itself, so a copy of the database
    -- opens no cart.
    token_hash bytea       CONSTRAINT carts_token_uq UNIQUE
                           CONSTRAINT carts_token_hash_length CHECK (octet_length(token_hash) = 32),
    created_at timestamptz NOT NULL,
    -- A guest cart is kept 30 days after this.
    changed_at timestamptz NOT NULL,
    CONSTRAINT carts_have_an_owner CHECK (user_id IS NOT NULL OR token_hash IS NOT NULL),
    CONSTRAINT carts_changed_after_created CHECK (changed_at >= created_at)
);
-- For the job that deletes the guest carts that nobody changed for 30 days.
CREATE INDEX carts_guest_changed_idx ON cart.carts (changed_at) WHERE user_id IS NULL;

CREATE TABLE cart.cart_items (
    cart_id  uuid        NOT NULL CONSTRAINT cart_items_cart_fk REFERENCES cart.carts (id) ON DELETE CASCADE,
    -- The id of the version in catalog. No foreign key, because catalog is another service.
    sku_id   uuid        NOT NULL,
    quantity integer     NOT NULL CONSTRAINT cart_items_quantity_range CHECK (quantity BETWEEN 1 AND 10),
    -- The newest line stands first.
    added_at timestamptz NOT NULL,
    -- A version is one line, so adding it again raises its quantity.
    CONSTRAINT cart_items_pk PRIMARY KEY (cart_id, sku_id)
);
