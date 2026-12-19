-- A link to choose a new password, until it is used or over. Using one deletes all of that user.
CREATE TABLE identity.password_resets (
    id         uuid        PRIMARY KEY DEFAULT uuidv7(),
    user_id    uuid        NOT NULL REFERENCES identity.users (id) ON DELETE CASCADE,
    -- SHA-256 of the secret part of the link. The secret itself is only in the email.
    token_hash bytea       NOT NULL CONSTRAINT password_resets_token_hash_uq UNIQUE,
    expires_at timestamptz NOT NULL
);

CREATE INDEX password_resets_user_id_idx ON identity.password_resets (user_id);
CREATE INDEX password_resets_expires_at_idx ON identity.password_resets (expires_at);
