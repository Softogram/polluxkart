-- The list of every order for admins (#147). Its daily view is one status, such as the confirmed orders that wait to
-- be packed, which are few of all orders: this finds them without reading the others. A list of all statuses reads
-- every order anyway, because its answer counts them.
CREATE INDEX orders_by_status ON orders.orders (status, placed_at);
