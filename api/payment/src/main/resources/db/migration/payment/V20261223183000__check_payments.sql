-- What became of an attempt after the shopper paid in Razorpay's window (#139): AUTHORIZED once the window's report
-- is genuine, CAPTURED once Razorpay says that it took exactly the amount, MISMATCHED when it took something else.
ALTER TABLE payment.payments
    DROP CONSTRAINT payments_status_known,
    ADD CONSTRAINT payments_status_known CHECK (
        status IN ('CREATING', 'CREATED', 'NOT_CREATED', 'AUTHORIZED', 'CAPTURED', 'MISMATCHED')),
    -- Razorpay's payment, by which the owner finds it there. One payment pays one attempt.
    ADD COLUMN razorpay_payment_id text
        CONSTRAINT payments_razorpay_payment_form CHECK (razorpay_payment_id ~ '^pay_[A-Za-z0-9]{14}$')
        CONSTRAINT payments_razorpay_payment_once UNIQUE,
    ADD COLUMN captured_at timestamptz,
    -- What was not as the shop asked, and what Razorpay said instead. It stays when the right payment comes after all.
    ADD COLUMN mismatch text
        CONSTRAINT payments_mismatch_known CHECK (mismatch IN ('ORDER', 'AMOUNT', 'CURRENCY', 'REFUNDED')),
    ADD COLUMN mismatch_paise bigint,
    ADD COLUMN mismatch_currency text,
    ADD COLUMN mismatch_at timestamptz,
    ADD CONSTRAINT payments_paid_has_its_payment CHECK (
        (status IN ('AUTHORIZED', 'CAPTURED', 'MISMATCHED')) = (razorpay_payment_id IS NOT NULL)),
    ADD CONSTRAINT payments_paid_has_its_order CHECK (
        status NOT IN ('AUTHORIZED', 'CAPTURED', 'MISMATCHED')
        OR (razorpay_order_id IS NOT NULL AND failure IS NULL AND ended_at IS NOT NULL)),
    ADD CONSTRAINT payments_captured_has_its_moment CHECK ((status = 'CAPTURED') = (captured_at IS NOT NULL)),
    ADD CONSTRAINT payments_mismatch_says_what CHECK (
        num_nulls(mismatch, mismatch_paise, mismatch_currency, mismatch_at) IN (0, 4)
        AND (status <> 'MISMATCHED' OR mismatch IS NOT NULL)
        AND (mismatch IS NULL OR status IN ('MISMATCHED', 'CAPTURED')));
GRANT UPDATE (razorpay_payment_id, captured_at, mismatch, mismatch_paise, mismatch_currency, mismatch_at)
    ON payment.payments TO pk_app;

-- An attempt only moves on, along the moves below, and what was written about it stays.
DROP TRIGGER payments_end_once ON payment.payments;
DROP FUNCTION payment.payments_end_once();
CREATE FUNCTION payment.payments_only_move_on() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF (OLD.status, NEW.status) NOT IN (
            ('CREATING', 'CREATED'), ('CREATING', 'NOT_CREATED'),
            ('CREATED', 'AUTHORIZED'), ('CREATED', 'CAPTURED'), ('CREATED', 'MISMATCHED'),
            ('AUTHORIZED', 'CAPTURED'), ('AUTHORIZED', 'MISMATCHED'),
            ('MISMATCHED', 'CAPTURED'))
        OR (NEW.id, NEW.order_id, NEW.attempt, NEW.idempotency_key, NEW.amount_paise, NEW.currency, NEW.started_at)
            IS DISTINCT FROM
           (OLD.id, OLD.order_id, OLD.attempt, OLD.idempotency_key, OLD.amount_paise, OLD.currency, OLD.started_at)
        OR (OLD.status <> 'CREATING'
            AND (NEW.razorpay_order_id, NEW.ended_at) IS DISTINCT FROM (OLD.razorpay_order_id, OLD.ended_at))
        OR (OLD.mismatch IS NOT NULL
            AND (NEW.mismatch, NEW.mismatch_paise, NEW.mismatch_currency, NEW.mismatch_at)
                IS DISTINCT FROM (OLD.mismatch, OLD.mismatch_paise, OLD.mismatch_currency, OLD.mismatch_at)) THEN
        RAISE EXCEPTION 'attempt % may only move on, not from % to % (payments_only_move_on)',
            OLD.id, OLD.status, NEW.status
            USING ERRCODE = 'check_violation', CONSTRAINT = 'payments_only_move_on';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER payments_only_move_on BEFORE UPDATE ON payment.payments
    FOR EACH ROW EXECUTE FUNCTION payment.payments_only_move_on();
