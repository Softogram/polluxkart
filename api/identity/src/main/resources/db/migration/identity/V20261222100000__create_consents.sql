-- What each shopper agreed to, which wording it was, and when. One row is one "yes" from its start to its
-- end. Saying yes again after stopping writes a new row, so the rows of a shopper are their whole history.
-- These rows are the shop's proof under the DPDP Act, so the database itself keeps them as they were.
CREATE TABLE identity.consents (
    id             uuid        PRIMARY KEY DEFAULT uuidv7(),
    user_id        uuid        NOT NULL REFERENCES identity.users (id) ON DELETE CASCADE,
    purpose        text        NOT NULL
        CONSTRAINT consents_purpose_known CHECK (purpose IN ('TERMS_AND_PRIVACY', 'MARKETING_EMAILS')),
    -- The version of the terms and the privacy policy that stood then, such as draft or 2027-01-15.
    policy_version text        NOT NULL
        CONSTRAINT consents_policy_version_form CHECK (policy_version ~ '^[a-z0-9][a-z0-9.-]{0,39}$'),
    granted_at     timestamptz NOT NULL,
    -- Empty while the yes holds.
    withdrawn_at   timestamptz
        CONSTRAINT consents_ends_after_start CHECK (withdrawn_at >= granted_at)
);

-- At most one yes of each purpose holds at a time, whatever happens at the same moment.
CREATE UNIQUE INDEX consents_one_open_uq ON identity.consents (user_id, purpose) WHERE withdrawn_at IS NULL;
CREATE INDEX consents_user_id_idx ON identity.consents (user_id, granted_at);

-- A row changes once at most: when its yes ends. Nothing else of it ever changes.
CREATE FUNCTION identity.consents_only_end() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.user_id IS DISTINCT FROM OLD.user_id
       OR NEW.purpose IS DISTINCT FROM OLD.purpose
       OR NEW.policy_version IS DISTINCT FROM OLD.policy_version
       OR NEW.granted_at IS DISTINCT FROM OLD.granted_at
       OR OLD.withdrawn_at IS NOT NULL
       OR NEW.withdrawn_at IS NULL THEN
        RAISE EXCEPTION 'a consent changes only once, when it ends'
            USING ERRCODE = 'check_violation', CONSTRAINT = 'consents_only_end';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER consents_only_end BEFORE UPDATE ON identity.consents
    FOR EACH ROW EXECUTE FUNCTION identity.consents_only_end();

-- The shop reads and adds rows, and writes only the end. It never deletes one: a deleted account takes its
-- rows along, which the database does for it.
REVOKE UPDATE, DELETE ON identity.consents FROM pk_app;
GRANT UPDATE (withdrawn_at) ON identity.consents TO pk_app;

-- The choices of the form wait with it for the link, and become records when the account begins.
ALTER TABLE identity.registrations
    ADD COLUMN asked_at timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN policy_version text NOT NULL DEFAULT 'draft',
    ADD COLUMN marketing_emails boolean NOT NULL DEFAULT false;

ALTER TABLE identity.registrations
    ALTER COLUMN asked_at DROP DEFAULT,
    ALTER COLUMN policy_version DROP DEFAULT,
    ALTER COLUMN marketing_emails DROP DEFAULT;
