-- Orders (#133): one order for each attempt of a shopper, with its stock held before it is saved, and every amount,
-- name and picture copied as it was sold. The default privileges of the first migration of this schema give pk_app
-- every right on a new table; each table below takes back what the running shop must never do.

-- The running numbers of orders. An order number is PK, the year and month in India, a dash and this number. It never
-- starts again and may skip a number, because it is no invoice number.
CREATE SEQUENCE orders.order_numbers AS bigint START 1;
GRANT USAGE ON SEQUENCE orders.order_numbers TO pk_app;

-- One row for each attempt of a shopper to place an order: one press of "Place order", with every repeat of it. The
-- row is what keeps two runs of one attempt from making two orders.
CREATE TABLE orders.attempts (
    user_id         uuid        NOT NULL,
    -- Made by the page once for the attempt, and sent in the header Idempotency-Key.
    idempotency_key uuid        NOT NULL,
    -- SHA-256 of the body, so that the same key with another body is refused.
    fingerprint     text        NOT NULL CONSTRAINT attempts_fingerprint_form CHECK (fingerprint ~ '^[0-9a-f]{64}$'),
    state           text        NOT NULL CONSTRAINT attempts_state_known CHECK (state IN ('PLACING', 'PLACED', 'STOPPED')),
    -- The order that the current run saves, and the key of the reservation that it holds. A new run takes new ones.
    order_id        uuid        NOT NULL DEFAULT uuidv7() CONSTRAINT attempts_order_once UNIQUE,
    reservation_key uuid        NOT NULL DEFAULT gen_random_uuid() CONSTRAINT attempts_reservation_key_once UNIQUE,
    -- When the current run began. A run that never ended counts as dead after a minute.
    started_at      timestamptz NOT NULL,
    PRIMARY KEY (user_id, idempotency_key)
);
REVOKE DELETE, UPDATE ON orders.attempts FROM pk_app;
GRANT UPDATE (state, order_id, reservation_key, started_at) ON orders.attempts TO pk_app;

-- An attempt that placed its order is done: nothing may change it again, so no second run can save a second order.
CREATE FUNCTION orders.attempts_placed_stays() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.state = 'PLACED' THEN
        RAISE EXCEPTION 'attempt of order % is placed and stays so (attempts_placed_stays)', OLD.order_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'attempts_placed_stays';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER attempts_placed_stays BEFORE UPDATE ON orders.attempts
    FOR EACH ROW EXECUTE FUNCTION orders.attempts_placed_stays();

-- One row for each order. Every amount is in paise, GST included where it says so, as the checkout quote worked it
-- out when the order was placed.
CREATE TABLE orders.orders (
    -- Given by the attempt, before the stock is held, so that the reservation names it.
    id                     uuid        PRIMARY KEY,
    number                 text        NOT NULL CONSTRAINT orders_number_once UNIQUE
                                       CONSTRAINT orders_number_form CHECK (number ~ '^PK[0-9]{4}-[0-9]{5,}$'),
    user_id                uuid        NOT NULL,
    status                 text        NOT NULL CONSTRAINT orders_status_known CHECK (status IN (
                                           'PENDING_PAYMENT', 'CONFIRMED', 'PACKED', 'SHIPPED', 'DELIVERED', 'RTO',
                                           'RETURN_REQUESTED', 'RETURNED', 'CANCELLED')),
    payment_method         text        NOT NULL CONSTRAINT orders_payment_method_known
                                       CHECK (payment_method IN ('ONLINE', 'CASH_ON_DELIVERY')),
    payment_status         text        NOT NULL CONSTRAINT orders_payment_status_known CHECK (payment_status IN (
                                           'AWAITING', 'CAPTURED', 'FAILED', 'COD_PENDING', 'COD_COLLECTED',
                                           'REFUND_PENDING', 'REFUNDED')),
    -- The stock that inventory holds for the order. Commit, release and consume name it.
    reservation_id         uuid        NOT NULL CONSTRAINT orders_reservation_once UNIQUE,
    units                  integer     NOT NULL CONSTRAINT orders_units_range CHECK (units BETWEEN 1 AND 500),
    -- The lines at their prices, before any discount.
    goods_paise            bigint      NOT NULL CONSTRAINT orders_goods_positive CHECK (goods_paise > 0),
    discount_paise         bigint      NOT NULL CONSTRAINT orders_discount_range
                                       CHECK (discount_paise BETWEEN 0 AND goods_paise),
    -- The delivery fee and the GST inside it.
    delivery_fee_paise     bigint      NOT NULL CONSTRAINT orders_delivery_fee_range CHECK (delivery_fee_paise >= 0),
    delivery_taxable_paise bigint      NOT NULL CHECK (delivery_taxable_paise >= 0),
    delivery_cgst_paise    bigint      NOT NULL CHECK (delivery_cgst_paise >= 0),
    delivery_sgst_paise    bigint      NOT NULL CHECK (delivery_sgst_paise >= 0),
    delivery_igst_paise    bigint      NOT NULL CHECK (delivery_igst_paise >= 0),
    -- What the shopper pays, and the value and the GST inside it, of the lines and the fee together.
    total_paise            bigint      NOT NULL,
    taxable_paise          bigint      NOT NULL CHECK (taxable_paise >= 0),
    cgst_paise             bigint      NOT NULL CHECK (cgst_paise >= 0),
    sgst_paise             bigint      NOT NULL CHECK (sgst_paise >= 0),
    igst_paise             bigint      NOT NULL CHECK (igst_paise >= 0),
    -- CGST and SGST inside one state, IGST between two.
    supply                 text        NOT NULL CONSTRAINT orders_supply_known
                                       CHECK (supply IN ('WITHIN_STATE', 'BETWEEN_STATES')),
    place_of_supply        text        NOT NULL CONSTRAINT orders_place_of_supply_form CHECK (place_of_supply ~ '^[A-Z_]+$'),
    shop_state             text        NOT NULL CONSTRAINT orders_shop_state_form CHECK (shop_state ~ '^[A-Z_]+$'),
    -- The address as it was, because the shopper may change or delete theirs at any time.
    deliver_to             text        NOT NULL,
    phone                  text        NOT NULL CONSTRAINT orders_phone_form CHECK (phone ~ '^[6-9][0-9]{9}$'),
    line1                  text        NOT NULL,
    line2                  text,
    landmark               text,
    city                   text        NOT NULL,
    state                  text        NOT NULL CONSTRAINT orders_state_form CHECK (state ~ '^[A-Z_]+$'),
    pincode                text        NOT NULL CONSTRAINT orders_pincode_form CHECK (pincode ~ '^[1-9][0-9]{5}$'),
    -- What the directory named for the pincode, and the days that the checkout promised.
    district               text        NOT NULL,
    fewest_days            integer     NOT NULL,
    most_days              integer     NOT NULL,
    placed_at              timestamptz NOT NULL,
    -- Counts the changes of the status, so that two cannot overwrite each other (#146).
    version                bigint      NOT NULL DEFAULT 0,
    CONSTRAINT orders_total_adds_up CHECK (total_paise = goods_paise - discount_paise + delivery_fee_paise),
    CONSTRAINT orders_tax_adds_up CHECK (total_paise = taxable_paise + cgst_paise + sgst_paise + igst_paise),
    CONSTRAINT orders_delivery_fee_adds_up CHECK (
        delivery_fee_paise = delivery_taxable_paise + delivery_cgst_paise + delivery_sgst_paise + delivery_igst_paise),
    CONSTRAINT orders_tax_fits_supply CHECK (
        (supply = 'WITHIN_STATE' AND igst_paise = 0 AND delivery_igst_paise = 0)
        OR (supply = 'BETWEEN_STATES' AND cgst_paise = 0 AND sgst_paise = 0
            AND delivery_cgst_paise = 0 AND delivery_sgst_paise = 0)),
    CONSTRAINT orders_days_range CHECK (1 <= fewest_days AND fewest_days <= most_days AND most_days <= 30),
    CONSTRAINT orders_status_fits_payment CHECK (
        (payment_method = 'ONLINE' AND payment_status IN ('AWAITING', 'CAPTURED', 'FAILED', 'REFUND_PENDING', 'REFUNDED'))
        OR (payment_method = 'CASH_ON_DELIVERY'
            AND payment_status IN ('COD_PENDING', 'COD_COLLECTED', 'REFUND_PENDING', 'REFUNDED')))
);
CREATE INDEX orders_of_a_shopper ON orders.orders (user_id, placed_at DESC);
-- The shop moves an order from status to status (#146), and never changes what was sold, nor deletes it.
REVOKE DELETE, UPDATE ON orders.orders FROM pk_app;
GRANT UPDATE (status, payment_status, version) ON orders.orders TO pk_app;

-- One row for each line of an order, in the order of the cart, as it was sold.
CREATE TABLE orders.order_items (
    order_id         uuid     NOT NULL REFERENCES orders.orders (id),
    position         smallint NOT NULL CONSTRAINT order_items_position_range CHECK (position BETWEEN 1 AND 50),
    sku_id           uuid     NOT NULL,
    slug             text     NOT NULL,
    name             text     NOT NULL,
    brand            text     NOT NULL,
    -- Such as "Black, 128 GB". Empty for a product with one version.
    choices          text     NOT NULL,
    -- The picture that the checkout showed: the addresses of its files, which never change, and its words.
    picture          jsonb,
    hsn_code         text     NOT NULL CONSTRAINT order_items_hsn_code_form CHECK (hsn_code ~ '^([0-9]{2}){2,4}$'),
    gst_rate_bps     integer  NOT NULL CONSTRAINT order_items_gst_rate_range CHECK (gst_rate_bps BETWEEN 0 AND 4000),
    mrp_paise        bigint   NOT NULL,
    unit_price_paise bigint   NOT NULL CONSTRAINT order_items_price_positive CHECK (unit_price_paise > 0),
    quantity         integer  NOT NULL CONSTRAINT order_items_quantity_range CHECK (quantity BETWEEN 1 AND 10),
    amount_paise     bigint   NOT NULL,
    discount_paise   bigint   NOT NULL CHECK (discount_paise >= 0),
    taxable_paise    bigint   NOT NULL CHECK (taxable_paise >= 0),
    cgst_paise       bigint   NOT NULL CHECK (cgst_paise >= 0),
    sgst_paise       bigint   NOT NULL CHECK (sgst_paise >= 0),
    igst_paise       bigint   NOT NULL CHECK (igst_paise >= 0),
    PRIMARY KEY (order_id, position),
    CONSTRAINT order_items_version_once UNIQUE (order_id, sku_id),
    CONSTRAINT order_items_price_within_mrp CHECK (unit_price_paise <= mrp_paise),
    CONSTRAINT order_items_amount_adds_up CHECK (amount_paise = unit_price_paise * quantity),
    CONSTRAINT order_items_discount_within_amount CHECK (discount_paise <= amount_paise),
    CONSTRAINT order_items_tax_adds_up CHECK (
        taxable_paise + cgst_paise + sgst_paise + igst_paise = amount_paise - discount_paise),
    CONSTRAINT order_items_one_kind_of_gst CHECK (igst_paise = 0 OR (cgst_paise = 0 AND sgst_paise = 0))
);
REVOKE DELETE, UPDATE ON orders.order_items FROM pk_app;

-- Every status an order took, the first one with no status before it. Nothing changes or leaves it.
CREATE TABLE orders.order_status_history (
    id          uuid        PRIMARY KEY DEFAULT uuidv7(),
    order_id    uuid        NOT NULL REFERENCES orders.orders (id),
    from_status text,
    to_status   text        NOT NULL,
    actor       text        NOT NULL CONSTRAINT order_status_history_actor_known
                            CHECK (actor IN ('SHOPPER', 'ADMIN', 'SYSTEM')),
    -- The shopper or the admin. None for the shop itself.
    actor_id    uuid,
    at          timestamptz NOT NULL,
    CONSTRAINT order_status_history_actor_named CHECK ((actor = 'SYSTEM') = (actor_id IS NULL))
);
CREATE INDEX order_status_history_of_an_order ON orders.order_status_history (order_id, at);
REVOKE DELETE, UPDATE ON orders.order_status_history FROM pk_app;

-- An order and its lines must agree: the order has a line, and its units, goods, discount, taxable value and each
-- tax are those of its lines, with the delivery fee's added. Checked when the transaction ends, after the order and
-- all its lines are written.
CREATE FUNCTION orders.order_adds_up() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    the_order uuid;
    o orders.orders%ROWTYPE;
    lines record;
BEGIN
    -- Each table names the order in its own column.
    IF TG_TABLE_NAME = 'orders' THEN
        the_order := NEW.id;
    ELSE
        the_order := NEW.order_id;
    END IF;
    SELECT * INTO o FROM orders.orders WHERE id = the_order;
    SELECT count(*) AS n, coalesce(sum(quantity), 0) AS units, coalesce(sum(amount_paise), 0) AS goods,
           coalesce(sum(discount_paise), 0) AS discount, coalesce(sum(taxable_paise), 0) AS taxable,
           coalesce(sum(cgst_paise), 0) AS cgst, coalesce(sum(sgst_paise), 0) AS sgst,
           coalesce(sum(igst_paise), 0) AS igst
      INTO lines FROM orders.order_items WHERE order_id = the_order;
    IF lines.n = 0
       OR o.units <> lines.units
       OR o.goods_paise <> lines.goods
       OR o.discount_paise <> lines.discount
       OR o.taxable_paise <> lines.taxable + o.delivery_taxable_paise
       OR o.cgst_paise <> lines.cgst + o.delivery_cgst_paise
       OR o.sgst_paise <> lines.sgst + o.delivery_sgst_paise
       OR o.igst_paise <> lines.igst + o.delivery_igst_paise THEN
        RAISE EXCEPTION 'order % does not add up to its lines (orders_add_up)', the_order
            USING ERRCODE = 'check_violation', CONSTRAINT = 'orders_add_up';
    END IF;
    RETURN NULL;
END
$$;
CREATE CONSTRAINT TRIGGER orders_add_up AFTER INSERT ON orders.orders
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION orders.order_adds_up();
CREATE CONSTRAINT TRIGGER order_items_add_up AFTER INSERT ON orders.order_items
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION orders.order_adds_up();
