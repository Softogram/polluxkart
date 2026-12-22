-- The rule of the delivery fee (#132): one rule for the whole shop, which admins change, and which only the checkout
-- quote applies. The first table of the order service.
-- Flyway has already created the schema, and pk_migrator owns it.
GRANT USAGE ON SCHEMA orders TO pk_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA orders GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO pk_app;

CREATE TABLE orders.delivery_fee_rule (
    -- One rule for the whole shop, so the table holds exactly one row, and this column makes sure.
    id              boolean PRIMARY KEY DEFAULT true CONSTRAINT delivery_fee_rule_one_row CHECK (id),
    -- What an order pays for delivery, GST included. 0 means that delivery is free for every order, and a new shop
    -- starts there. At most Rs 10,000, so that rupees typed twice cannot charge every shopper.
    fee_paise       bigint  NOT NULL DEFAULT 0
                    CONSTRAINT delivery_fee_rule_fee_range CHECK (fee_paise BETWEEN 0 AND 1000000),
    -- An order whose goods come to this much or more, GST included and after any discount, is delivered free.
    -- Empty when every order pays the fee. Up to Rs 10 lakh.
    free_from_paise bigint
                    CONSTRAINT delivery_fee_rule_free_from_range CHECK (free_from_paise BETWEEN 1 AND 100000000),
    -- Counts the changes, so that two admins cannot overwrite each other without noticing.
    version         bigint  NOT NULL DEFAULT 0
);
INSERT INTO orders.delivery_fee_rule DEFAULT VALUES;

-- The shop reads and changes the one row. It never adds a second one, and never takes the first away.
REVOKE INSERT, DELETE ON orders.delivery_fee_rule FROM pk_app;
