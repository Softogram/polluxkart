-- Reviews from shoppers who received the product (#160). Flyway has already created the schema, and pk_migrator owns
-- it. No foreign key leaves the schema: orders, products and accounts are other services'.
GRANT USAGE ON SCHEMA review TO pk_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA review GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO pk_app;

-- One line of an order that order marked delivered: this account received this product. Written from OrderDelivered,
-- which may come twice, so each line of an order is here once. A row never changes.
CREATE TABLE review.purchases (
    order_id     uuid        NOT NULL,
    -- The version, as catalog calls it.
    sku_id       uuid        NOT NULL,
    user_id      uuid        NOT NULL,
    product_id   uuid        NOT NULL,
    -- The name of the version as the order shows it, such as "Black, 8 GB". Empty for a product with only one.
    version      text        NOT NULL CONSTRAINT purchases_version_length CHECK (char_length(version) <= 500),
    delivered_at timestamptz NOT NULL,
    CONSTRAINT purchases_pk PRIMARY KEY (order_id, sku_id),
    -- What a review points at, so that it names its writer and its product too.
    CONSTRAINT purchases_of_a_reviewer_uq UNIQUE (order_id, sku_id, user_id, product_id)
);
-- What a shopper received of a product, the newest first, and what an account takes along when it is deleted.
CREATE INDEX purchases_user_product_idx ON review.purchases (user_id, product_id, delivered_at DESC);
REVOKE UPDATE ON review.purchases FROM pk_app;

CREATE TABLE review.reviews (
    id           uuid        PRIMARY KEY DEFAULT uuidv7(),
    user_id      uuid        NOT NULL,
    product_id   uuid        NOT NULL,
    -- The purchase that lets its writer review the product. Without one, no review can be saved.
    order_id     uuid        NOT NULL,
    sku_id       uuid        NOT NULL,
    rating       smallint    NOT NULL CONSTRAINT reviews_rating_range CHECK (rating BETWEEN 1 AND 5),
    title        text        NOT NULL
                             CONSTRAINT reviews_title_form CHECK (char_length(title) BETWEEN 1 AND 100
                                                                  AND strpos(title, E'\n') = 0),
    body         text        NOT NULL CONSTRAINT reviews_body_length CHECK (char_length(body) BETWEEN 1 AND 2000),
    -- The name that others see, as the shopper wrote it.
    shown_as     text        NOT NULL
                             CONSTRAINT reviews_shown_as_form CHECK (char_length(shown_as) BETWEEN 1 AND 40
                                                                     AND strpos(shown_as, E'\n') = 0),
    status       text        NOT NULL DEFAULT 'PENDING'
                             CONSTRAINT reviews_status_ck CHECK (status IN ('PENDING', 'PUBLISHED', 'REJECTED')),
    written_at   timestamptz NOT NULL,
    changed_at   timestamptz NOT NULL,
    -- When an admin published it (#161). Exactly while it is published.
    published_at timestamptz,
    CONSTRAINT reviews_user_product_uq UNIQUE (user_id, product_id),
    CONSTRAINT reviews_changed_after_written CHECK (changed_at >= written_at),
    CONSTRAINT reviews_published_when CHECK ((status = 'PUBLISHED') = (published_at IS NOT NULL)),
    -- A deleted account takes its purchases along, and they take their reviews.
    CONSTRAINT reviews_purchase_fk FOREIGN KEY (order_id, sku_id, user_id, product_id)
        REFERENCES review.purchases (order_id, sku_id, user_id, product_id) ON DELETE CASCADE
);
-- The page of a product: its published reviews, the newest first, and their summary.
CREATE INDEX reviews_published_idx ON review.reviews (product_id, published_at DESC, id DESC)
    WHERE status = 'PUBLISHED';
