-- The PDF of each invoice (#156), and the two things about the order that it prints and that no invoice kept so far.

-- When the shopper ordered, and how they pay. Nothing issued an invoice before this file, so the table is empty, and
-- both are asked of every invoice from the first one on.
ALTER TABLE invoice.invoices
    ADD COLUMN ordered_at     timestamptz NOT NULL,
    ADD COLUMN payment_method text        NOT NULL CONSTRAINT invoices_payment_method_known
                                          CHECK (payment_method IN ('ONLINE', 'CASH_ON_DELIVERY'));

-- Which file holds the PDF of an invoice: <sha256>.pdf in the private store. The file is stored first and the row is
-- written after it, so a row always has its file. An invoice without a row gets its PDF later.
CREATE TABLE invoice.invoice_pdfs (
    -- One PDF for an invoice, whoever makes it first.
    invoice_id uuid        PRIMARY KEY REFERENCES invoice.invoices (id),
    sha256     text        NOT NULL CONSTRAINT invoice_pdfs_sha256_form CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    stored_at  timestamptz NOT NULL
);

-- The PDF that a shopper downloaded stays the PDF of that invoice, as the invoice itself does (#155).
REVOKE UPDATE, DELETE ON invoice.invoice_pdfs FROM pk_app;
CREATE TRIGGER invoice_pdfs_stay BEFORE UPDATE OR DELETE ON invoice.invoice_pdfs
    FOR EACH ROW EXECUTE FUNCTION invoice.issued_stays();
