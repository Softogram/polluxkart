-- Accounts. Flyway has already created the schema, and pk_migrator owns it.
GRANT USAGE ON SCHEMA identity TO pk_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA identity GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO pk_app;

-- Everybody with an account. A row comes to be only once its owner has shown that the address is theirs,
-- so every address in this table is a confirmed one.
CREATE TABLE identity.users (
    id            uuid        PRIMARY KEY DEFAULT uuidv7(),
    email         citext      NOT NULL CONSTRAINT users_email_uq UNIQUE,
    password_hash text        NOT NULL,
    created_at    timestamptz NOT NULL
);

-- Somebody who filled in the form and has not yet used the link that we sent. It is not an account: it
-- cannot sign in, and it is deleted when the link ends. Each has a link and a password of its own, so a
-- stranger who enters somebody else's address changes nothing for that person.
CREATE TABLE identity.registrations (
    id            uuid        PRIMARY KEY DEFAULT uuidv7(),
    email         citext      NOT NULL,
    password_hash text        NOT NULL,
    -- SHA-256 of the secret part of the link. The secret itself is only in the email.
    token_hash    bytea       NOT NULL CONSTRAINT registrations_token_hash_uq UNIQUE,
    expires_at    timestamptz NOT NULL
);

CREATE INDEX registrations_email_idx ON identity.registrations (email);
CREATE INDEX registrations_expires_at_idx ON identity.registrations (expires_at);
