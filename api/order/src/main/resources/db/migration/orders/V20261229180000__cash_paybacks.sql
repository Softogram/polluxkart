-- The cash of a returned order paid in cash on delivery, paid back by hand from the shop's bank to a UPI ID or bank
-- account that the shopper gave by phone or email (#402, owner's answer A): one row for each order, written once by an
-- admin under the order's lock, and the order's payment follows it from REFUND_PENDING to REFUNDED in the same
-- transaction. Where the money went is the shopper's personal data: it stands here and nowhere else, and is forgotten
-- when the shopper deletes the account. What was sent, how, and the bank's reference stay with the order.
CREATE TABLE orders.cash_paybacks (
    order_id       uuid        PRIMARY KEY REFERENCES orders.orders (id),
    -- The admin's page makes one for each dialog, so that a second press records nothing more.
    payback_key    uuid        NOT NULL CONSTRAINT cash_paybacks_key_once UNIQUE,
    amount_paise   bigint      NOT NULL,
    way            text        NOT NULL CONSTRAINT cash_paybacks_way_known CHECK (way IN ('UPI', 'BANK_TRANSFER')),
    upi_id         text,
    account_number text,
    ifsc           text,
    -- The number that the shop's bank gave the payment, such as a UTR, which the shopper's statement shows too.
    reference      text        NOT NULL,
    paid_back_by   uuid        NOT NULL,
    paid_back_at   timestamptz NOT NULL,
    -- When the shopper's account was deleted and where the money went was forgotten. Null while it is kept.
    forgotten_at   timestamptz,
    -- While kept, a payback by UPI has its UPI ID alone, and a bank transfer its account and branch alone; once
    -- forgotten, none of them.
    CONSTRAINT cash_paybacks_go_somewhere CHECK (
        CASE
            WHEN forgotten_at IS NOT NULL THEN upi_id IS NULL AND account_number IS NULL AND ifsc IS NULL
            WHEN way = 'UPI' THEN upi_id IS NOT NULL AND account_number IS NULL AND ifsc IS NULL
            ELSE upi_id IS NULL AND account_number IS NOT NULL AND ifsc IS NOT NULL
        END),
    -- The forms that the API checks, so that no other way to write a row can keep anything else.
    CONSTRAINT cash_paybacks_in_form CHECK (
        amount_paise > 0
        AND (upi_id IS NULL OR upi_id ~ '^[A-Za-z0-9._-]{2,64}@[A-Za-z0-9]{2,64}$')
        AND (account_number IS NULL OR account_number ~ '^[0-9]{9,18}$')
        AND (ifsc IS NULL OR ifsc ~ '^[A-Z]{4}0[A-Z0-9]{6}$')
        AND reference ~ '^[A-Z0-9]{6,35}$')
);
-- A payback stays as it was recorded: the running shop adds a row, reads them, and may only forget where the money
-- went, which the trigger below holds to that one change.
REVOKE UPDATE, DELETE ON orders.cash_paybacks FROM pk_app;
GRANT UPDATE (upi_id, account_number, ifsc, forgotten_at) ON orders.cash_paybacks TO pk_app;

-- Only the cash that a returned order in cash owes, and all of it. The action holds the order's row before it writes,
-- so the order cannot move away while this is checked.
CREATE FUNCTION orders.cash_paybacks_of_owed_cash() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    total bigint;
BEGIN
    SELECT total_paise INTO total FROM orders.orders
     WHERE id = NEW.order_id AND payment_method = 'CASH_ON_DELIVERY' AND status = 'RETURNED'
       AND payment_status = 'REFUND_PENDING';
    IF total IS NULL THEN
        RAISE EXCEPTION 'order % is no returned cash order that owes its cash (cash_paybacks_of_owed_cash)',
                NEW.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'cash_paybacks_of_owed_cash';
    END IF;
    IF NEW.amount_paise <> total THEN
        RAISE EXCEPTION 'order % owes % paise, not % (cash_paybacks_of_the_whole_cash)', NEW.order_id, total,
                NEW.amount_paise
            USING ERRCODE = 'check_violation', CONSTRAINT = 'cash_paybacks_of_the_whole_cash';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER cash_paybacks_of_owed_cash BEFORE INSERT ON orders.cash_paybacks
    FOR EACH ROW EXECUTE FUNCTION orders.cash_paybacks_of_owed_cash();

-- A payback changes once, from kept to forgotten, and in nothing else.
CREATE FUNCTION orders.cash_paybacks_only_forget() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.forgotten_at IS NOT NULL OR NEW.forgotten_at IS NULL
        OR NEW.upi_id IS NOT NULL OR NEW.account_number IS NOT NULL OR NEW.ifsc IS NOT NULL
        OR (NEW.order_id, NEW.payback_key, NEW.amount_paise, NEW.way, NEW.reference, NEW.paid_back_by, NEW.paid_back_at)
           IS DISTINCT FROM
           (OLD.order_id, OLD.payback_key, OLD.amount_paise, OLD.way, OLD.reference, OLD.paid_back_by, OLD.paid_back_at)
    THEN
        RAISE EXCEPTION 'the payback of order % only forgets where its money went, once (cash_paybacks_only_forget)',
                OLD.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'cash_paybacks_only_forget';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER cash_paybacks_only_forget BEFORE UPDATE ON orders.cash_paybacks
    FOR EACH ROW EXECUTE FUNCTION orders.cash_paybacks_only_forget();

-- The cash of an order is paid back only as it was recorded: its payment becomes REFUNDED only with its payback. With
-- orders_cash_owed_as_collected (#401), only cash that is owed, and only once.
CREATE FUNCTION orders.orders_cash_paid_back_as_recorded() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.payment_method = 'CASH_ON_DELIVERY' AND NEW.payment_status = 'REFUNDED'
        AND OLD.payment_status <> 'REFUNDED'
        AND NOT EXISTS (SELECT 1 FROM orders.cash_paybacks WHERE order_id = NEW.id) THEN
        RAISE EXCEPTION 'the cash of order % is paid back only as it was recorded (orders_cash_paid_back_as_recorded)',
                NEW.id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'orders_cash_paid_back_as_recorded';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER orders_cash_paid_back_as_recorded BEFORE UPDATE OF payment_status ON orders.orders
    FOR EACH ROW EXECUTE FUNCTION orders.orders_cash_paid_back_as_recorded();
