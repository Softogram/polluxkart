-- The emails that the shop sends. Flyway has already created the schema, and pk_migrator owns it.
GRANT USAGE ON SCHEMA notification TO pk_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA notification GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO pk_app;

-- One row for each email: first as a list of what is still to be sent, then as a record that it was.
-- Writing the row is what makes an email certain, because a restart does not lose it.
CREATE TABLE notification.email_outbox (
    id                  uuid        PRIMARY KEY DEFAULT uuidv7(),
    -- What the email is about, such as order.placed/<id of the order>. Asking twice sends one email.
    dedupe_key          text        NOT NULL CONSTRAINT email_outbox_dedupe_key_uq UNIQUE,
    template            text        NOT NULL,
    -- The address and the finished text, encrypted, because a link to reset a password is among them.
    -- Nobody needs them once the email is sent, and they are erased at that moment.
    content             bytea,
    status              text        NOT NULL DEFAULT 'PENDING'
                        CONSTRAINT email_outbox_status_known CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
    attempts            integer     NOT NULL DEFAULT 0
                        CONSTRAINT email_outbox_attempts_not_negative CHECK (attempts >= 0),
    next_attempt_at     timestamptz NOT NULL,
    -- The name that the mail service gave to the email, to ask about it there.
    provider_message_id text,
    created_at          timestamptz NOT NULL,
    CONSTRAINT email_outbox_content_until_sent CHECK ((status = 'SENT') = (content IS NULL))
);

-- Nearly every row is sent, and the program looks for the others every few seconds.
CREATE INDEX email_outbox_pending_idx ON notification.email_outbox (next_attempt_at)
    WHERE status = 'PENDING';
