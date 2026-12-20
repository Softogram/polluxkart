-- The pattern every service's first migration follows. MigrationsTest proves that it works.
GRANT USAGE ON SCHEMA sample TO pk_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA sample GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO pk_app;

CREATE TABLE sample.things (
    id   uuid PRIMARY KEY DEFAULT uuidv7(),
    name text NOT NULL
);

-- Append-only: the shop may add rows and never change or delete them.
CREATE TABLE sample.history (
    id   uuid PRIMARY KEY DEFAULT uuidv7(),
    note text NOT NULL
);
REVOKE UPDATE, DELETE ON sample.history FROM pk_app;
