-- The day of delivery, typed by the admin (#455).
--
-- An admin who marks an order as delivered, or its replacement (#435), gives the day on which the courier delivered
-- it, a day of India. The move keeps it beside its own moment, which stays the moment of the press: the history keeps
-- both. The 7 days of a return (#151) count from this day. The design: docs/design/low-level/issue-455-day-of-delivery.md.
-- The rules below are the second door: the code keeps them already.
ALTER TABLE orders.order_status_history ADD COLUMN delivered_on date;

-- Every delivery before this change was marked on the day that it happened, as far as the shop knows: its day is the
-- day in India of its moment, which is what the return window counted from until now.
UPDATE orders.order_status_history
   SET delivered_on = (at AT TIME ZONE 'Asia/Kolkata')::date
 WHERE (from_status = 'SHIPPED' AND to_status = 'DELIVERED')
    OR (from_status = 'REPLACEMENT_SHIPPED' AND to_status = 'REPLACED');

-- A day exactly for a delivery: of the sale, and of its replacement. A declined return moves the order to DELIVERED
-- too, from RETURN_REQUESTED, and that move delivers nothing.
ALTER TABLE orders.order_status_history
    ADD CONSTRAINT order_status_history_delivered_on_of_a_delivery CHECK (
        (delivered_on IS NOT NULL) = (
            (from_status = 'SHIPPED' AND to_status = 'DELIVERED')
            OR (from_status = 'REPLACEMENT_SHIPPED' AND to_status = 'REPLACED')));

-- Never after the day of the press, in India: nobody records a delivery that has not happened yet.
ALTER TABLE orders.order_status_history
    ADD CONSTRAINT order_status_history_delivered_on_not_after_the_move CHECK (
        delivered_on <= (at AT TIME ZONE 'Asia/Kolkata')::date);

-- Never before the day on which the parcel left, in India: the day of the move that brought the order to the status
-- that the delivery leaves, SHIPPED or REPLACEMENT_SHIPPED. It runs after the row is written, so that the checks above
-- name a day that has no place in a move first.
CREATE FUNCTION orders.delivered_on_not_before_shipping() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    left_at timestamptz;
BEGIN
    SELECT max(at) INTO left_at FROM orders.order_status_history
     WHERE order_id = NEW.order_id AND to_status = NEW.from_status AND id <> NEW.id;
    IF left_at IS NULL OR NEW.delivered_on < (left_at AT TIME ZONE 'Asia/Kolkata')::date THEN
        RAISE EXCEPTION 'order % is delivered on % before its parcel left (order_status_history_delivered_on_not_before_shipping)',
                NEW.order_id, NEW.delivered_on
            USING ERRCODE = 'check_violation', CONSTRAINT = 'order_status_history_delivered_on_not_before_shipping';
    END IF;
    RETURN NULL;
END
$$;
CREATE TRIGGER order_status_history_delivered_on_not_before_shipping AFTER INSERT ON orders.order_status_history
    FOR EACH ROW WHEN (NEW.delivered_on IS NOT NULL)
    EXECUTE FUNCTION orders.delivered_on_not_before_shipping();
