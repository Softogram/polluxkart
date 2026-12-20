-- How many a shopper gets in one box, such as 2 for a pair of cables. The law wants it on the page of a product.
-- Nearly everything is sold one by one, so that is what a product has when nobody says anything else.
ALTER TABLE catalog.products
    ADD COLUMN pieces integer NOT NULL DEFAULT 1
    CONSTRAINT products_pieces_range CHECK (pieces BETWEEN 1 AND 1000);
