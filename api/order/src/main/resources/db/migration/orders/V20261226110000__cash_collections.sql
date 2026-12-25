-- The cash of an order paid in cash on delivery, once the courier paid it to the shop (#150): one row for each order,
-- written once by an admin under the order's lock, and the order's payment status follows it from COD_PENDING to
-- COD_COLLECTED in the same transaction.
CREATE TABLE orders.cash_collections (
    order_id       uuid        PRIMARY KEY REFERENCES orders.orders (id),
    -- The admin's page makes one for each dialog, so that a second press records nothing more.
    collection_key uuid        NOT NULL CONSTRAINT cash_collections_key_once UNIQUE,
    collected_by   uuid        NOT NULL,
    collected_at   timestamptz NOT NULL
);
-- Recorded cash stays recorded: the running shop adds a row and reads them, and nothing else.
REVOKE UPDATE, DELETE ON orders.cash_collections FROM pk_app;

-- Only the cash of an order paid in cash that reached its shopper, and whose cash is not recorded yet. The action holds
-- the order's row before it writes, so the order cannot move away while this is checked.
CREATE FUNCTION orders.cash_collections_of_delivered_cash_orders() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM orders.orders
         WHERE id = NEW.order_id AND payment_method = 'CASH_ON_DELIVERY' AND payment_status = 'COD_PENDING'
           AND status IN ('DELIVERED', 'RETURN_REQUESTED', 'RETURNED')) THEN
        RAISE EXCEPTION 'order % is no cash order at its shopper with its cash to come (cash_collections_of_delivered_cash_orders)',
            NEW.order_id USING ERRCODE = 'check_violation', CONSTRAINT = 'cash_collections_of_delivered_cash_orders';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER cash_collections_of_delivered_cash_orders BEFORE INSERT ON orders.cash_collections
    FOR EACH ROW EXECUTE FUNCTION orders.cash_collections_of_delivered_cash_orders();

-- An order's cash becomes collected only from COD_PENDING, with its row above; once collected, it goes on only to a
-- refund of it (#151), never back.
CREATE FUNCTION orders.orders_cash_collected_as_recorded() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.payment_status = 'COD_COLLECTED' AND OLD.payment_status <> 'COD_COLLECTED'
        AND (OLD.payment_status <> 'COD_PENDING'
             OR NOT EXISTS (SELECT 1 FROM orders.cash_collections WHERE order_id = NEW.id)) THEN
        RAISE EXCEPTION 'the cash of order % is collected only as it was recorded (orders_cash_collected_as_recorded)',
            NEW.id USING ERRCODE = 'check_violation', CONSTRAINT = 'orders_cash_collected_as_recorded';
    END IF;
    IF OLD.payment_status = 'COD_COLLECTED'
        AND NEW.payment_status NOT IN ('COD_COLLECTED', 'REFUND_PENDING', 'REFUNDED') THEN
        RAISE EXCEPTION 'the cash of order % was collected, and stays so (orders_cash_collected_as_recorded)', NEW.id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'orders_cash_collected_as_recorded';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER orders_cash_collected_as_recorded BEFORE UPDATE OF payment_status ON orders.orders
    FOR EACH ROW EXECUTE FUNCTION orders.orders_cash_collected_as_recorded();
