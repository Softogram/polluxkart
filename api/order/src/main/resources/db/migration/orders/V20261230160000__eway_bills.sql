-- The e-way bill of a parcel worth Rs 50,000 or more (#431).
--
-- Rule 138 of the CGST Rules asks for an e-way bill before goods of more than Rs 50,000 move, for a sale and for a
-- replacement alike. An admin makes it on the government's portal and types its number of twelve digits when
-- shipping; the ship request keeps it. The design: docs/design/low-level/issue-431-e-way-bills.md.
-- The rules below are the second door: the code keeps them already.

-- From what consignment value, tax included, a parcel needs an e-way bill. One value for every parcel, never above
-- the law's Rs 50,000, because a parcel to another state always needs one above it. The code and the rules below both
-- read it, and only a migration changes it.
CREATE TABLE orders.eway_bill_rule (
    -- One rule for the whole shop, so the table holds exactly one row, and this column makes sure.
    id         boolean PRIMARY KEY DEFAULT true CONSTRAINT eway_bill_rule_one_row CHECK (id),
    -- Rs 1 to Rs 50,000.
    from_paise bigint  NOT NULL DEFAULT 5000000
               CONSTRAINT eway_bill_rule_from_range CHECK (from_paise BETWEEN 100 AND 5000000)
);
INSERT INTO orders.eway_bill_rule DEFAULT VALUES;
REVOKE INSERT, UPDATE, DELETE ON orders.eway_bill_rule FROM pk_app;

-- The number that a ship request names, or none for a parcel below the limit that was asked without one.
ALTER TABLE orders.ship_requests
    ADD COLUMN eway_bill_number text
               CONSTRAINT ship_requests_eway_bill_number_digits CHECK (eway_bill_number ~ '^[0-9]{12}$');
ALTER TABLE orders.replacement_ship_requests
    ADD COLUMN eway_bill_number text
               CONSTRAINT replacement_ship_requests_eway_bill_number_digits CHECK (eway_bill_number ~ '^[0-9]{12}$');

-- Every number that a request of either table names, once: one e-way bill is one parcel's. Its key keeps that also
-- when two requests of two tables are written at once.
CREATE TABLE orders.eway_bill_numbers (
    number   text NOT NULL CONSTRAINT eway_bill_numbers_pkey PRIMARY KEY,
    order_id uuid NOT NULL REFERENCES orders.orders (id)
);
REVOKE UPDATE, DELETE ON orders.eway_bill_numbers FROM pk_app;

-- The consignment value of a parcel, as Rule 138 counts it: for a sale the order's total, which its invoice prints,
-- fees and GST included; for a replacement its goods with the GST that the invoice charged for them, though its
-- challan prints them without GST.
CREATE FUNCTION orders.consignment_value(of_order uuid, of_replacement boolean) RETURNS bigint
    LANGUAGE sql STABLE AS $$
    SELECT CASE WHEN of_replacement
        THEN (SELECT coalesce(sum(i.taxable_paise + i.cgst_paise + i.sgst_paise + i.igst_paise), 0)
                FROM orders.order_items i WHERE i.order_id = of_order)
        ELSE (SELECT o.total_paise FROM orders.orders o WHERE o.id = of_order)
    END
$$;

-- After every other rule of a new request: a parcel at or above the limit names an e-way bill, and the number is
-- written once among all of them.
CREATE FUNCTION orders.eway_bill_of_a_parcel() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    replacement boolean := TG_TABLE_NAME = 'replacement_ship_requests';
BEGIN
    IF NEW.eway_bill_number IS NULL
       AND orders.consignment_value(NEW.order_id, replacement) >= (SELECT from_paise FROM orders.eway_bill_rule) THEN
        RAISE EXCEPTION 'the parcel of order % needs an e-way bill (%)', NEW.order_id, TG_TABLE_NAME || '_eway_bill_needed'
            USING ERRCODE = 'check_violation', CONSTRAINT = TG_TABLE_NAME || '_eway_bill_needed';
    END IF;
    IF NEW.eway_bill_number IS NOT NULL THEN
        INSERT INTO orders.eway_bill_numbers (number, order_id) VALUES (NEW.eway_bill_number, NEW.order_id);
    END IF;
    RETURN NULL;
END
$$;
CREATE TRIGGER ship_requests_with_eway_bill AFTER INSERT ON orders.ship_requests
    FOR EACH ROW EXECUTE FUNCTION orders.eway_bill_of_a_parcel();
CREATE TRIGGER replacement_ship_requests_with_eway_bill AFTER INSERT ON orders.replacement_ship_requests
    FOR EACH ROW EXECUTE FUNCTION orders.eway_bill_of_a_parcel();
