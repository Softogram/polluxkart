-- What the shop sells. This first part holds the categories, and what is known about the products in each.

GRANT USAGE ON SCHEMA catalog TO pk_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA catalog GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO pk_app;

CREATE TABLE catalog.categories (
    id            uuid    PRIMARY KEY DEFAULT uuidv7(),
    parent_id     uuid,
    -- The last part of its web address. Other websites link to it, so it stays when the name changes.
    slug          text    NOT NULL
                  CONSTRAINT categories_slug_uq UNIQUE
                  CONSTRAINT categories_slug_form CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    name          text    NOT NULL
                  CONSTRAINT categories_name_length CHECK (char_length(name) BETWEEN 1 AND 60),
    -- What a new product begins with. An HSN code is the number that GST has for a kind of product.
    hsn_code      text    CONSTRAINT categories_hsn_code_form CHECK (hsn_code ~ '^([0-9]{2}){2,4}$'),
    -- In hundredths of a percent, so 1800 is 18%.
    gst_rate_bps  integer CONSTRAINT categories_gst_rate_range CHECK (gst_rate_bps BETWEEN 0 AND 4000),
    -- Counts the changes, so that an admin cannot undo what another one saved a moment before.
    version       bigint  NOT NULL DEFAULT 0,

    -- A category can stand inside another one, but not deeper. These two columns let the database check it:
    -- whoever has a parent points to a row that has none.
    is_top        boolean GENERATED ALWAYS AS (parent_id IS NULL) STORED,
    parent_is_top boolean GENERATED ALWAYS AS (CASE WHEN parent_id IS NOT NULL THEN true END) STORED,
    CONSTRAINT categories_id_is_top_uq UNIQUE (id, is_top),
    CONSTRAINT categories_two_levels FOREIGN KEY (parent_id, parent_is_top)
               REFERENCES catalog.categories (id, is_top)
);
CREATE INDEX categories_parent_idx ON catalog.categories (parent_id);

-- One fact about each product of a category, such as the size of the display of a phone.
CREATE TABLE catalog.spec_fields (
    id          uuid    PRIMARY KEY DEFAULT uuidv7(),
    category_id uuid    NOT NULL REFERENCES catalog.categories (id) ON DELETE CASCADE,
    -- Its name in the address of a filtered list, so it stays when the label changes.
    key         text    NOT NULL
                CONSTRAINT spec_fields_key_form CHECK (key ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    label       text    NOT NULL
                CONSTRAINT spec_fields_label_length CHECK (char_length(label) BETWEEN 1 AND 60),
    group_name  text    NOT NULL
                CONSTRAINT spec_fields_group_length CHECK (char_length(group_name) BETWEEN 1 AND 60),
    kind        text    NOT NULL
                CONSTRAINT spec_fields_kind_known CHECK (kind IN ('TEXT', 'NUMBER', 'YES_NO', 'CHOICE')),
    unit        text
                CONSTRAINT spec_fields_unit_length CHECK (char_length(unit) BETWEEN 1 AND 20)
                CONSTRAINT spec_fields_unit_of_a_number CHECK (unit IS NULL OR kind = 'NUMBER'),
    choices     text[]  NOT NULL
                CONSTRAINT spec_fields_choices_of_a_choice
                CHECK ((kind = 'CHOICE') = (cardinality(choices) > 0))
                CONSTRAINT spec_fields_choices_number CHECK (cardinality(choices) <= 50)
                CONSTRAINT spec_fields_choices_not_empty
                CHECK (array_position(choices, NULL) IS NULL AND array_position(choices, '') IS NULL),
    -- Two products rarely have the same text, so a filter by it would help nobody.
    filterable  boolean NOT NULL
                CONSTRAINT spec_fields_filter_not_by_text CHECK (NOT filterable OR kind <> 'TEXT'),
    comparable  boolean NOT NULL,
    -- Each choice is sold as a version of its own, such as a colour.
    is_variant  boolean NOT NULL
                CONSTRAINT spec_fields_variant_is_a_choice CHECK (NOT is_variant OR kind = 'CHOICE'),
    position    integer NOT NULL,
    -- As in categories.
    version     bigint  NOT NULL DEFAULT 0,
    CONSTRAINT spec_fields_key_uq UNIQUE (category_id, key),
    -- Checked at the end, so that two fields can change places.
    CONSTRAINT spec_fields_position_uq UNIQUE (category_id, position) DEFERRABLE INITIALLY DEFERRED
);
