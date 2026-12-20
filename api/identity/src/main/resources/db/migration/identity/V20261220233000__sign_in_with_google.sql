-- Somebody who signs in with Google needs no password here.
ALTER TABLE identity.users ALTER COLUMN password_hash DROP NOT NULL;

-- Google's number for this person. We never look for them by their address again, because that can change.
ALTER TABLE identity.users
    ADD COLUMN google_subject text CONSTRAINT users_google_subject_uq UNIQUE;
