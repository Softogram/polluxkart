-- The dashboard (#163) counts the orders placed today and in the last seven days, which are few of all orders: this
-- finds them by the moment of placing without reading the others. The list's filters by day (#147) use it too.
CREATE INDEX orders_by_placing ON orders.orders (placed_at);
