-- Coupons and their uses (#162). Flyway has already created the schema, and pk_migrator owns it.
GRANT USAGE ON SCHEMA promotion TO pk_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA promotion GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO pk_app;

-- One row for each code that admins hand out. Every amount is in paise, GST included, as the shopper pays it.
CREATE TABLE promotion.coupons (
    id                     uuid        PRIMARY KEY DEFAULT uuidv7(),
    -- Kept in capitals, so that a code is the same code in any letters, and never changes.
    code                   text        NOT NULL CONSTRAINT coupons_code_form CHECK (code ~ '^[A-Z0-9]{3,20}$')
                                       CONSTRAINT coupons_code_once UNIQUE,
    kind                   text        NOT NULL CONSTRAINT coupons_kind_known CHECK (kind IN ('PERCENT', 'FIXED')),
    -- A share of the goods, in whole percent, for PERCENT.
    percent                integer     CONSTRAINT coupons_percent_range CHECK (percent BETWEEN 1 AND 90),
    -- An amount off the goods, for FIXED: from 1 rupee to 1 lakh.
    amount_paise           bigint      CONSTRAINT coupons_amount_range CHECK (amount_paise BETWEEN 100 AND 10000000),
    -- The goods of an order must come to this much or more. Empty for no minimum.
    minimum_order_paise    bigint      CONSTRAINT coupons_minimum_order_range
                                       CHECK (minimum_order_paise BETWEEN 1 AND 100000000),
    -- The most that a PERCENT coupon takes off one order. Empty for no such limit.
    maximum_discount_paise bigint      CONSTRAINT coupons_maximum_discount_range
                                       CHECK (maximum_discount_paise BETWEEN 100 AND 10000000),
    -- It may be used from this moment, and before ends_at. Empty ends_at for no end.
    starts_at              timestamptz NOT NULL,
    ends_at                timestamptz,
    -- How many orders may use it at all, empty for no limit, and how many orders of one shopper.
    total_limit            integer     CONSTRAINT coupons_total_limit_range CHECK (total_limit BETWEEN 1 AND 1000000),
    per_shopper_limit      integer     NOT NULL CONSTRAINT coupons_per_shopper_limit_range
                                       CHECK (per_shopper_limit BETWEEN 1 AND 100),
    -- The uses that count: held for an order being placed, or used by an order. Only the trigger of
    -- coupon_redemptions changes it, so it always equals the number of those rows.
    uses                   integer     NOT NULL DEFAULT 0 CONSTRAINT coupons_uses_positive CHECK (uses >= 0),
    -- A paused coupon is refused at checkout. Orders that used it keep it.
    status                 text        NOT NULL DEFAULT 'ACTIVE'
                                       CONSTRAINT coupons_status_known CHECK (status IN ('ACTIVE', 'PAUSED')),
    created_at             timestamptz NOT NULL,
    -- Counts the changes of the form, so that an admin cannot undo what another one saved a moment before.
    version                bigint      NOT NULL DEFAULT 0,
    CONSTRAINT coupons_value_fits_kind CHECK (
        (kind = 'PERCENT' AND percent IS NOT NULL AND amount_paise IS NULL)
        OR (kind = 'FIXED' AND amount_paise IS NOT NULL AND percent IS NULL AND maximum_discount_paise IS NULL)),
    CONSTRAINT coupons_ends_after_start CHECK (ends_at IS NULL OR ends_at > starts_at),
    -- Many shoppers at once can never take more uses than the limit: the trigger below counts them here.
    CONSTRAINT coupons_uses_within_limit CHECK (total_limit IS NULL OR uses <= total_limit)
);
CREATE INDEX coupons_newest_first ON promotion.coupons (created_at DESC, id DESC);

-- The shop adds and changes coupons, never their uses, and deletes none: orders name them.
REVOKE INSERT, UPDATE, DELETE ON promotion.coupons FROM pk_app;
GRANT INSERT (code, kind, percent, amount_paise, minimum_order_paise, maximum_discount_paise, starts_at, ends_at,
              total_limit, per_shopper_limit, status, created_at) ON promotion.coupons TO pk_app;
-- Also what SELECT ... FOR UPDATE needs.
GRANT UPDATE (kind, percent, amount_paise, minimum_order_paise, maximum_discount_paise, starts_at, ends_at,
              total_limit, per_shopper_limit, status, version) ON promotion.coupons TO pk_app;

-- One row for each order that took a coupon: held while the order is being placed, used once it is saved, and
-- released when the order failed, was cancelled, or never came.
CREATE TABLE promotion.coupon_redemptions (
    -- An order takes one coupon at most, so placing it twice can never take two uses.
    order_id       uuid        PRIMARY KEY,
    coupon_id      uuid        NOT NULL REFERENCES promotion.coupons (id),
    user_id        uuid        NOT NULL,
    -- What the coupon took off the order's goods.
    discount_paise bigint      NOT NULL CONSTRAINT coupon_redemptions_discount_positive CHECK (discount_paise >= 0),
    status         text        NOT NULL DEFAULT 'HELD'
                               CONSTRAINT coupon_redemptions_status_known CHECK (status IN ('HELD', 'USED', 'RELEASED')),
    -- A use still held after this moment belongs to an order that was never saved, and the sweeper gives it back.
    held_until     timestamptz NOT NULL,
    redeemed_at    timestamptz NOT NULL,
    released_at    timestamptz,
    CONSTRAINT coupon_redemptions_released_when CHECK ((status = 'RELEASED') = (released_at IS NOT NULL)),
    CONSTRAINT coupon_redemptions_held_after CHECK (held_until > redeemed_at)
);
-- How many uses a shopper has of one coupon.
CREATE INDEX coupon_redemptions_of_a_shopper ON promotion.coupon_redemptions (coupon_id, user_id)
    WHERE status <> 'RELEASED';
-- What the sweeper looks for.
CREATE INDEX coupon_redemptions_held ON promotion.coupon_redemptions (held_until) WHERE status = 'HELD';

-- A use is born held, and moves on only by its status. Nobody rewrites it, and nothing deletes it.
REVOKE INSERT, UPDATE, DELETE ON promotion.coupon_redemptions FROM pk_app;
GRANT INSERT (order_id, coupon_id, user_id, discount_paise, held_until, redeemed_at)
    ON promotion.coupon_redemptions TO pk_app;
GRANT UPDATE (status, released_at) ON promotion.coupon_redemptions TO pk_app;

-- Counts a new use on its coupon, after the row is in, so that a refused row counts nothing. The update holds the
-- coupon's row until the end of the transaction, so the count of the shopper below sees every other use. It runs
-- with the rights of pk_migrator, because the shop has no right to change the count itself.
CREATE FUNCTION promotion.count_new_use() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog AS $$
DECLARE
    most integer;
    theirs integer;
BEGIN
    IF NEW.status <> 'HELD' THEN
        RAISE EXCEPTION 'a use of a coupon is born held (coupon_redemptions_born_held)'
            USING ERRCODE = 'check_violation', CONSTRAINT = 'coupon_redemptions_born_held';
    END IF;
    -- The total limit is the rule coupons_uses_within_limit, which refuses this update.
    UPDATE promotion.coupons SET uses = uses + 1 WHERE id = NEW.coupon_id RETURNING per_shopper_limit INTO most;
    SELECT count(*) INTO theirs FROM promotion.coupon_redemptions
     WHERE coupon_id = NEW.coupon_id AND user_id = NEW.user_id AND status <> 'RELEASED';
    IF theirs > most THEN
        RAISE EXCEPTION 'the shopper used the coupon as often as it allows (coupon_redemptions_per_shopper)'
            USING ERRCODE = 'check_violation', CONSTRAINT = 'coupon_redemptions_per_shopper';
    END IF;
    RETURN NULL;
END
$$;
REVOKE ALL ON FUNCTION promotion.count_new_use() FROM PUBLIC;
CREATE TRIGGER coupon_redemptions_count AFTER INSERT ON promotion.coupon_redemptions
    FOR EACH ROW EXECUTE FUNCTION promotion.count_new_use();

-- A use moves one way: held to used or released, used to released. A release gives the use back to its coupon.
CREATE FUNCTION promotion.move_use() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog AS $$
BEGIN
    IF OLD.status = NEW.status THEN
        RETURN NULL;
    END IF;
    IF NOT ((OLD.status = 'HELD' AND NEW.status IN ('USED', 'RELEASED'))
            OR (OLD.status = 'USED' AND NEW.status = 'RELEASED')) THEN
        RAISE EXCEPTION 'a use of a coupon cannot move from % to % (coupon_redemptions_one_way)', OLD.status, NEW.status
            USING ERRCODE = 'check_violation', CONSTRAINT = 'coupon_redemptions_one_way';
    END IF;
    IF NEW.status = 'RELEASED' THEN
        UPDATE promotion.coupons SET uses = uses - 1 WHERE id = NEW.coupon_id;
    END IF;
    RETURN NULL;
END
$$;
REVOKE ALL ON FUNCTION promotion.move_use() FROM PUBLIC;
CREATE TRIGGER coupon_redemptions_move AFTER UPDATE ON promotion.coupon_redemptions
    FOR EACH ROW EXECUTE FUNCTION promotion.move_use();
