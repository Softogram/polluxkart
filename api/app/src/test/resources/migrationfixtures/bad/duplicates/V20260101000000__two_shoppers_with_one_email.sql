CREATE TABLE duplicates.shopper (email text);
INSERT INTO duplicates.shopper SELECT 'priya' || '@example.com' FROM generate_series(1, 2);
CREATE UNIQUE INDEX one_account_each ON duplicates.shopper (email);
