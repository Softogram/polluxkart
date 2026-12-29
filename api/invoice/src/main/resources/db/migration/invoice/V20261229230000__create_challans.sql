-- Delivery challans (#434): the paper that goes with a replacement, goods that leave the shop again at no charge in
-- place of goods that came back (#403). It is no sale, so it carries no GST (Rule 55 of the CGST Rules). One for an
-- invoice, with numbers of their own that have no gap within a financial year. The first migration of this schema gives
-- pk_app every right on a new table; each table below takes back what the running shop must never do.

-- The numbers of one financial year, from its first challan on. Only the trigger of invoice.challans writes here, as
-- those of the invoices and the credit notes do in their own tables.
CREATE TABLE invoice.challan_sequences (
    -- The year in which it begins: 2026 runs from 1 April 2026 to 31 March 2027, in India.
    financial_year integer PRIMARY KEY
                   CONSTRAINT challan_sequences_year_range CHECK (financial_year BETWEEN 2000 AND 2099),
    last_number    bigint  NOT NULL CONSTRAINT challan_sequences_last_number_positive CHECK (last_number > 0)
);
REVOKE INSERT, UPDATE, DELETE ON invoice.challan_sequences FROM pk_app;

-- One row for each challan. The consigner is the shop as its settings stood when the challan was issued, because the
-- goods leave then. The consignee and the place of supply are those of the invoice, which keeps them for ever.
CREATE TABLE invoice.challans (
    id                   uuid        PRIMARY KEY DEFAULT uuidv7(),
    invoice_id           uuid        NOT NULL CONSTRAINT challans_one_for_an_invoice UNIQUE
                                     REFERENCES invoice.invoices (id),
    -- Such as DC/26-27/000001. GST allows 16 signs at most, as for an invoice.
    number               text        NOT NULL CONSTRAINT challans_number_once UNIQUE
                                     CONSTRAINT challans_number_length CHECK (length(number) <= 16),
    financial_year       integer     NOT NULL,
    sequence_number      bigint      NOT NULL,
    issued_at            timestamptz NOT NULL,
    -- The shop that sends the goods.
    seller_legal_name    text        NOT NULL,
    seller_gstin         text        NOT NULL CONSTRAINT challans_seller_gstin_form
                                     CHECK (seller_gstin ~ '^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$'),
    seller_address_line1 text        NOT NULL,
    seller_address_line2 text,
    seller_city          text        NOT NULL,
    seller_state         text        NOT NULL CONSTRAINT challans_seller_state_form CHECK (seller_state ~ '^[A-Z_]+$'),
    seller_pincode       text        NOT NULL CONSTRAINT challans_seller_pincode_form CHECK (seller_pincode ~ '^[1-9][0-9]{5}$'),
    signature_sha256     text        NOT NULL REFERENCES invoice.signatures (sha256),
    -- The value of the goods in paise: the sum of the taxable values of its lines, as the invoice has them.
    taxable_paise        bigint      NOT NULL,
    CONSTRAINT challans_number_fits_its_parts CHECK (
        number = 'DC/' || lpad((financial_year % 100)::text, 2, '0') || '-' || lpad(((financial_year + 1) % 100)::text, 2, '0')
                 || '/' || lpad(sequence_number::text, greatest(6, length(sequence_number::text)), '0')),
    -- The day is that in India, and the financial year begins three months after the calendar's.
    CONSTRAINT challans_year_fits_the_day CHECK (
        financial_year = extract(year FROM (issued_at AT TIME ZONE 'Asia/Kolkata') - interval '3 months'))
);
-- For the challans from one day to another, which the export for GSTR-1 (#158) reads by the month.
CREATE INDEX challans_by_day ON invoice.challans (issued_at);

-- One row for each line of goods of the invoice, in its position there. The fees are services, which do not travel. It
-- needs no rules of its own: the trigger below compares it with the line of the invoice, which has them.
CREATE TABLE invoice.challan_lines (
    challan_id    uuid     NOT NULL REFERENCES invoice.challans (id),
    position      smallint NOT NULL,
    name          text,
    brand         text,
    choices       text,
    hsn_code      text,
    quantity      integer  NOT NULL,
    taxable_paise bigint   NOT NULL,
    PRIMARY KEY (challan_id, position)
);

-- Which file holds the PDF of a challan: <sha256>.pdf in the private store of the invoices, as for the other papers
-- (#156, #388). The file is stored first and the row is written after it, so a row always has its file.
CREATE TABLE invoice.challan_pdfs (
    -- One PDF for a challan, whoever makes it first.
    challan_id uuid        PRIMARY KEY REFERENCES invoice.challans (id),
    sha256     text        NOT NULL CONSTRAINT challan_pdfs_sha256_form CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    stored_at  timestamptz NOT NULL
);

-- An issued challan stays, whoever asks, and so does the PDF that somebody may have downloaded.
REVOKE UPDATE, DELETE ON invoice.challans, invoice.challan_lines, invoice.challan_pdfs FROM pk_app;
CREATE OR REPLACE FUNCTION invoice.issued_stays() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'an issued invoice, credit note or delivery challan is never changed or deleted (issued_stays)'
        USING ERRCODE = 'check_violation', CONSTRAINT = 'issued_stays';
END
$$;
CREATE TRIGGER challans_stay BEFORE UPDATE OR DELETE ON invoice.challans
    FOR EACH ROW EXECUTE FUNCTION invoice.issued_stays();
CREATE TRIGGER challan_lines_stay BEFORE UPDATE OR DELETE ON invoice.challan_lines
    FOR EACH ROW EXECUTE FUNCTION invoice.issued_stays();
CREATE TRIGGER challan_pdfs_stay BEFORE UPDATE OR DELETE ON invoice.challan_pdfs
    FOR EACH ROW EXECUTE FUNCTION invoice.issued_stays();

-- Counts a saved challan in the numbers of its year, and refuses any number but the next one. It runs with the rights
-- of pk_migrator, because the shop has none to write there.
CREATE FUNCTION invoice.count_the_challan() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog AS $$
DECLARE
    counted bigint;
BEGIN
    INSERT INTO invoice.challan_sequences AS numbers (financial_year, last_number)
    VALUES (NEW.financial_year, 1)
    ON CONFLICT (financial_year) DO UPDATE SET last_number = numbers.last_number + 1
    RETURNING last_number INTO counted;
    IF NEW.sequence_number <> counted THEN
        RAISE EXCEPTION 'delivery challan % is not number % of its year (challans_no_gap)', NEW.number, counted
            USING ERRCODE = 'check_violation', CONSTRAINT = 'challans_no_gap';
    END IF;
    RETURN NULL;
END
$$;
REVOKE ALL ON FUNCTION invoice.count_the_challan() FROM PUBLIC;
CREATE TRIGGER challans_are_counted AFTER INSERT ON invoice.challans
    FOR EACH ROW EXECUTE FUNCTION invoice.count_the_challan();

-- A replacement replaces goods of a sale that stands. An invoice that a credit note took back sold nothing any more.
-- A credit note after the challan is allowed: a replacement that comes back undelivered may still need one.
CREATE FUNCTION invoice.challan_of_a_standing_invoice() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (SELECT FROM invoice.credit_notes WHERE invoice_id = NEW.invoice_id) THEN
        RAISE EXCEPTION 'delivery challan % is for an invoice that was taken back (challans_of_a_standing_invoice)',
            NEW.number
            USING ERRCODE = 'check_violation', CONSTRAINT = 'challans_of_a_standing_invoice';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER challans_of_a_standing_invoice BEFORE INSERT ON invoice.challans
    FOR EACH ROW EXECUTE FUNCTION invoice.challan_of_a_standing_invoice();

-- A challan carries the goods of its invoice: each line of goods in every copied column, no other line, their sum as its
-- value, and not before the invoice was issued. Checked when the transaction ends, after the challan and all its lines
-- are written. So no line joins it later either.
CREATE FUNCTION invoice.challan_fits_its_invoice() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    the_challan uuid;
    challan invoice.challans%ROWTYPE;
    sold invoice.invoices%ROWTYPE;
BEGIN
    -- Each table names the challan in its own column.
    IF TG_TABLE_NAME = 'challans' THEN
        the_challan := NEW.id;
    ELSE
        the_challan := NEW.challan_id;
    END IF;
    SELECT * INTO challan FROM invoice.challans WHERE id = the_challan;
    SELECT * INTO sold FROM invoice.invoices WHERE id = challan.invoice_id;
    IF challan.issued_at < sold.issued_at THEN
        RAISE EXCEPTION 'delivery challan % is older than its invoice (challans_after_the_invoice)', challan.number
            USING ERRCODE = 'check_violation', CONSTRAINT = 'challans_after_the_invoice';
    END IF;
    -- Every column of every line, also one that a later migration adds to the lines of the challans.
    IF (SELECT jsonb_agg(to_jsonb(line) - 'challan_id' ORDER BY line.position)
          FROM invoice.challan_lines line WHERE line.challan_id = challan.id)
       IS DISTINCT FROM
       (SELECT jsonb_agg(
                   jsonb_build_object(
                       'position', line.position, 'name', line.name, 'brand', line.brand, 'choices', line.choices,
                       'hsn_code', line.hsn_code, 'quantity', line.quantity, 'taxable_paise', line.taxable_paise)
                   ORDER BY line.position)
          FROM invoice.invoice_lines line WHERE line.invoice_id = challan.invoice_id AND line.kind = 'GOODS')
       OR challan.taxable_paise IS DISTINCT FROM
          (SELECT sum(line.taxable_paise)
             FROM invoice.invoice_lines line WHERE line.invoice_id = challan.invoice_id AND line.kind = 'GOODS') THEN
        RAISE EXCEPTION 'delivery challan % does not carry the goods of its invoice (challans_carry_the_goods_of_the_invoice)',
            challan.number
            USING ERRCODE = 'check_violation', CONSTRAINT = 'challans_carry_the_goods_of_the_invoice';
    END IF;
    RETURN NULL;
END
$$;
CREATE CONSTRAINT TRIGGER challans_carry_the_goods_of_the_invoice AFTER INSERT ON invoice.challans
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION invoice.challan_fits_its_invoice();
CREATE CONSTRAINT TRIGGER challan_lines_carry_the_goods_of_the_invoice AFTER INSERT ON invoice.challan_lines
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION invoice.challan_fits_its_invoice();

-- DC begins the number of every challan, as CN that of every credit note, so no invoice may have either, or two series
-- could meet.
ALTER TABLE invoice.store_settings DROP CONSTRAINT store_settings_invoice_prefix_not_reserved;
ALTER TABLE invoice.store_settings
    ADD CONSTRAINT store_settings_invoice_prefix_not_reserved CHECK (invoice_prefix NOT IN ('CN', 'DC'));
ALTER TABLE invoice.invoices
    ADD CONSTRAINT invoices_number_not_of_a_challan CHECK (number NOT LIKE 'DC/%');
