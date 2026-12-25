-- Credit notes (#157): the paper that takes an issued invoice back, because an invoice itself is never changed or
-- deleted. One for an invoice, over the whole of it, with numbers of their own that have no gap within a financial
-- year. The first migration of this schema gives pk_app every right on a new table; each table below takes back what
-- the running shop must never do.

-- The numbers of one financial year, from its first credit note on. Only the trigger of invoice.credit_notes writes
-- here, as that of the invoices does in invoice_sequences.
CREATE TABLE invoice.credit_note_sequences (
    -- The year in which it begins: 2026 runs from 1 April 2026 to 31 March 2027, in India.
    financial_year integer PRIMARY KEY
                   CONSTRAINT credit_note_sequences_year_range CHECK (financial_year BETWEEN 2000 AND 2099),
    last_number    bigint  NOT NULL CONSTRAINT credit_note_sequences_last_number_positive CHECK (last_number > 0)
);
REVOKE INSERT, UPDATE, DELETE ON invoice.credit_note_sequences FROM pk_app;

-- One row for each credit note. The seller, the signature, the buyer and the place of supply are those of its invoice,
-- which keeps them for ever. The amounts are copies of the invoice's, in paise: nothing here works a tax out.
CREATE TABLE invoice.credit_notes (
    id              uuid        PRIMARY KEY DEFAULT uuidv7(),
    invoice_id      uuid        NOT NULL CONSTRAINT credit_notes_one_for_an_invoice UNIQUE
                                REFERENCES invoice.invoices (id),
    -- Such as CN/26-27/000012. GST allows 16 signs at most, as for an invoice.
    number          text        NOT NULL CONSTRAINT credit_notes_number_once UNIQUE
                                CONSTRAINT credit_notes_number_length CHECK (length(number) <= 16),
    financial_year  integer     NOT NULL,
    sequence_number bigint      NOT NULL,
    issued_at       timestamptz NOT NULL,
    -- The courier brought the parcel back, or the shopper returned the order.
    reason          text        NOT NULL CONSTRAINT credit_notes_reason_known CHECK (reason IN ('SENT_BACK', 'RETURNED')),
    discount_paise  bigint      NOT NULL,
    total_paise     bigint      NOT NULL,
    taxable_paise   bigint      NOT NULL,
    cgst_paise      bigint      NOT NULL,
    sgst_paise      bigint      NOT NULL,
    igst_paise      bigint      NOT NULL,
    CONSTRAINT credit_notes_number_fits_its_parts CHECK (
        number = 'CN/' || lpad((financial_year % 100)::text, 2, '0') || '-' || lpad(((financial_year + 1) % 100)::text, 2, '0')
                 || '/' || lpad(sequence_number::text, greatest(6, length(sequence_number::text)), '0')),
    -- The day is that in India, and the financial year begins three months after the calendar's.
    CONSTRAINT credit_notes_year_fits_the_day CHECK (
        financial_year = extract(year FROM (issued_at AT TIME ZONE 'Asia/Kolkata') - interval '3 months'))
);

-- One row for each line of the invoice, the same in every column. It needs no rules of its own: the trigger below
-- compares it with the line of the invoice, which has them.
CREATE TABLE invoice.credit_note_lines (
    credit_note_id   uuid     NOT NULL REFERENCES invoice.credit_notes (id),
    position         smallint NOT NULL,
    kind             text     NOT NULL,
    name             text,
    brand            text,
    choices          text,
    hsn_code         text,
    gst_rate_bps     integer  NOT NULL,
    unit_price_paise bigint   NOT NULL,
    quantity         integer  NOT NULL,
    amount_paise     bigint   NOT NULL,
    discount_paise   bigint   NOT NULL,
    taxable_paise    bigint   NOT NULL,
    cgst_paise       bigint   NOT NULL,
    sgst_paise       bigint   NOT NULL,
    igst_paise       bigint   NOT NULL,
    PRIMARY KEY (credit_note_id, position)
);

-- An issued credit note stays too, whoever asks.
REVOKE UPDATE, DELETE ON invoice.credit_notes, invoice.credit_note_lines FROM pk_app;
CREATE OR REPLACE FUNCTION invoice.issued_stays() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'an issued invoice or credit note is never changed or deleted (issued_stays)'
        USING ERRCODE = 'check_violation', CONSTRAINT = 'issued_stays';
END
$$;
CREATE TRIGGER credit_notes_stay BEFORE UPDATE OR DELETE ON invoice.credit_notes
    FOR EACH ROW EXECUTE FUNCTION invoice.issued_stays();
CREATE TRIGGER credit_note_lines_stay BEFORE UPDATE OR DELETE ON invoice.credit_note_lines
    FOR EACH ROW EXECUTE FUNCTION invoice.issued_stays();

-- Counts a saved credit note in the numbers of its year, and refuses any number but the next one. It runs with the
-- rights of pk_migrator, because the shop has none to write there.
CREATE FUNCTION invoice.count_the_credit_note() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog AS $$
DECLARE
    counted bigint;
BEGIN
    INSERT INTO invoice.credit_note_sequences AS numbers (financial_year, last_number)
    VALUES (NEW.financial_year, 1)
    ON CONFLICT (financial_year) DO UPDATE SET last_number = numbers.last_number + 1
    RETURNING last_number INTO counted;
    IF NEW.sequence_number <> counted THEN
        RAISE EXCEPTION 'credit note % is not number % of its year (credit_notes_no_gap)', NEW.number, counted
            USING ERRCODE = 'check_violation', CONSTRAINT = 'credit_notes_no_gap';
    END IF;
    RETURN NULL;
END
$$;
REVOKE ALL ON FUNCTION invoice.count_the_credit_note() FROM PUBLIC;
CREATE TRIGGER credit_notes_are_counted AFTER INSERT ON invoice.credit_notes
    FOR EACH ROW EXECUTE FUNCTION invoice.count_the_credit_note();

-- A credit note takes the whole invoice back: the same sums and the same lines, to the paisa, and not before the
-- invoice was issued. Checked when the transaction ends, after the credit note and all its lines are written. So no line
-- joins it later either.
CREATE FUNCTION invoice.credit_note_fits_its_invoice() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    the_note uuid;
    note invoice.credit_notes%ROWTYPE;
    taken_back invoice.invoices%ROWTYPE;
BEGIN
    -- Each table names the credit note in its own column.
    IF TG_TABLE_NAME = 'credit_notes' THEN
        the_note := NEW.id;
    ELSE
        the_note := NEW.credit_note_id;
    END IF;
    SELECT * INTO note FROM invoice.credit_notes WHERE id = the_note;
    SELECT * INTO taken_back FROM invoice.invoices WHERE id = note.invoice_id;
    IF note.issued_at < taken_back.issued_at THEN
        RAISE EXCEPTION 'credit note % is older than its invoice (credit_notes_after_the_invoice)', note.number
            USING ERRCODE = 'check_violation', CONSTRAINT = 'credit_notes_after_the_invoice';
    END IF;
    IF note.discount_paise <> taken_back.discount_paise
       OR note.total_paise <> taken_back.total_paise
       OR note.taxable_paise <> taken_back.taxable_paise
       OR note.cgst_paise <> taken_back.cgst_paise
       OR note.sgst_paise <> taken_back.sgst_paise
       OR note.igst_paise <> taken_back.igst_paise
       -- Every column of every line, also one that a later migration adds to both tables.
       OR (SELECT jsonb_agg(to_jsonb(line) - 'credit_note_id' ORDER BY line.position)
             FROM invoice.credit_note_lines line WHERE line.credit_note_id = note.id)
          IS DISTINCT FROM
          (SELECT jsonb_agg(to_jsonb(line) - 'invoice_id' ORDER BY line.position)
             FROM invoice.invoice_lines line WHERE line.invoice_id = note.invoice_id) THEN
        RAISE EXCEPTION 'credit note % is not the same as its invoice (credit_notes_equal_the_invoice)', note.number
            USING ERRCODE = 'check_violation', CONSTRAINT = 'credit_notes_equal_the_invoice';
    END IF;
    RETURN NULL;
END
$$;
CREATE CONSTRAINT TRIGGER credit_notes_equal_the_invoice AFTER INSERT ON invoice.credit_notes
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION invoice.credit_note_fits_its_invoice();
CREATE CONSTRAINT TRIGGER credit_note_lines_equal_the_invoice AFTER INSERT ON invoice.credit_note_lines
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION invoice.credit_note_fits_its_invoice();

-- CN begins the number of every credit note, so no invoice may have it, or the two series could meet.
ALTER TABLE invoice.store_settings
    ADD CONSTRAINT store_settings_invoice_prefix_not_reserved CHECK (invoice_prefix <> 'CN');
ALTER TABLE invoice.invoices
    ADD CONSTRAINT invoices_number_not_of_a_credit_note CHECK (number NOT LIKE 'CN/%');
