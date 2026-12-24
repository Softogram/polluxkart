-- Refunds (#145): money that the shop gives back for a captured attempt, through Razorpay. A row is written before
-- Razorpay is asked, so the shop never forgets a refund that Razorpay may have made. Its id is also Razorpay's receipt
-- and idempotency key, so the shop finds it among the payment's refunds before it asks again.

-- A refund names its attempt and that attempt's order together, so it can never name another order's attempt.
ALTER TABLE payment.payments ADD CONSTRAINT payments_id_of_its_order UNIQUE (id, order_id);

CREATE TABLE payment.refunds (
    id                 uuid        PRIMARY KEY DEFAULT uuidv7(),
    payment_id         uuid        NOT NULL,
    order_id           uuid        NOT NULL,
    -- The caller's key. The same key again gets this refund.
    idempotency_key    uuid        NOT NULL,
    -- Razorpay refunds at least 1 rupee.
    amount_paise       bigint      NOT NULL CONSTRAINT refunds_amount_range CHECK (amount_paise BETWEEN 100 AND 100000000000),
    currency           text        NOT NULL CONSTRAINT refunds_currency_inr CHECK (currency = 'INR'),
    reason             text        NOT NULL CONSTRAINT refunds_reason_known CHECK (reason IN (
                                       'CANCELLED', 'SENT_BACK', 'RETURNED', 'PAID_LATE', 'PAID_TWICE')),
    -- REQUESTED until Razorpay's answer is known, then PENDING at Razorpay, or PROCESSED, FAILED or REFUSED for good.
    status             text        NOT NULL CONSTRAINT refunds_status_known CHECK (status IN (
                                       'REQUESTED', 'PENDING', 'PROCESSED', 'FAILED', 'REFUSED')),
    razorpay_refund_id text        CONSTRAINT refunds_razorpay_form CHECK (razorpay_refund_id ~ '^rfnd_[A-Za-z0-9]{14}$')
                                   CONSTRAINT refunds_razorpay_once UNIQUE,
    requested_at       timestamptz NOT NULL,
    ended_at           timestamptz,
    -- When the job refund_reconciliation looks at it next, or when the lease of whoever asks Razorpay ends.
    next_check_at      timestamptz NOT NULL,
    CONSTRAINT refunds_key_once UNIQUE (payment_id, idempotency_key),
    CONSTRAINT refunds_of_an_attempt FOREIGN KEY (payment_id, order_id) REFERENCES payment.payments (id, order_id),
    CONSTRAINT refunds_requested_knows_nothing CHECK (
        status <> 'REQUESTED' OR (razorpay_refund_id IS NULL AND ended_at IS NULL)),
    CONSTRAINT refunds_pending_has_its_id CHECK (
        status <> 'PENDING' OR (razorpay_refund_id IS NOT NULL AND ended_at IS NULL)),
    CONSTRAINT refunds_ended_has_its_id CHECK (
        status NOT IN ('PROCESSED', 'FAILED') OR (razorpay_refund_id IS NOT NULL AND ended_at IS NOT NULL)),
    CONSTRAINT refunds_refused_has_no_id CHECK (
        status <> 'REFUSED' OR (razorpay_refund_id IS NULL AND ended_at IS NOT NULL)),
    CONSTRAINT refunds_ended_is_never_looked_at CHECK (
        status NOT IN ('PROCESSED', 'FAILED', 'REFUSED') OR next_check_at = 'infinity')
);
-- The job takes the refund that is due soonest.
CREATE INDEX refunds_due ON payment.refunds (next_check_at) WHERE status IN ('REQUESTED', 'PENDING');
-- The refunds of an order, for order's pages and for "is every refund of the order processed".
CREATE INDEX refunds_of_orders ON payment.refunds (order_id);

-- The shop never forgets a refund, and changes only what Razorpay says of it.
REVOKE DELETE, UPDATE ON payment.refunds FROM pk_app;
GRANT UPDATE (status, razorpay_refund_id, ended_at, next_check_at) ON payment.refunds TO pk_app;

-- A refund only moves on: from REQUESTED to any of the four others, and from PENDING to PROCESSED or FAILED. What
-- it is never changes, and Razorpay's id stays once it is known.
CREATE FUNCTION payment.refunds_only_move_on() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF (OLD.status, NEW.status) NOT IN (
            ('REQUESTED', 'REQUESTED'), ('REQUESTED', 'PENDING'), ('REQUESTED', 'PROCESSED'),
            ('REQUESTED', 'FAILED'), ('REQUESTED', 'REFUSED'),
            ('PENDING', 'PENDING'), ('PENDING', 'PROCESSED'), ('PENDING', 'FAILED'))
        OR (NEW.id, NEW.payment_id, NEW.order_id, NEW.idempotency_key, NEW.amount_paise, NEW.currency, NEW.reason,
            NEW.requested_at)
            IS DISTINCT FROM
           (OLD.id, OLD.payment_id, OLD.order_id, OLD.idempotency_key, OLD.amount_paise, OLD.currency, OLD.reason,
            OLD.requested_at)
        OR (OLD.razorpay_refund_id IS NOT NULL AND NEW.razorpay_refund_id IS DISTINCT FROM OLD.razorpay_refund_id) THEN
        RAISE EXCEPTION 'refund % may only move on, not from % to % (refunds_only_move_on)',
            OLD.id, OLD.status, NEW.status
            USING ERRCODE = 'check_violation', CONSTRAINT = 'refunds_only_move_on';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER refunds_only_move_on BEFORE UPDATE ON payment.refunds
    FOR EACH ROW EXECUTE FUNCTION payment.refunds_only_move_on();

-- Never more than was captured: the refunds of an attempt that gave or may give money back add up to at most its
-- amount, and only a captured attempt has any. The attempt's row is held first, so two transactions that write
-- refunds of one attempt at once are checked one after the other. The shop's code checks the same under the same lock;
-- this is the second door. It runs before the row is written: after it, the reference to the attempt has already
-- taken a shared lock of the attempt's row, and two writers that each hold one and wait for the other's to go would
-- deadlock.
CREATE FUNCTION payment.refunds_within_the_capture() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    captured bigint;
    asked    bigint;
BEGIN
    SELECT amount_paise INTO captured FROM payment.payments
     WHERE id = NEW.payment_id AND status = 'CAPTURED' FOR UPDATE;
    IF captured IS NULL THEN
        RAISE EXCEPTION 'attempt % is not captured, so nothing of it can be refunded (refunds_within_the_capture)',
            NEW.payment_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'refunds_within_the_capture';
    END IF;
    SELECT coalesce(sum(amount_paise), 0) INTO asked FROM payment.refunds
     WHERE payment_id = NEW.payment_id AND status IN ('REQUESTED', 'PENDING', 'PROCESSED');
    IF NEW.status IN ('REQUESTED', 'PENDING', 'PROCESSED') THEN
        asked := asked + NEW.amount_paise;
    END IF;
    IF asked > captured THEN
        RAISE EXCEPTION 'refunds of attempt % add up to % paise, more than the % captured (refunds_within_the_capture)',
            NEW.payment_id, asked, captured
            USING ERRCODE = 'check_violation', CONSTRAINT = 'refunds_within_the_capture';
    END IF;
    RETURN NEW;
END $$;
-- Only a new row can take the sum up: a move never changes an amount, and a failed or refused refund counts no more.
CREATE TRIGGER refunds_within_the_capture BEFORE INSERT ON payment.refunds
    FOR EACH ROW EXECUTE FUNCTION payment.refunds_within_the_capture();

-- A message about a refund names it (#145), so the listener asks Razorpay about that refund.
ALTER TABLE payment.payment_events ADD COLUMN razorpay_refund_id text
    CONSTRAINT payment_events_refund_form CHECK (razorpay_refund_id ~ '^rfnd_[A-Za-z0-9]{14}$');

-- What came stays as it came, its refund too, and what became of it is written once.
CREATE OR REPLACE FUNCTION payment.payment_events_keep_what_came() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.outcome IS NOT NULL
        OR (NEW.id, NEW.razorpay_event_id, NEW.event, NEW.body, NEW.razorpay_payment_id, NEW.razorpay_order_id,
            NEW.razorpay_refund_id, NEW.received_at)
            IS DISTINCT FROM
           (OLD.id, OLD.razorpay_event_id, OLD.event, OLD.body, OLD.razorpay_payment_id, OLD.razorpay_order_id,
            OLD.razorpay_refund_id, OLD.received_at) THEN
        RAISE EXCEPTION 'message % stays as it came, and its outcome is written once (payment_events_keep_what_came)',
            OLD.id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'payment_events_keep_what_came';
    END IF;
    RETURN NEW;
END $$;
