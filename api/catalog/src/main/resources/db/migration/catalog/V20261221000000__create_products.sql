-- A product is what a shopper reads about, such as "Galaxy A56". Its versions, the SKUs, are what they buy,
-- such as the black one with 128 GB. Each of those has its own price.

CREATE TABLE catalog.products (
    id                uuid        PRIMARY KEY DEFAULT uuidv7(),
    -- The last part of its web address. Other websites link to it, so it stays when the name changes.
    slug              text        NOT NULL
                      CONSTRAINT products_slug_uq UNIQUE
                      CONSTRAINT products_slug_form CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    category_id       uuid        NOT NULL CONSTRAINT products_category_fk REFERENCES catalog.categories (id),
    brand_id          uuid        NOT NULL CONSTRAINT products_brand_fk REFERENCES catalog.brands (id),
    name              text        NOT NULL
                      CONSTRAINT products_name_length CHECK (char_length(name) BETWEEN 1 AND 120),
    model_number      text
                      CONSTRAINT products_model_number_length CHECK (char_length(model_number) BETWEEN 1 AND 60),
    -- As it was typed. Only the website knows what its signs mean.
    description       text
                      CONSTRAINT products_description_length CHECK (char_length(description) BETWEEN 1 AND 10000),
    warranty_months   integer     CONSTRAINT products_warranty_range CHECK (warranty_months BETWEEN 1 AND 240),
    hsn_code          text        CONSTRAINT products_hsn_code_form CHECK (hsn_code ~ '^([0-9]{2}){2,4}$'),
    -- In hundredths of a percent, so 1800 is 18%.
    gst_rate_bps      integer     CONSTRAINT products_gst_rate_range CHECK (gst_rate_bps BETWEEN 0 AND 4000),
    -- Two letters of ISO 3166, such as IN. Shoppers can filter by it, which the law wants for imported goods.
    country_of_origin text        CONSTRAINT products_country_form CHECK (country_of_origin ~ '^[A-Z]{2}$'),
    -- Name and address of the manufacturer, or of the importer.
    maker             text
                      CONSTRAINT products_maker_length CHECK (char_length(maker) BETWEEN 1 AND 300),
    status            text        NOT NULL DEFAULT 'DRAFT'
                      CONSTRAINT products_status_known CHECK (status IN ('DRAFT', 'PUBLISHED', 'ARCHIVED')),
    -- Goes up with each change, so that two admins cannot overwrite each other without noticing.
    version           bigint      NOT NULL DEFAULT 0,
    created_at        timestamptz NOT NULL,
    -- When shoppers saw it for the first time. From then on an order may name it, so it is never deleted.
    published_at      timestamptz
                      CONSTRAINT products_published_once CHECK (status = 'DRAFT' OR published_at IS NOT NULL),

    -- The law asks for these on the page of a product, and the invoice needs them.
    CONSTRAINT products_published_is_complete CHECK (
        status <> 'PUBLISHED'
        OR (hsn_code IS NOT NULL AND gst_rate_bps IS NOT NULL
            AND country_of_origin IS NOT NULL AND maker IS NOT NULL)
    )
);
-- The web address alone does not keep a product from getting the name of another one of its brand later.
CREATE UNIQUE INDEX products_name_uq ON catalog.products (brand_id, lower(name));
CREATE INDEX products_category_idx ON catalog.products (category_id);

CREATE TABLE catalog.skus (
    id           uuid    PRIMARY KEY DEFAULT uuidv7(),
    product_id   uuid    NOT NULL CONSTRAINT skus_product_fk REFERENCES catalog.products (id) ON DELETE CASCADE,
    -- The number of the article, as it stands on our own lists and labels.
    code         text    NOT NULL
                 CONSTRAINT skus_code_uq UNIQUE
                 CONSTRAINT skus_code_form CHECK (code ~ '^[A-Z0-9]+([-_./][A-Z0-9]+)*$')
                 CONSTRAINT skus_code_length CHECK (char_length(code) <= 40),
    mrp_paise    bigint  NOT NULL,
    price_paise  bigint  NOT NULL,
    -- With the packaging. The courier asks for it.
    weight_grams integer CONSTRAINT skus_weight_range CHECK (weight_grams BETWEEN 1 AND 100000),
    -- False for a version that is not sold any more. An old order may still name it.
    is_active    boolean NOT NULL,
    position     integer NOT NULL,
    -- Nobody may sell above the MRP, the highest price that the law allows.
    CONSTRAINT skus_price_range CHECK (price_paise > 0 AND price_paise <= mrp_paise),
    CONSTRAINT skus_position_uq UNIQUE (product_id, position)
);

-- What makes a SKU different from the others of its product, such as the colour.
CREATE TABLE catalog.sku_options (
    sku_id   uuid NOT NULL REFERENCES catalog.skus (id) ON DELETE CASCADE,
    field_id uuid NOT NULL CONSTRAINT sku_options_field_fk REFERENCES catalog.spec_fields (id),
    value    text NOT NULL,
    PRIMARY KEY (sku_id, field_id)
);
CREATE INDEX sku_options_field_idx ON catalog.sku_options (field_id, value);

-- What is known about a product. Exactly one of the three columns holds the value, as the kind of the field asks.
CREATE TABLE catalog.product_specs (
    product_id uuid    NOT NULL REFERENCES catalog.products (id) ON DELETE CASCADE,
    field_id   uuid    NOT NULL CONSTRAINT product_specs_field_fk REFERENCES catalog.spec_fields (id),
    text       text    CONSTRAINT product_specs_text_length CHECK (char_length(text) BETWEEN 1 AND 200),
    number     numeric(12, 3),
    yes_no     boolean,
    PRIMARY KEY (product_id, field_id),
    CONSTRAINT product_specs_one_value CHECK (num_nonnulls(text, number, yes_no) = 1)
);
CREATE INDEX product_specs_field_idx ON catalog.product_specs (field_id);
