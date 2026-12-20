-- Which pictures a product has, and in which order. The pictures themselves belong to the media service.

CREATE TABLE catalog.product_pictures (
    product_id uuid    NOT NULL CONSTRAINT product_pictures_product_fk REFERENCES catalog.products (id) ON DELETE CASCADE,
    -- The first one stands in lists.
    position   integer NOT NULL CONSTRAINT product_pictures_position_range CHECK (position BETWEEN 1 AND 12),
    -- From the media service, so without a foreign key.
    picture_id uuid    NOT NULL,
    -- What is to be seen on it, for somebody who cannot see it.
    alt        text    NOT NULL CONSTRAINT product_pictures_alt_length CHECK (char_length(alt) BETWEEN 1 AND 200),
    -- When it shows only some versions, such as the blue ones. Both are null when it shows all.
    field_id   uuid    CONSTRAINT product_pictures_field_fk REFERENCES catalog.spec_fields (id),
    value      text,
    PRIMARY KEY (product_id, position),
    CONSTRAINT product_pictures_once UNIQUE (product_id, picture_id),
    CONSTRAINT product_pictures_some_versions CHECK ((field_id IS NULL) = (value IS NULL))
);
CREATE INDEX product_pictures_field_idx ON catalog.product_pictures (field_id);
