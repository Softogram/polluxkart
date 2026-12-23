-- An order number begins with two letters of the shop's name, and the owner chooses a new name before launch (#352).
-- So the rule asks for two letters, and no longer for PK. Numbers given before stay as they are.
ALTER TABLE orders.orders
    DROP CONSTRAINT orders_number_form,
    ADD CONSTRAINT orders_number_form CHECK (number ~ '^[A-Z]{2}[0-9]{4}-[0-9]{5,}$');
