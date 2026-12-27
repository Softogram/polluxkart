-- A shopper deletes their account (#167). The row stays with its number, because orders and invoices name it for
-- 8 years, and it says nothing about anybody any more. Everything else that identity knows of the shopper goes in
-- the same moment, by the database itself, so that no way to delete an account can forget a table.

ALTER TABLE identity.users
    ALTER COLUMN email DROP NOT NULL,
    ADD COLUMN deleted_at timestamptz,
    DROP CONSTRAINT users_status_ck,
    ADD CONSTRAINT users_status_ck CHECK (status IN ('ACTIVE', 'DISABLED', 'DELETED')),
    ADD CONSTRAINT users_deleted_keep_nothing CHECK (
        CASE WHEN status = 'DELETED'
             THEN email IS NULL AND name IS NULL AND password_hash IS NULL AND google_subject IS NULL
                  AND role = 'CUSTOMER' AND deleted_at IS NOT NULL
             ELSE email IS NOT NULL AND deleted_at IS NULL
        END);

-- What hangs on the account goes with it. It runs with the rights of the tables' owner, because the shop's login may
-- not delete a record of consent, and still may not. The requests for a copy or a deletion stay: they say what was
-- asked and answered, and name nobody any more.
CREATE FUNCTION identity.users_take_along() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog AS $$
BEGIN
    DELETE FROM identity.user_sessions WHERE user_id = NEW.id;
    DELETE FROM identity.password_resets WHERE user_id = NEW.id;
    DELETE FROM identity.authenticators WHERE user_id = NEW.id;
    DELETE FROM identity.addresses WHERE user_id = NEW.id;
    DELETE FROM identity.consents WHERE user_id = NEW.id;
    RETURN NULL;
END
$$;
REVOKE ALL ON FUNCTION identity.users_take_along() FROM PUBLIC;
CREATE TRIGGER users_take_along AFTER UPDATE OF status ON identity.users
    FOR EACH ROW WHEN (NEW.status = 'DELETED' AND OLD.status <> 'DELETED')
    EXECUTE FUNCTION identity.users_take_along();

-- A deleted account never changes again, and never comes back.
CREATE FUNCTION identity.users_deleted_is_final() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'account % is deleted (users_deleted_is_final)', OLD.id
        USING ERRCODE = 'check_violation', CONSTRAINT = 'users_deleted_is_final';
END
$$;
CREATE TRIGGER users_deleted_is_final BEFORE UPDATE ON identity.users
    FOR EACH ROW WHEN (OLD.status = 'DELETED') EXECUTE FUNCTION identity.users_deleted_is_final();

-- Nothing new for a deleted account, such as an address from a request that began before the deletion. The hold makes
-- the two take turns: a deletion waits for a row that is being written and deletes it, and a row that comes second
-- waits here and is refused. It is the weakest hold, so other changes of the account go on meanwhile.
CREATE FUNCTION identity.nothing_for_a_deleted_account() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    now_is text;
BEGIN
    SELECT status INTO now_is FROM identity.users WHERE id = NEW.user_id FOR KEY SHARE;
    IF now_is = 'DELETED' THEN
        RAISE EXCEPTION 'account % is deleted (users_deleted_is_final)', NEW.user_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'users_deleted_is_final';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER nothing_for_a_deleted_account BEFORE INSERT ON identity.user_sessions
    FOR EACH ROW EXECUTE FUNCTION identity.nothing_for_a_deleted_account();
CREATE TRIGGER nothing_for_a_deleted_account BEFORE INSERT ON identity.password_resets
    FOR EACH ROW EXECUTE FUNCTION identity.nothing_for_a_deleted_account();
CREATE TRIGGER nothing_for_a_deleted_account BEFORE INSERT ON identity.authenticators
    FOR EACH ROW EXECUTE FUNCTION identity.nothing_for_a_deleted_account();
CREATE TRIGGER nothing_for_a_deleted_account BEFORE INSERT ON identity.addresses
    FOR EACH ROW EXECUTE FUNCTION identity.nothing_for_a_deleted_account();
CREATE TRIGGER nothing_for_a_deleted_account BEFORE INSERT ON identity.consents
    FOR EACH ROW EXECUTE FUNCTION identity.nothing_for_a_deleted_account();
CREATE TRIGGER nothing_for_a_deleted_account BEFORE INSERT ON identity.data_requests
    FOR EACH ROW EXECUTE FUNCTION identity.nothing_for_a_deleted_account();

-- The shop's proof that a deletion was asked and done.
ALTER TABLE identity.data_requests
    DROP CONSTRAINT data_requests_kind_known,
    ADD CONSTRAINT data_requests_kind_known CHECK (kind IN ('EXPORT', 'DELETE'));

-- Where the last email goes, "your account is deleted". The event that asks for it may not carry an address, because
-- events are kept for 30 days. A row is here for some moments, until the email is written down.
CREATE TABLE identity.farewells (
    user_id    uuid        PRIMARY KEY REFERENCES identity.users (id) ON DELETE CASCADE,
    email      citext      NOT NULL,
    created_at timestamptz NOT NULL
);
CREATE INDEX farewells_created_at_idx ON identity.farewells (created_at);
REVOKE UPDATE ON identity.farewells FROM pk_app;
