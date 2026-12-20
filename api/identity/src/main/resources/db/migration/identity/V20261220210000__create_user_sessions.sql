-- What somebody may do, and whether they may still sign in.
ALTER TABLE identity.users
    ADD COLUMN role   text NOT NULL DEFAULT 'CUSTOMER'
        CONSTRAINT users_role_ck CHECK (role IN ('CUSTOMER', 'ADMIN')),
    ADD COLUMN status text NOT NULL DEFAULT 'ACTIVE'
        CONSTRAINT users_status_ck CHECK (status IN ('ACTIVE', 'DISABLED'));

-- Everybody who is signed in, once for each browser. Signing out deletes the row. How long a session
-- lasts is in the program and not here, so a shorter limit also counts for those that exist already.
CREATE TABLE identity.user_sessions (
    id           uuid        PRIMARY KEY DEFAULT uuidv7(),
    user_id      uuid        NOT NULL REFERENCES identity.users (id) ON DELETE CASCADE,
    -- SHA-256 of what the browser holds in its cookie. The database never sees the cookie itself.
    token_hash   bytea       NOT NULL CONSTRAINT user_sessions_token_hash_uq UNIQUE,
    created_at   timestamptz NOT NULL,
    last_used_at timestamptz NOT NULL
);

CREATE INDEX user_sessions_user_id_idx ON identity.user_sessions (user_id);
