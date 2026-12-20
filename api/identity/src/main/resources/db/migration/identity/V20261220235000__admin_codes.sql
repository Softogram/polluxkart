-- The app on an admin's phone that shows a new code every 30 seconds.
CREATE TABLE identity.authenticators (
    user_id    uuid        PRIMARY KEY REFERENCES identity.users (id) ON DELETE CASCADE,
    -- The app knows it too. Encrypted, because whoever can read it can make the codes.
    app_key    bytea       NOT NULL,
    -- Which half minute the last code was for, because no code is taken twice. Null until the first one
    -- shows that the app is set up.
    last_step  bigint,
    created_at timestamptz NOT NULL
);

-- Whether a code was entered after the password. It means something for admins only.
ALTER TABLE identity.user_sessions ADD COLUMN code_entered boolean NOT NULL DEFAULT false;
