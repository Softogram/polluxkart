-- Who makes the products. Each product will have one brand, and shoppers filter by it.
CREATE TABLE catalog.brands (
    id      uuid   PRIMARY KEY DEFAULT uuidv7(),
    -- The last part of its web address. Other websites link to it, so it stays when the name changes.
    slug    text   NOT NULL
            CONSTRAINT brands_slug_uq UNIQUE
            CONSTRAINT brands_slug_form CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    name    text   NOT NULL
            CONSTRAINT brands_name_length CHECK (char_length(name) BETWEEN 1 AND 60),
    -- As in categories.
    version bigint NOT NULL DEFAULT 0
);
-- The web address alone does not keep a brand from getting the name of another one later.
CREATE UNIQUE INDEX brands_name_uq ON catalog.brands (lower(name));
