-- A replacement of a returned order holds stock for the same order a second time (#403).
--
-- An order holds stock with one reservation at a time. Until now the rule counted every reservation that was not
-- released, so also one that was consumed when its parcel left, or that came back after it. Those hold no stock any
-- more. The rule now counts only the reservations that hold stock, ACTIVE and COMMITTED, so that an order whose
-- parcel left can hold the units of its replacement, and no order ever holds stock twice at once.
-- A reservation never comes back to ACTIVE or COMMITTED, so the rule is met at its insert and at its commit.

DROP INDEX inventory.stock_reservations_one_per_order;
CREATE UNIQUE INDEX stock_reservations_one_per_order ON inventory.stock_reservations (order_id)
    WHERE status IN ('ACTIVE', 'COMMITTED');
