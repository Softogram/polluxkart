-- A shopper who deletes their account (#167) has no order that is not finished, and gets no new one meanwhile. The
-- deletion takes a promise here first, and every order that begins looks at it. Both hold the shopper's one row, so
-- one of the two comes first: an order that is being saved is seen by the deletion, or it is refused.

CREATE TABLE orders.leaving_shoppers (
    -- No foreign key, because identity is another service.
    user_id      uuid        PRIMARY KEY,
    -- Until when no order of theirs may begin. It ends by itself, so a deletion that stopped halfway leaves an account
    -- that can buy again. Minus infinity when nobody asked: the row is only the lock then.
    closed_until timestamptz NOT NULL DEFAULT '-infinity'
);
REVOKE DELETE ON orders.leaving_shoppers FROM pk_app;

-- The statuses of an order that is not finished: somebody waits for its money, its parcel or its return.
CREATE FUNCTION orders.is_under_way(status text) RETURNS boolean LANGUAGE sql IMMUTABLE AS $$
    SELECT status IN ('PENDING_PAYMENT', 'CONFIRMED', 'PACKED', 'SHIPPED', 'RETURN_REQUESTED')
$$;

-- It reads the computer's time and not the transaction's start, which may lie before the promise.
CREATE FUNCTION orders.not_of_a_leaving_shopper() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog AS $$
DECLARE
    closed timestamptz;
BEGIN
    INSERT INTO orders.leaving_shoppers (user_id) VALUES (NEW.user_id) ON CONFLICT (user_id) DO NOTHING;
    -- A promise waits for every order that holds this row, and every order waits for a promise. Orders share the row,
    -- so only the first ones of a shopper, which make it, wait for each other.
    SELECT closed_until INTO closed FROM orders.leaving_shoppers WHERE user_id = NEW.user_id FOR SHARE;
    IF closed > clock_timestamp() THEN
        RAISE EXCEPTION 'shopper % is deleting the account (orders_not_of_a_leaving_shopper)', NEW.user_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'orders_not_of_a_leaving_shopper';
    END IF;
    RETURN NEW;
END
$$;
REVOKE ALL ON FUNCTION orders.not_of_a_leaving_shopper() FROM PUBLIC;
CREATE TRIGGER orders_not_of_a_leaving_shopper BEFORE INSERT ON orders.orders
    FOR EACH ROW EXECUTE FUNCTION orders.not_of_a_leaving_shopper();
-- Such as a late payment that brings a cancelled order back, or a return that is asked for.
CREATE TRIGGER orders_not_again_of_a_leaving_shopper BEFORE UPDATE OF status ON orders.orders
    FOR EACH ROW WHEN (orders.is_under_way(NEW.status) AND NOT orders.is_under_way(OLD.status))
    EXECUTE FUNCTION orders.not_of_a_leaving_shopper();

-- A late payment of a cancelled order whose shopper is gone goes back, because nobody waits for the parcel.
ALTER TABLE orders.late_payments
    DROP CONSTRAINT late_payments_decision_known,
    ADD CONSTRAINT late_payments_decision_known CHECK (decision IN (
        'HELD_AGAIN', 'CAME_BACK', 'OUT_OF_STOCK', 'COUPON_GIVEN_BACK', 'CANCELLED_FIRST', 'PAID_ALREADY',
        'ACCOUNT_DELETED'));
