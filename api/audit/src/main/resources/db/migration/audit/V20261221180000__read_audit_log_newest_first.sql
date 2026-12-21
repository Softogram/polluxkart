-- Admins read the log the newest first, and each page goes on from the last entry of the page before.
-- The id decides between two entries of the same moment, so no entry is shown twice or left out.
CREATE INDEX audit_log_newest ON audit.audit_log (happened_at DESC, id DESC);

-- Everything that was done to one thing, such as an account or a product.
CREATE INDEX audit_log_subject ON audit.audit_log (subject, happened_at DESC, id DESC)
    WHERE subject IS NOT NULL;

-- Everything that one admin or shopper did.
CREATE INDEX audit_log_actor ON audit.audit_log (actor_id, happened_at DESC, id DESC)
    WHERE actor_id IS NOT NULL;
