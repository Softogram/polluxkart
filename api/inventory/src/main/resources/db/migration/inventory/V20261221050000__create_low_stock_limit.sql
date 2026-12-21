-- What "low" means for the stock of a version of a product (#120).
-- A version runs low when what shoppers can still buy, on hand minus held for orders, is this many or fewer.
-- It is one number for the whole shop, which admins can change.
CREATE TABLE inventory.low_stock_limit (
    -- One number for the whole shop, so the table holds exactly one row, and this column makes sure.
    id      boolean PRIMARY KEY DEFAULT true CONSTRAINT low_stock_limit_one_row CHECK (id),
    -- 0 means that only a version with nothing left to sell runs low.
    -- A new shop begins with 3.
    units   integer NOT NULL DEFAULT 3 CONSTRAINT low_stock_limit_units_range CHECK (units BETWEEN 0 AND 1000),
    -- Counts the changes, so that two admins cannot overwrite each other without noticing.
    version bigint  NOT NULL DEFAULT 0
);
INSERT INTO inventory.low_stock_limit DEFAULT VALUES;

-- The shop reads and changes the one row. It never adds a second one, and never takes the first away.
REVOKE INSERT, DELETE ON inventory.low_stock_limit FROM pk_app;
