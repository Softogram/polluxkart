-- Cash on delivery (#134): one rule for the whole shop, which admins set, with a highest total in cash, a most of
-- open cash orders for each shopper and a fee for paying in cash; the fee as a part of an order; and the count of a
-- shopper's open cash orders when an order is saved, under a lock of the shopper, so that orders placed at once
-- never pass the most.

CREATE TABLE orders.cash_rule (
    -- One rule for the whole shop, so the table holds exactly one row, and this column makes sure.
    id               boolean PRIMARY KEY DEFAULT true CONSTRAINT cash_rule_one_row CHECK (id),
    -- The most that one order may cost when it is paid in cash, every fee included. Rs 1 to Rs 1,99,999.99.
    most_total_paise bigint  NOT NULL DEFAULT 5000000
                     CONSTRAINT cash_rule_most_total_range CHECK (most_total_paise BETWEEN 100 AND 19999999),
    -- How many orders paid in cash one shopper may have on their way at once, the new one included.
    open_orders_most integer NOT NULL DEFAULT 2
                     CONSTRAINT cash_rule_open_orders_range CHECK (open_orders_most BETWEEN 1 AND 10),
    -- What paying in cash adds to an order, GST included. 0 for none, at most Rs 1,000.
    fee_paise        bigint  NOT NULL DEFAULT 0
                     CONSTRAINT cash_rule_fee_range CHECK (fee_paise BETWEEN 0 AND 100000),
    -- Counts the changes, so that two admins cannot overwrite each other without noticing.
    version          bigint  NOT NULL DEFAULT 0,
    -- India's income tax law forbids taking Rs 2 lakh or more in cash for one transaction, or from one person in a
    -- day (section 269ST of the Income-tax Act, 1961). So what one shopper can owe in cash at once stays below it.
    CONSTRAINT cash_rule_below_the_law CHECK (most_total_paise * open_orders_most < 20000000)
);
INSERT INTO orders.cash_rule DEFAULT VALUES;
-- The shop reads and changes the one row. It never adds a second one, and never takes the first away.
REVOKE INSERT, DELETE ON orders.cash_rule FROM pk_app;

-- The fee for cash of an order, and the GST inside it, beside the delivery fee. 0 for an order paid online, and for
-- every order placed before #134.
ALTER TABLE orders.orders
    ADD COLUMN cash_fee_paise         bigint NOT NULL DEFAULT 0
                                      CONSTRAINT orders_cash_fee_range CHECK (cash_fee_paise >= 0),
    ADD COLUMN cash_fee_taxable_paise bigint NOT NULL DEFAULT 0 CHECK (cash_fee_taxable_paise >= 0),
    ADD COLUMN cash_fee_cgst_paise    bigint NOT NULL DEFAULT 0 CHECK (cash_fee_cgst_paise >= 0),
    ADD COLUMN cash_fee_sgst_paise    bigint NOT NULL DEFAULT 0 CHECK (cash_fee_sgst_paise >= 0),
    ADD COLUMN cash_fee_igst_paise    bigint NOT NULL DEFAULT 0 CHECK (cash_fee_igst_paise >= 0),
    ADD CONSTRAINT orders_cash_fee_adds_up CHECK (
        cash_fee_paise = cash_fee_taxable_paise + cash_fee_cgst_paise + cash_fee_sgst_paise + cash_fee_igst_paise),
    ADD CONSTRAINT orders_cash_fee_only_for_cash CHECK (
        cash_fee_paise = 0 OR payment_method = 'CASH_ON_DELIVERY'),
    DROP CONSTRAINT orders_total_adds_up,
    ADD CONSTRAINT orders_total_adds_up CHECK (
        total_paise = goods_paise - discount_paise + delivery_fee_paise + cash_fee_paise),
    DROP CONSTRAINT orders_tax_fits_supply,
    ADD CONSTRAINT orders_tax_fits_supply CHECK (
        (supply = 'WITHIN_STATE' AND igst_paise = 0 AND delivery_igst_paise = 0 AND cash_fee_igst_paise = 0)
        OR (supply = 'BETWEEN_STATES' AND cgst_paise = 0 AND sgst_paise = 0
            AND delivery_cgst_paise = 0 AND delivery_sgst_paise = 0
            AND cash_fee_cgst_paise = 0 AND cash_fee_sgst_paise = 0));

-- An order and its lines must agree: the order has a line, and its units, goods, discount, taxable value and each
-- tax are those of its lines, with the delivery fee's and the fee for cash's added. As in #133, with the fee for cash.
CREATE OR REPLACE FUNCTION orders.order_adds_up() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    the_order uuid;
    o orders.orders%ROWTYPE;
    lines record;
BEGIN
    -- Each table names the order in its own column.
    IF TG_TABLE_NAME = 'orders' THEN
        the_order := NEW.id;
    ELSE
        the_order := NEW.order_id;
    END IF;
    SELECT * INTO o FROM orders.orders WHERE id = the_order;
    SELECT count(*) AS n, coalesce(sum(quantity), 0) AS units, coalesce(sum(amount_paise), 0) AS goods,
           coalesce(sum(discount_paise), 0) AS discount, coalesce(sum(taxable_paise), 0) AS taxable,
           coalesce(sum(cgst_paise), 0) AS cgst, coalesce(sum(sgst_paise), 0) AS sgst,
           coalesce(sum(igst_paise), 0) AS igst
      INTO lines FROM orders.order_items WHERE order_id = the_order;
    IF lines.n = 0
       OR o.units <> lines.units
       OR o.goods_paise <> lines.goods
       OR o.discount_paise <> lines.discount
       OR o.taxable_paise <> lines.taxable + o.delivery_taxable_paise + o.cash_fee_taxable_paise
       OR o.cgst_paise <> lines.cgst + o.delivery_cgst_paise + o.cash_fee_cgst_paise
       OR o.sgst_paise <> lines.sgst + o.delivery_sgst_paise + o.cash_fee_sgst_paise
       OR o.igst_paise <> lines.igst + o.delivery_igst_paise + o.cash_fee_igst_paise THEN
        RAISE EXCEPTION 'order % does not add up to its lines (orders_add_up)', the_order
            USING ERRCODE = 'check_violation', CONSTRAINT = 'orders_add_up';
    END IF;
    RETURN NULL;
END
$$;

-- How many orders paid in cash a shopper has on their way: confirmed, packed or shipped. A delivered, cancelled,
-- returned or refused parcel owes the courier nothing, and an order paid in cash never waits for a payment. The quote
-- and the trigger below both ask this one function, so that they never count differently.
CREATE FUNCTION orders.open_cash_orders(shopper uuid) RETURNS integer
    LANGUAGE sql STABLE SET search_path = pg_catalog AS $$
    SELECT count(*)::integer FROM orders.orders
     WHERE user_id = shopper AND payment_method = 'CASH_ON_DELIVERY' AND status IN ('CONFIRMED', 'PACKED', 'SHIPPED')
$$;

-- One row for each shopper who placed an order paid in cash. It holds nothing but its lock: every new cash order of
-- the shopper holds it while it counts their open cash orders, so that two orders placed at once are counted one
-- after the other. Only the trigger below touches it, as the owner of the schema.
CREATE TABLE orders.cash_shoppers (
    user_id uuid PRIMARY KEY
);
REVOKE ALL ON orders.cash_shoppers FROM pk_app;

-- A new order paid in cash may not take its shopper past the most of open cash orders. Runs after the row's own
-- checks and after orders_start_placed, so that those still name what they refuse.
CREATE FUNCTION orders.order_within_cash_limit() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog AS $$
DECLARE
    most integer;
    open_now integer;
BEGIN
    INSERT INTO orders.cash_shoppers (user_id) VALUES (NEW.user_id) ON CONFLICT (user_id) DO NOTHING;
    -- A second cash order of the same shopper waits here until the first one's transaction ends.
    PERFORM 1 FROM orders.cash_shoppers WHERE user_id = NEW.user_id FOR UPDATE;
    -- Each statement of this function sees what other transactions saved before it began, so the count below sees
    -- the order of a transaction that held the lock before this one.
    SELECT open_orders_most INTO most FROM orders.cash_rule;
    open_now := orders.open_cash_orders(NEW.user_id);
    IF open_now > most THEN
        RAISE EXCEPTION 'shopper % would have % open orders paid in cash, and the most is % (orders_within_cash_limit)',
            NEW.user_id, open_now, most
            USING ERRCODE = 'check_violation', CONSTRAINT = 'orders_within_cash_limit';
    END IF;
    RETURN NULL;
END
$$;
CREATE TRIGGER orders_within_cash_limit AFTER INSERT ON orders.orders
    FOR EACH ROW WHEN (NEW.payment_method = 'CASH_ON_DELIVERY') EXECUTE FUNCTION orders.order_within_cash_limit();
