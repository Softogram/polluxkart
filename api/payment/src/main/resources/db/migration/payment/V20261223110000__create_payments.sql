-- Payment attempts of orders (#138). Flyway has already created the schema, and pk_migrator owns it.
GRANT USAGE ON SCHEMA payment TO pk_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA payment GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO pk_app;

-- One row for each order that payment was asked to take money for, with the amount that the order service passed
-- in: the order's stored total, which never changes. Its row is held while an attempt is claimed, so that two
-- attempts of one order never take one number, and its count gives the next number.
CREATE TABLE payment.payables (
    order_id       uuid        PRIMARY KEY,
    -- Razorpay takes at least 1 rupee.
    amount_paise   bigint      NOT NULL CONSTRAINT payables_amount_range CHECK (amount_paise BETWEEN 100 AND 100000000000),
    currency       text        NOT NULL CONSTRAINT payables_currency_inr CHECK (currency = 'INR'),
    -- How many attempts the order has. At most 10, so that nobody can make the shop ask Razorpay without end.
    attempts       integer     NOT NULL DEFAULT 0 CONSTRAINT payables_attempts_range CHECK (attempts BETWEEN 0 AND 10),
    first_asked_at timestamptz NOT NULL,
    -- The attempts name this, so that each of them asks for exactly the order's amount.
    CONSTRAINT payables_amount_once UNIQUE (order_id, amount_paise, currency)
);
REVOKE DELETE, UPDATE ON payment.payables FROM pk_app;
-- Counting is the one change. It also lets pk_app hold the row: SELECT ... FOR UPDATE needs the right to update a column.
GRANT UPDATE (attempts) ON payment.payables TO pk_app;

-- The count only grows, by one at a time.
CREATE FUNCTION payment.payables_count_up() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.attempts <> OLD.attempts + 1 OR NEW.order_id <> OLD.order_id OR NEW.amount_paise <> OLD.amount_paise
        OR NEW.currency <> OLD.currency OR NEW.first_asked_at <> OLD.first_asked_at THEN
        RAISE EXCEPTION 'the payable of order % changes only by one more attempt (payables_count_up)', OLD.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'payables_count_up';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER payables_count_up BEFORE UPDATE ON payment.payables
    FOR EACH ROW EXECUTE FUNCTION payment.payables_count_up();

-- One row for each attempt to take the money of an order: at most one Razorpay order each. Its id is Razorpay's
-- receipt. CREATING while Razorpay is asked, then CREATED with Razorpay's order, or NOT_CREATED with why not.
CREATE TABLE payment.payments (
    id                uuid        PRIMARY KEY DEFAULT uuidv7(),
    order_id          uuid        NOT NULL,
    attempt           integer     NOT NULL CONSTRAINT payments_attempt_range CHECK (attempt BETWEEN 1 AND 10),
    -- The key of the request that started it. The same key again gets this attempt.
    idempotency_key   uuid        NOT NULL,
    amount_paise      bigint      NOT NULL,
    currency          text        NOT NULL,
    status            text        NOT NULL CONSTRAINT payments_status_known
                                  CHECK (status IN ('CREATING', 'CREATED', 'NOT_CREATED')),
    razorpay_order_id text        CONSTRAINT payments_razorpay_order_form CHECK (razorpay_order_id ~ '^order_[A-Za-z0-9]{14}$')
                                  CONSTRAINT payments_razorpay_order_once UNIQUE,
    -- Why Razorpay did not create it, for NOT_CREATED only.
    failure           text        CONSTRAINT payments_failure_known CHECK (failure IN (
                                      'TIMED_OUT', 'UNREACHABLE', 'BUSY', 'REFUSED', 'UNEXPECTED', 'ABANDONED')),
    started_at        timestamptz NOT NULL,
    ended_at          timestamptz,
    CONSTRAINT payments_attempt_once UNIQUE (order_id, attempt),
    CONSTRAINT payments_key_once UNIQUE (order_id, idempotency_key),
    CONSTRAINT payments_amount_of_the_order FOREIGN KEY (order_id, amount_paise, currency)
        REFERENCES payment.payables (order_id, amount_paise, currency),
    CONSTRAINT payments_creating_has_nothing CHECK (
        status <> 'CREATING' OR (razorpay_order_id IS NULL AND failure IS NULL AND ended_at IS NULL)),
    CONSTRAINT payments_created_has_its_order CHECK (
        status <> 'CREATED' OR (razorpay_order_id IS NOT NULL AND failure IS NULL AND ended_at IS NOT NULL)),
    CONSTRAINT payments_not_created_says_why CHECK (
        status <> 'NOT_CREATED' OR (failure IS NOT NULL AND razorpay_order_id IS NULL AND ended_at IS NOT NULL))
);
REVOKE DELETE, UPDATE ON payment.payments FROM pk_app;
GRANT UPDATE (status, razorpay_order_id, failure, ended_at) ON payment.payments TO pk_app;

-- An attempt ends once: from CREATING to CREATED or NOT_CREATED. Nothing else of it ever changes. Later tickets (#139)
-- add the moves of a payment that was made.
CREATE FUNCTION payment.payments_end_once() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.status <> 'CREATING' OR NEW.status NOT IN ('CREATED', 'NOT_CREATED') OR NEW.id <> OLD.id
        OR NEW.order_id <> OLD.order_id OR NEW.attempt <> OLD.attempt OR NEW.idempotency_key <> OLD.idempotency_key
        OR NEW.amount_paise <> OLD.amount_paise OR NEW.currency <> OLD.currency OR NEW.started_at <> OLD.started_at THEN
        RAISE EXCEPTION 'attempt % may only end once, from CREATING (payments_end_once)', OLD.id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'payments_end_once';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER payments_end_once BEFORE UPDATE ON payment.payments
    FOR EACH ROW EXECUTE FUNCTION payment.payments_end_once();
