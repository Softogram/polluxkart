-- The wishlist (#129): the products that a signed-in shopper saved for later. A guest has none.
--
-- A wish is a whole product, not one version, because a shopper who saves a phone has often not chosen its colour
-- yet. It holds no price: the page always shows today's from catalog.

-- One row for each account that has a wishlist. Every change of the wishlist holds this row first, so two adds at the
-- same moment wait for each other, and a wishlist can never hold more than 100 products. No foreign key to identity,
-- which is another service.
CREATE TABLE cart.wishlists (
    user_id    uuid        PRIMARY KEY,
    created_at timestamptz NOT NULL
);

CREATE TABLE cart.wishlist_items (
    user_id    uuid        NOT NULL
                           CONSTRAINT wishlist_items_wishlist_fk REFERENCES cart.wishlists (user_id) ON DELETE CASCADE,
    -- The id of the product in catalog. No foreign key, because catalog is another service. A product that was ever
    -- on sale is never deleted, and only such a product can be wished for.
    product_id uuid        NOT NULL,
    -- The newest wish stands first.
    added_at   timestamptz NOT NULL,
    -- A product stands once in a wishlist, however often it is added.
    CONSTRAINT wishlist_items_pk PRIMARY KEY (user_id, product_id)
);
-- A wish is added or taken out, and nothing of it ever changes. The row of cart.wishlists keeps the right, because
-- PostgreSQL lets only who may change a row hold it with FOR UPDATE.
REVOKE UPDATE ON cart.wishlist_items FROM pk_app;
