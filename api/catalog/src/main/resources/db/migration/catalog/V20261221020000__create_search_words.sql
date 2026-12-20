-- What the search reads. PostgreSQL keeps these columns right by itself, so no change can be forgotten.

-- Letters and numbers, each on its own and between spaces: "WH-1000XM5" becomes " wh 1000 xm 5 ".
-- So it does not matter where somebody types a hyphen, a space or an accent. SearchText.java does the same
-- with what shoppers type, and ProductSearchTest compares the two.
CREATE FUNCTION catalog.words_of(written text) RETURNS text
    LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE
    RETURN ' ' || btrim(
        regexp_replace(
            regexp_replace(
                regexp_replace(
                    regexp_replace(normalize(lower(written), NFKD), '[\u0300-\u036f]', '', 'g'),
                    '[^a-z0-9]+', ' ', 'g'),
                '([a-z])([0-9])', '\1 \2', 'g'),
            '([0-9])([a-z])', '\1 \2', 'g')) || ' ';

ALTER TABLE catalog.products
    ADD COLUMN words       text GENERATED ALWAYS AS (catalog.words_of(name)) STORED,
    ADD COLUMN model_words text GENERATED ALWAYS AS (catalog.words_of(coalesce(model_number, ''))) STORED;
ALTER TABLE catalog.brands      ADD COLUMN words text GENERATED ALWAYS AS (catalog.words_of(name)) STORED;
ALTER TABLE catalog.categories  ADD COLUMN words text GENERATED ALWAYS AS (catalog.words_of(name)) STORED;
ALTER TABLE catalog.skus        ADD COLUMN words text GENERATED ALWAYS AS (catalog.words_of(code)) STORED;
ALTER TABLE catalog.sku_options ADD COLUMN words text GENERATED ALWAYS AS (catalog.words_of(value)) STORED;
