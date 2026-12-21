-- The notices of a changed price in the cart (#127).
--
-- The price of one that the shopper last chose this line at: when they added it, or when they pressed "OK" on a
-- notice of a new price. It is the price that the page showed them, so a notice can never hide a rise. It is only
-- for the notice: no sum and no order reads it, and the subtotal and checkout always take today's price from
-- catalog. Its limits are those of a price in catalog. Empty for a line from before this change, whose shopper
-- the cart cannot know.
ALTER TABLE cart.cart_items ADD COLUMN price_seen_paise bigint
    CONSTRAINT cart_items_price_seen_range CHECK (price_seen_paise BETWEEN 1 AND 1000000000);
