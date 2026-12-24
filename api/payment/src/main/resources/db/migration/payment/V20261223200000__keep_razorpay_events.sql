-- Razorpay's messages to the shop (#140): each one whose signature fits, once, exactly as it came. A message whose
-- signature does not fit is never written here, so that a stranger cannot fill the table.
CREATE TABLE payment.payment_events (
    id                  uuid        PRIMARY KEY DEFAULT uuidv7(),
    -- The header X-Razorpay-Event-Id, which a repeat of the message carries too. NULL when it was missing or of
    -- another form: the hash of the bytes keeps such a message once all the same.
    razorpay_event_id   text        CONSTRAINT payment_events_event_id_form CHECK (razorpay_event_id ~ '^evt_[A-Za-z0-9]{14}$')
                                    CONSTRAINT payment_events_event_id_once UNIQUE,
    -- Razorpay's name of the event, such as payment.captured. NULL when the body could not be read.
    event               text        CONSTRAINT payment_events_event_form
                                    CHECK (event ~ '^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$' AND length(event) <= 64),
    -- The exact bytes, never only jsonb, which orders the keys anew: the signature fits these bytes and no others.
    -- At most what BodyLimitFilter lets in. Empty only for a signed message that is UNREADABLE.
    body                bytea       NOT NULL CONSTRAINT payment_events_body_size CHECK (octet_length(body) <= 131072),
    -- Worked out here, so that it cannot be wrong. The event id stands in a header that the signature does not
    -- cover, so this keeps a message once also when somebody changed its header on the way.
    body_sha256         bytea       GENERATED ALWAYS AS (sha256(body)) STORED CONSTRAINT payment_events_body_once UNIQUE,
    -- What the message names, when it names a payment of Razorpay's form.
    razorpay_payment_id text        CONSTRAINT payment_events_payment_form CHECK (razorpay_payment_id ~ '^pay_[A-Za-z0-9]{14}$'),
    razorpay_order_id   text        CONSTRAINT payment_events_order_form CHECK (razorpay_order_id ~ '^order_[A-Za-z0-9]{14}$'),
    received_at         timestamptz NOT NULL,
    -- Empty while the listener payment.settle_razorpay_event is at work or waits to try again.
    outcome             text        CONSTRAINT payment_events_outcome_known
                                    CHECK (outcome IN ('SETTLED', 'NOT_OURS', 'KEPT', 'UNREADABLE')),
    handled_at          timestamptz,
    CONSTRAINT payment_events_outcome_has_its_moment CHECK ((outcome IS NULL) = (handled_at IS NULL))
);
-- The messages of one attempt, for the shopper's copy of their data (#166) and for #143.
CREATE INDEX payment_events_of_an_order ON payment.payment_events (razorpay_order_id)
    WHERE razorpay_order_id IS NOT NULL;

-- pk_app adds messages, reads them, and writes once what became of each. It deletes only old ones, below.
REVOKE UPDATE ON payment.payment_events FROM pk_app;
GRANT UPDATE (outcome, handled_at) ON payment.payment_events TO pk_app;

-- What came stays as it came, and what became of it is written once.
CREATE FUNCTION payment.payment_events_keep_what_came() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.outcome IS NOT NULL
        OR (NEW.id, NEW.razorpay_event_id, NEW.event, NEW.body, NEW.razorpay_payment_id, NEW.razorpay_order_id,
            NEW.received_at)
            IS DISTINCT FROM
           (OLD.id, OLD.razorpay_event_id, OLD.event, OLD.body, OLD.razorpay_payment_id, OLD.razorpay_order_id,
            OLD.received_at) THEN
        RAISE EXCEPTION 'message % stays as it came, and its outcome is written once (payment_events_keep_what_came)',
            OLD.id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'payment_events_keep_what_came';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER payment_events_keep_what_came BEFORE UPDATE ON payment.payment_events
    FOR EACH ROW EXECUTE FUNCTION payment.payment_events_keep_what_came();

-- A message can hold the shopper's email address, phone number and UPI address, so the job payment_event_cleanup
-- deletes it after 90 days. Never earlier, by the database's own clock, whatever the clock of the program says.
CREATE FUNCTION payment.payment_events_forget_late() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.received_at >= now() - interval '90 days' THEN
        RAISE EXCEPTION 'message % is kept for 90 days (payment_events_forget_late)', OLD.id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'payment_events_forget_late';
    END IF;
    RETURN OLD;
END $$;
CREATE TRIGGER payment_events_forget_late BEFORE DELETE ON payment.payment_events
    FOR EACH ROW EXECUTE FUNCTION payment.payment_events_forget_late();
