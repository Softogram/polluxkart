-- Payments that hang (#143): the job payment_reconciliation watches every attempt that Razorpay could still pay, from
-- an hour after it began until Razorpay can no longer capture its money by itself. It asks Razorpay with no
-- transaction open, so it cannot hold the attempt's row while it asks. Instead it writes here when it looks at the
-- attempt next. A run takes an attempt by moving that moment past the time that one look can last, which is its
-- lease. Every watched attempt gets its row when a run begins, at minus infinity, and infinity once its watch ends.
CREATE TABLE payment.attempt_checks (
    attempt_id    uuid        PRIMARY KEY REFERENCES payment.payments (id),
    next_check_at timestamptz NOT NULL,
    -- The first look of the present stuck spell: Razorpay held money of exactly the amount that it had not taken, or
    -- gave no answer. Cleared by a look that hears of no such money.
    stuck_since   timestamptz,
    -- When the job gave the attempt up: Razorpay still called its money authorized or at work after it could no
    -- longer capture it by itself. From then on that money does not keep the order waiting.
    given_up_at   timestamptz,
    CONSTRAINT attempt_checks_given_up_ends CHECK (
        given_up_at IS NULL OR (next_check_at = 'infinity' AND stuck_since IS NULL))
);
-- The claim takes the earliest row that is due.
CREATE INDEX attempt_checks_due ON payment.attempt_checks (next_check_at);
-- Each run counts the attempts that are stuck.
CREATE INDEX attempt_checks_stuck ON payment.attempt_checks (attempt_id) WHERE stuck_since IS NOT NULL;
-- The shop writes and changes the moments, and never forgets an attempt: the row says that it was watched.
REVOKE DELETE, UPDATE ON payment.attempt_checks FROM pk_app;
GRANT UPDATE (next_check_at, stuck_since, given_up_at) ON payment.attempt_checks TO pk_app;

-- A watch that was given up never starts again, and its moment stays.
CREATE FUNCTION payment.attempt_checks_given_up_stays() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.given_up_at IS NOT NULL
        AND (NEW.next_check_at, NEW.stuck_since, NEW.given_up_at)
            IS DISTINCT FROM (OLD.next_check_at, OLD.stuck_since, OLD.given_up_at) THEN
        RAISE EXCEPTION 'attempt % was given up, and its watch stays ended (attempt_checks_given_up_stays)',
            OLD.attempt_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'attempt_checks_given_up_stays';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER attempt_checks_given_up_stays BEFORE UPDATE ON payment.attempt_checks
    FOR EACH ROW EXECUTE FUNCTION payment.attempt_checks_given_up_stays();

-- Each run finds the attempts that Razorpay could still pay and that have no row yet.
CREATE INDEX payments_watched ON payment.payments (started_at) WHERE status IN ('CREATED', 'AUTHORIZED', 'MISMATCHED');
