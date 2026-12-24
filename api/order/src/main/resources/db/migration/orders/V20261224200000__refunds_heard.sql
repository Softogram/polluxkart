-- Refunds (#145): what order heard of the refunds of its orders' money, from payment's events RefundRequested and
-- RefundProcessed. The two come in any order, and each can come twice, so the order's payment status is worked out
-- from all that was heard, under a hold of the order's row: REFUND_PENDING while one of them is not processed, and
-- REFUNDED once each is. A refund that failed is never processed, so its order waits for a person.
CREATE TABLE orders.refunds_heard (
    refund_id    uuid        PRIMARY KEY,
    order_id     uuid        NOT NULL REFERENCES orders.orders (id),
    amount_paise bigint      NOT NULL CONSTRAINT refunds_heard_amount_range CHECK (amount_paise BETWEEN 100 AND 100000000000),
    processed_at timestamptz
);
CREATE INDEX refunds_heard_of_an_order ON orders.refunds_heard (order_id);

-- What was heard stays: a refund is processed once, and never again unprocessed.
REVOKE DELETE, UPDATE ON orders.refunds_heard FROM pk_app;
GRANT UPDATE (processed_at) ON orders.refunds_heard TO pk_app;
CREATE FUNCTION orders.refunds_heard_stay() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.processed_at IS NOT NULL
        OR (NEW.refund_id, NEW.order_id, NEW.amount_paise) IS DISTINCT FROM (OLD.refund_id, OLD.order_id, OLD.amount_paise) THEN
        RAISE EXCEPTION 'refund % was heard so, and stays (refunds_heard_stay)', OLD.refund_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'refunds_heard_stay';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER refunds_heard_stay BEFORE UPDATE ON orders.refunds_heard
    FOR EACH ROW EXECUTE FUNCTION orders.refunds_heard_stay();
