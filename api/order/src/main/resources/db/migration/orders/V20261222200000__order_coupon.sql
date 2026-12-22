-- The coupon of an order (#162): its code as it was typed in capitals, kept with the order like everything else that
-- it was sold with. Promotion keeps the use itself; an invoice and the admin pages read the code here.
ALTER TABLE orders.orders
    ADD COLUMN coupon_code text CONSTRAINT orders_coupon_code_form CHECK (coupon_code ~ '^[A-Z0-9]{3,20}$'),
    -- A discount comes only from a coupon.
    ADD CONSTRAINT orders_discount_has_coupon CHECK (discount_paise = 0 OR coupon_code IS NOT NULL);
