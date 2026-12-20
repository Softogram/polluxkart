-- Addresses that get no email from us any more, because the mailbox does not exist or its owner called an
-- email of ours spam. Amazon stops a sender who goes on writing to them.
CREATE TABLE notification.email_suppressions (
    email      citext      PRIMARY KEY,
    reason     text        NOT NULL
               CONSTRAINT email_suppressions_reason_known CHECK (reason IN ('BOUNCE', 'COMPLAINT')),
    created_at timestamptz NOT NULL
);

-- SUPPRESSED is an email that we did not send for that reason. Nobody needs its text any more.
ALTER TABLE notification.email_outbox
    DROP CONSTRAINT email_outbox_status_known,
    DROP CONSTRAINT email_outbox_content_until_sent,
    ADD CONSTRAINT email_outbox_status_known
        CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'SUPPRESSED')),
    ADD CONSTRAINT email_outbox_content_until_over
        CHECK ((status IN ('SENT', 'SUPPRESSED')) = (content IS NULL));
