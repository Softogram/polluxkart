-- A parcel that comes back undelivered (#152, RTO: return to origin).
--
-- A consumed reservation moves to SENT_BACK once, when an admin recorded that its parcel came back, and the units
-- that passed the shop's check go back on sale with one RTO movement for each version. Units that failed the check
-- get no movement: they left on_hand when the parcel was shipped, and never come back to it.
-- The rules below are the second door: the code keeps them already.

ALTER TABLE inventory.stock_reservations DROP CONSTRAINT stock_reservations_status_known;
ALTER TABLE inventory.stock_reservations ADD CONSTRAINT stock_reservations_status_known
    CHECK (status IN ('ACTIVE', 'COMMITTED', 'RELEASED', 'CONSUMED', 'SENT_BACK'));

-- The one way of V20261221190000, with the move from CONSUMED to SENT_BACK. SENT_BACK is an end.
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
            OR (OLD.status = 'CONSUMED' AND NEW.status = 'SENT_BACK')) THEN
        RAISE EXCEPTION 'a reservation cannot move from % to %', OLD.status, NEW.status
            USING ERRCODE = 'check_violation', CONSTRAINT = 'stock_reservations_one_way';
    END IF;
    RETURN NEW;
END
$$;

-- A movement RTO belongs to an order whose reservation came back, and all of the order's RTO units of a version stay
-- within what its reservation held of it. So no unit comes back twice, and no more come back than left.
-- It runs after stock_movements_apply, because triggers of one event run in the order of their names, so this
-- transaction holds the version's stock row already: two movements of one version at once count one after the other.
CREATE FUNCTION inventory.stock_movements_back_as_sent() RETURNS trigger
    LANGUAGE plpgsql SET search_path = pg_catalog AS $$
DECLARE
    held integer;
    back integer;
BEGIN
    IF NEW.reason <> 'RTO' THEN
        RETURN NEW;
    END IF;
    SELECT l.quantity INTO held
      FROM inventory.stock_reservations r
      JOIN inventory.stock_reservation_lines l ON l.reservation_id = r.id
     WHERE r.order_id = NEW.order_id AND r.status = 'SENT_BACK' AND l.sku_id = NEW.sku_id;
    IF held IS NULL THEN
        RAISE EXCEPTION 'stock_movements_back_as_sent: order % has no reservation of % that came back',
                NEW.order_id, NEW.sku_id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'stock_movements_back_as_sent';
    END IF;
    SELECT coalesce(sum(delta_on_hand), 0) INTO back
      FROM inventory.stock_movements
     WHERE order_id = NEW.order_id AND sku_id = NEW.sku_id AND reason = 'RTO';
    IF back + NEW.delta_on_hand > held THEN
        RAISE EXCEPTION 'stock_movements_back_as_sent: order % held % units of %, and % would be back',
                NEW.order_id, held, NEW.sku_id, back + NEW.delta_on_hand
            USING ERRCODE = 'check_violation', CONSTRAINT = 'stock_movements_back_as_sent';
    END IF;
    RETURN NEW;
END
$$;
REVOKE ALL ON FUNCTION inventory.stock_movements_back_as_sent() FROM PUBLIC;

CREATE TRIGGER stock_movements_back_as_sent BEFORE INSERT ON inventory.stock_movements
    FOR EACH ROW EXECUTE FUNCTION inventory.stock_movements_back_as_sent();
