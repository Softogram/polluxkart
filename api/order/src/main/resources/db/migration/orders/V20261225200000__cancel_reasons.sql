-- An admin cancels an order (#153): every admin's cancel says why, from a short list, besides its note. The shopper is
-- told the reason in their email, and never the note, which is for the shop. The move writes the reason into its row
-- of the history, as it writes the note.
ALTER TABLE orders.order_status_history
    ADD COLUMN reason text CONSTRAINT order_status_history_reason_known CHECK (reason IN (
        'OUT_OF_STOCK', 'SHOPPER_ASKED', 'ADDRESS_NOT_REACHABLE', 'SUSPECTED_FRAUD', 'OTHER'));

-- No address let an admin cancel before this, so no shop holds such a row. A database that a test or a person wrote
-- one into gets the reason that says nothing, so that the rule below can hold for every row.
UPDATE orders.order_status_history SET reason = 'OTHER'
 WHERE to_status = 'CANCELLED' AND actor = 'ADMIN' AND from_status IS NOT NULL;

-- A reason exactly for an admin's cancel: the shopper's and the shop's own cancels give none, and no other move has one.
ALTER TABLE orders.order_status_history
    ADD CONSTRAINT order_status_history_reason_of_an_admins_cancel CHECK (
        (reason IS NOT NULL) = (to_status = 'CANCELLED' AND actor = 'ADMIN' AND from_status IS NOT NULL));
