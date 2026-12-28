-- For the credit notes from one day to another, which the export for GSTR-1 (#158) reads by the month. The invoices have
-- such an index since their beginning.
CREATE INDEX credit_notes_by_day ON invoice.credit_notes (issued_at);
