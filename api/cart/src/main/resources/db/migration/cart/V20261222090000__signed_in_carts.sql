-- The cart of an account, and the merge of a guest cart into it after sign-in (#126).
--
-- A cart belongs to an account or to the token of a guest, never to both: a merge moves the lines of a guest
-- cart into the account's cart and deletes the guest cart, so no cart is ever both.
ALTER TABLE cart.carts DROP CONSTRAINT carts_have_an_owner;
ALTER TABLE cart.carts ADD CONSTRAINT carts_have_one_owner CHECK (num_nonnulls(user_id, token_hash) = 1);

-- How many versions did not fit at the last merge, because a cart holds at most 50. The cart says so until the
-- shopper's next change of it. Null when none, never 0. No upper limit here: a merge that the database refused
-- would leave the shopper with a guest cart that never joins.
ALTER TABLE cart.carts ADD COLUMN left_out smallint
    CONSTRAINT carts_left_out_range CHECK (left_out > 0);

-- How many both carts held of this version together at a merge, before the limit of 10. The line says so until
-- the shopper changes it. Null for a line that only one cart held.
ALTER TABLE cart.cart_items ADD COLUMN merged_quantity smallint
    CONSTRAINT cart_items_merged_quantity_range CHECK (merged_quantity BETWEEN 2 AND 20);
