-- Which file holds the PDF of a credit note (#388): <sha256>.pdf in the private store of the invoices, as for an
-- invoice (#156). The file is stored first and the row is written after it, so a row always has its file. A credit note
-- without a row gets its PDF later.
CREATE TABLE invoice.credit_note_pdfs (
    -- One PDF for a credit note, whoever makes it first.
    credit_note_id uuid        PRIMARY KEY REFERENCES invoice.credit_notes (id),
    sha256         text        NOT NULL CONSTRAINT credit_note_pdfs_sha256_form CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    stored_at      timestamptz NOT NULL
);

-- The PDF that a shopper downloaded stays the PDF of that credit note.
REVOKE UPDATE, DELETE ON invoice.credit_note_pdfs FROM pk_app;
CREATE TRIGGER credit_note_pdfs_stay BEFORE UPDATE OR DELETE ON invoice.credit_note_pdfs
    FOR EACH ROW EXECUTE FUNCTION invoice.issued_stays();
