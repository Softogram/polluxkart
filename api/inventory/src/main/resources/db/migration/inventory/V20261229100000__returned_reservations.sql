-- A return that the shop accepted (#401).
--
-- A consumed reservation moves to RETURNED once, when an admin accepted the return of its delivered order, and the
-- units that passed the shop's check go back on sale with one RETURN movement for each version. Units that failed the
-- check get no movement: they left on_hand when the parcel was shipped, and never come back to it. The same as a
-- parcel that came back undelivered (#152, V20261227180000), with a status and a reason of its own, so the history
-- of stock tells the two apart.
-- The rules below are the second door: the code keeps them already.

ALTER TABLE inventory.stock_reservations DROP CONSTRAINT stock_reservations_status_known;
ALTER TABLE inventory.stock_reservations ADD CONSTRAINT stock_reservations_status_known
    CHECK (status IN ('ACTIVE', 'COMMITTED', 'RELEASED', 'CONSUMED', 'SENT_BACK', 'RETURNED'));

-- The one way of V20261227180000, with the move from CONSUMED to RETURNED. RETURNED is an end.
CREATE OR REPLACE FUNCTION inventory.stock_reservations_one_way() RETURNS trigger
    LANGUAGE plpgsql SET search_path = pg_catalog AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.status <> 'ACTIVE' THEN
            RAISE EXCEPTION 'a reservation begins ACTIVE, not %', NEW.status
                USING ERRCODE = 'check_violation', CONSTRAINT = 'stock_reservations_one_way';
        END IF;
    ELSIF NOT ((OLD.status = 'ACTIVE' AND NEW.status IN ('COMMITTED', 'RELEASED'))
            OR (OLD.status = 'COMMITTED' AND NEW.status IN ('RELEASED', 'CONSUMED'))
            OR (OLD.status = 'CONSUMED' AND NEW.status IN ('SENT_BACK', 'RETURNED'))) THEN
        RAISE EXCEPTION 'a reservation cannot move from % to %', OLD.status, NEW.status
            USING ERRCODE = 'check_violation', CONSTRAINT = 'stock_reservations_one_way';
    END IF;
    RETURN NEW;
END
$$;

-- The rule of V20261227180000 for both ways back: a movement RTO belongs to an order whose reservation came back
-- undelivered (SENT_BACK), a movement RETURN to one whose return was accepted (RETURNED), and all of the order's units
-- back of a version, of either reason, stay within what its reservation held of it. So no unit comes back twice, no
-- more come back than left, and a unit comes back only by the way its order came back.
-- It runs after stock_movements_apply, because triggers of one event run in the order of their names, so this
-- transaction holds the version's stock row already: two movements of one version at once count one after the other.
CREATE OR REPLACE FUNCTION inventory.stock_movements_back_as_sent() RETURNS trigger
    LANGUAGE plpgsql SET search_path = pg_catalog AS $$
DECLARE
    held integer;
    back integer;
BEGIN
    IF NEW.reason NOT IN ('RTO', 'RETURN') THEN
        RETURN NEW;
    END IF;
    SELECT l.quantity INTO held
      FROM inventory.stock_reservations r
      JOIN inventory.stock_reservation_lines l ON l.reservation_id = r.id
     WHERE r.order_id = NEW.order_id
       AND r.status = CASE NEW.reason WHEN 'RTO' THEN 'SENT_BACK' ELSE 'RETURNED' END
       AND l.sku_id = NEW.sku_id;
    IF held IS NULL THEN
        RAISE EXCEPTION 'stock_movements_back_as_sent: order % has no reservation of % that came back as %',
                NEW.order_id, NEW.sku_id, NEW.reason
            USING ERRCODE = 'check_violation', CONSTRAINT = 'stock_movements_back_as_sent';
    END IF;
    SELECT coalesce(sum(delta_on_hand), 0) INTO back
      FROM inventory.stock_movements
     WHERE order_id = NEW.order_id AND sku_id = NEW.sku_id AND reason IN ('RTO', 'RETURN');
    IF back + NEW.delta_on_hand > held THEN
        RAISE EXCEPTION 'stock_movements_back_as_sent: order % held % units of %, and % would be back',
                NEW.order_id, held, NEW.sku_id, back + NEW.delta_on_hand
            USING ERRCODE = 'check_violation', CONSTRAINT = 'stock_movements_back_as_sent';
    END IF;
    RETURN NEW;
END
$$;
