-- The sweeper of #124 looks, every minute, for active reservations whose hold ended long ago. Only the active
-- ones are in this index, and they are few, because a reservation leaves ACTIVE within its hold.
CREATE INDEX stock_reservations_active_until ON inventory.stock_reservations (held_until)
    WHERE status = 'ACTIVE';
