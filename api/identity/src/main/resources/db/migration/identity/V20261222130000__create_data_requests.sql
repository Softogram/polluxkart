-- Each time a shopper asked for a copy of their data (#166), and how it was answered. The file itself is
-- never stored: it is made while the shopper waits. These rows are the shop's proof that it answered, so the
-- database itself keeps them as they were. #167 adds the kind DELETE.
CREATE TABLE identity.data_requests (
    id          uuid        PRIMARY KEY DEFAULT uuidv7(),
    user_id     uuid        NOT NULL REFERENCES identity.users (id) ON DELETE CASCADE,
    kind        text        NOT NULL
        CONSTRAINT data_requests_kind_known CHECK (kind IN ('EXPORT')),
    -- STARTED while the file is being made, then DONE or FAILED.
    status      text        NOT NULL
        CONSTRAINT data_requests_status_known CHECK (status IN ('STARTED', 'DONE', 'FAILED')),
    asked_at    timestamptz NOT NULL,
    -- When it was made or failed. Empty while it is being made.
    answered_at timestamptz
        CONSTRAINT data_requests_answered_after_asked CHECK (answered_at >= asked_at),
    CONSTRAINT data_requests_answered_once_over CHECK ((status = 'STARTED') = (answered_at IS NULL))
);

-- What a shopper asked today, and the list of their requests.
CREATE INDEX data_requests_user_id_idx ON identity.data_requests (user_id, asked_at);

-- A row changes once at most: when it is answered. Nothing else of it ever changes.
CREATE FUNCTION identity.data_requests_only_answer() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.user_id IS DISTINCT FROM OLD.user_id
       OR NEW.kind IS DISTINCT FROM OLD.kind
       OR NEW.asked_at IS DISTINCT FROM OLD.asked_at
       OR OLD.status <> 'STARTED'
       OR NEW.status = 'STARTED' THEN
        RAISE EXCEPTION 'a data request changes only once, when it is answered'
            USING ERRCODE = 'check_violation', CONSTRAINT = 'data_requests_only_answer';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER data_requests_only_answer BEFORE UPDATE ON identity.data_requests
    FOR EACH ROW EXECUTE FUNCTION identity.data_requests_only_answer();

-- The shop reads and adds rows, and writes only the answer. It never deletes one: a deleted account takes its
-- rows along, which the database does for it.
REVOKE UPDATE, DELETE ON identity.data_requests FROM pk_app;
GRANT UPDATE (status, answered_at) ON identity.data_requests TO pk_app;
