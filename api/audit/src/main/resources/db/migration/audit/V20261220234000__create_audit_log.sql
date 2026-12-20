-- Who did what, and when. Flyway has already created the schema, and pk_migrator owns it.
-- The shop may read and add. It has no right to change or delete, so nobody can rewrite history with it.
GRANT USAGE ON SCHEMA audit TO pk_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA audit GRANT SELECT, INSERT ON TABLES TO pk_app;

CREATE TABLE audit.audit_log (
    id          uuid        PRIMARY KEY,
    happened_at timestamptz NOT NULL,
    actor       text        NOT NULL CONSTRAINT audit_log_actor_known
                CHECK (actor IN ('ADMIN', 'CUSTOMER', 'STRANGER', 'SHOP', 'OPERATOR')),
    actor_id    uuid,
    action      text        NOT NULL,
    -- The id of what it was done to. Only an id, so that it can be kept when a shopper deletes their account.
    subject     text,
    -- A list of fields, each with its value before and after.
    changes     jsonb       NOT NULL,
    -- Leads to the log lines of the request.
    request_id  text,
    CONSTRAINT audit_log_actor_named CHECK ((actor IN ('ADMIN', 'CUSTOMER')) = (actor_id IS NOT NULL))
);
