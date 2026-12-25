-- GST invoices (#155): one for an order, with numbers that have no gap within a financial year, and everything that an
-- invoice prints copied as it was at that moment. The first migration of this schema gives pk_app every right on a new
-- table; each table below takes back what the running shop must never do.

-- Each picture of the signature that an invoice carries, kept once for all its invoices. The one in store_signature
-- may be replaced at any time, and an issued invoice keeps its own.
CREATE TABLE invoice.signatures (
    sha256  text  PRIMARY KEY,
    picture bytea NOT NULL CONSTRAINT signatures_picture_size CHECK (octet_length(picture) BETWEEN 1 AND 524288),
    CONSTRAINT signatures_named_by_their_picture CHECK (sha256 = encode(sha256(picture), 'hex'))
);

-- The numbers of one financial year, from its first invoice on. Only the trigger of invoice.invoices writes here, so a
-- number counts exactly when its invoice is saved. A sequence of PostgreSQL would skip the number of an invoice that
-- failed, and GST wants numbers without a gap.
CREATE TABLE invoice.invoice_sequences (
    -- The year in which it begins: 2026 runs from 1 April 2026 to 31 March 2027, in India.
    financial_year integer PRIMARY KEY CONSTRAINT invoice_sequences_year_range CHECK (financial_year BETWEEN 2000 AND 2099),
    -- That of the year's first invoice, and so of all of them.
    prefix         text    NOT NULL CONSTRAINT invoice_sequences_prefix_form CHECK (prefix ~ '^[A-Z0-9]{1,3}$'),
    last_number    bigint  NOT NULL CONSTRAINT invoice_sequences_last_number_positive CHECK (last_number > 0)
);
REVOKE INSERT, UPDATE, DELETE ON invoice.invoice_sequences FROM pk_app;

-- One row for each invoice. Every amount is in paise, as the order stores it: nothing here works a tax out.
CREATE TABLE invoice.invoices (
    id                   uuid        PRIMARY KEY DEFAULT uuidv7(),
    order_id             uuid        NOT NULL CONSTRAINT invoices_one_for_an_order UNIQUE,
    order_number         text        NOT NULL,
    -- Such as PK/26-27/000123. GST allows 16 signs at most.
    number               text        NOT NULL CONSTRAINT invoices_number_once UNIQUE
                                     CONSTRAINT invoices_number_form
                                     CHECK (number ~ '^[A-Z0-9]{1,3}/[0-9]{2}-[0-9]{2}/[0-9]{6,}$')
                                     CONSTRAINT invoices_number_length CHECK (length(number) <= 16),
    financial_year       integer     NOT NULL,
    sequence_number      bigint      NOT NULL CONSTRAINT invoices_sequence_number_positive CHECK (sequence_number > 0),
    issued_at            timestamptz NOT NULL,
    -- The shop as it was.
    seller_legal_name    text        NOT NULL,
    seller_gstin         text        NOT NULL CONSTRAINT invoices_seller_gstin_form
                                     CHECK (seller_gstin ~ '^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$'),
    seller_address_line1 text        NOT NULL,
    seller_address_line2 text,
    seller_city          text        NOT NULL,
    seller_state         text        NOT NULL CONSTRAINT invoices_seller_state_form CHECK (seller_state ~ '^[A-Z_]+$'),
    seller_pincode       text        NOT NULL CONSTRAINT invoices_seller_pincode_form CHECK (seller_pincode ~ '^[1-9][0-9]{5}$'),
    signature_sha256     text        NOT NULL REFERENCES invoice.signatures (sha256),
    -- Whom the goods went to, from the address of the order.
    buyer_name           text        NOT NULL,
    buyer_address_line1  text        NOT NULL,
    buyer_address_line2  text,
    buyer_city           text        NOT NULL,
    buyer_state          text        NOT NULL CONSTRAINT invoices_buyer_state_form CHECK (buyer_state ~ '^[A-Z_]+$'),
    buyer_pincode        text        NOT NULL CONSTRAINT invoices_buyer_pincode_form CHECK (buyer_pincode ~ '^[1-9][0-9]{5}$'),
    place_of_supply      text        NOT NULL CONSTRAINT invoices_place_of_supply_form CHECK (place_of_supply ~ '^[A-Z_]+$'),
    discount_paise       bigint      NOT NULL CONSTRAINT invoices_discount_not_negative CHECK (discount_paise >= 0),
    -- What the buyer pays, and the value and the GST inside it.
    total_paise          bigint      NOT NULL CONSTRAINT invoices_total_positive CHECK (total_paise > 0),
    taxable_paise        bigint      NOT NULL CHECK (taxable_paise >= 0),
    cgst_paise           bigint      NOT NULL CHECK (cgst_paise >= 0),
    sgst_paise           bigint      NOT NULL CHECK (sgst_paise >= 0),
    igst_paise           bigint      NOT NULL CHECK (igst_paise >= 0),
    CONSTRAINT invoices_sequence_number_once UNIQUE (financial_year, sequence_number),
    CONSTRAINT invoices_number_fits_its_parts CHECK (
        substring(number FROM '/.*$')
        = '/' || lpad((financial_year % 100)::text, 2, '0') || '-' || lpad(((financial_year + 1) % 100)::text, 2, '0')
          || '/' || lpad(sequence_number::text, greatest(6, length(sequence_number::text)), '0')),
    -- The day is that in India, and the financial year begins three months after the calendar's.
    CONSTRAINT invoices_year_fits_the_day CHECK (
        financial_year = extract(year FROM (issued_at AT TIME ZONE 'Asia/Kolkata') - interval '3 months')),
    CONSTRAINT invoices_tax_adds_up CHECK (total_paise = taxable_paise + cgst_paise + sgst_paise + igst_paise),
    CONSTRAINT invoices_tax_fits_place CHECK (
        CASE WHEN place_of_supply = seller_state THEN igst_paise = 0 ELSE cgst_paise = 0 AND sgst_paise = 0 END)
);
-- For the invoices from one day to another.
CREATE INDEX invoices_by_day ON invoice.invoices (issued_at);

-- One row for each line: the goods in the order of the order, and then the fees, each once for each GST rate in it.
CREATE TABLE invoice.invoice_lines (
    invoice_id       uuid     NOT NULL REFERENCES invoice.invoices (id),
    position         smallint NOT NULL CONSTRAINT invoice_lines_position_range CHECK (position BETWEEN 1 AND 200),
    kind             text     NOT NULL CONSTRAINT invoice_lines_kind_known
                              CHECK (kind IN ('GOODS', 'DELIVERY_FEE', 'CASH_FEE')),
    -- The product as it was sold, for goods only.
    name             text,
    brand            text,
    -- Such as "Black, 128 GB". Empty for a product with one version.
    choices          text,
    hsn_code         text     CONSTRAINT invoice_lines_hsn_code_form CHECK (hsn_code ~ '^([0-9]{2}){2,4}$'),
    gst_rate_bps     integer  NOT NULL CONSTRAINT invoice_lines_gst_rate_range CHECK (gst_rate_bps BETWEEN 0 AND 4000),
    unit_price_paise bigint   NOT NULL CONSTRAINT invoice_lines_price_positive CHECK (unit_price_paise > 0),
    quantity         integer  NOT NULL CONSTRAINT invoice_lines_quantity_positive CHECK (quantity > 0),
    amount_paise     bigint   NOT NULL,
    discount_paise   bigint   NOT NULL CHECK (discount_paise >= 0),
    taxable_paise    bigint   NOT NULL CHECK (taxable_paise >= 0),
    cgst_paise       bigint   NOT NULL CHECK (cgst_paise >= 0),
    sgst_paise       bigint   NOT NULL CHECK (sgst_paise >= 0),
    igst_paise       bigint   NOT NULL CHECK (igst_paise >= 0),
    PRIMARY KEY (invoice_id, position),
    CONSTRAINT invoice_lines_goods_are_named CHECK (
        num_nonnulls(name, brand, choices, hsn_code) = CASE kind WHEN 'GOODS' THEN 4 ELSE 0 END),
    CONSTRAINT invoice_lines_fee_is_one_amount CHECK (kind = 'GOODS' OR (quantity = 1 AND discount_paise = 0)),
    CONSTRAINT invoice_lines_amount_adds_up CHECK (amount_paise = unit_price_paise * quantity),
    CONSTRAINT invoice_lines_tax_adds_up CHECK (
        taxable_paise + cgst_paise + sgst_paise + igst_paise = amount_paise - discount_paise)
);

-- An issued invoice is never changed and never deleted: a mistake is put right by a credit note (#157). The shop has no
-- right to, and the trigger also stops whoever has more rights, such as a person who repairs something by hand.
REVOKE UPDATE, DELETE ON invoice.signatures, invoice.invoices, invoice.invoice_lines FROM pk_app;
CREATE FUNCTION invoice.issued_stays() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'an issued invoice is never changed or deleted (issued_stays)'
        USING ERRCODE = 'check_violation', CONSTRAINT = 'issued_stays';
END
$$;
CREATE TRIGGER signatures_stay BEFORE UPDATE OR DELETE ON invoice.signatures
    FOR EACH ROW EXECUTE FUNCTION invoice.issued_stays();
CREATE TRIGGER invoices_stay BEFORE UPDATE OR DELETE ON invoice.invoices
    FOR EACH ROW EXECUTE FUNCTION invoice.issued_stays();
CREATE TRIGGER invoice_lines_stay BEFORE UPDATE OR DELETE ON invoice.invoice_lines
    FOR EACH ROW EXECUTE FUNCTION invoice.issued_stays();

-- Counts a saved invoice in the numbers of its year. It runs with the rights of pk_migrator, because the shop has none
-- to write there. An invoice with any other number than the next one is refused, so no code can leave a gap, and so is
-- one with another prefix than the year's.
CREATE FUNCTION invoice.count_the_invoice() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog AS $$
DECLARE
    counted invoice.invoice_sequences%ROWTYPE;
    its_prefix text := split_part(NEW.number, '/', 1);
BEGIN
    INSERT INTO invoice.invoice_sequences AS numbers (financial_year, prefix, last_number)
    VALUES (NEW.financial_year, its_prefix, 1)
    ON CONFLICT (financial_year) DO UPDATE SET last_number = numbers.last_number + 1
    RETURNING * INTO counted;
    IF NEW.sequence_number <> counted.last_number THEN
        RAISE EXCEPTION 'invoice % is not number % of its year (invoices_no_gap)', NEW.number, counted.last_number
            USING ERRCODE = 'check_violation', CONSTRAINT = 'invoices_no_gap';
    END IF;
    IF its_prefix <> counted.prefix THEN
        RAISE EXCEPTION 'invoice % does not begin with % (invoices_one_prefix_a_year)', NEW.number, counted.prefix
            USING ERRCODE = 'check_violation', CONSTRAINT = 'invoices_one_prefix_a_year';
    END IF;
    RETURN NULL;
END
$$;
REVOKE ALL ON FUNCTION invoice.count_the_invoice() FROM PUBLIC;
CREATE TRIGGER invoices_are_counted AFTER INSERT ON invoice.invoices
    FOR EACH ROW EXECUTE FUNCTION invoice.count_the_invoice();

-- An invoice and its lines must agree: lines 1, 2, 3 and so on, with its discount, taxable value and each tax. The
-- total follows, because each row's own check makes it out of these. An invoice without lines never agrees, because its
-- total is more than nothing. Checked when the transaction ends, after the invoice and all its lines are written. So no
-- line joins it later either.
CREATE FUNCTION invoice.invoice_adds_up() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    the_invoice uuid;
    i invoice.invoices%ROWTYPE;
    lines record;
BEGIN
    -- Each table names the invoice in its own column.
    IF TG_TABLE_NAME = 'invoices' THEN
        the_invoice := NEW.id;
    ELSE
        the_invoice := NEW.invoice_id;
    END IF;
    SELECT * INTO i FROM invoice.invoices WHERE id = the_invoice;
    SELECT count(*) AS n, coalesce(max(position), 0) AS last, coalesce(sum(discount_paise), 0) AS discount,
           coalesce(sum(taxable_paise), 0) AS taxable, coalesce(sum(cgst_paise), 0) AS cgst,
           coalesce(sum(sgst_paise), 0) AS sgst, coalesce(sum(igst_paise), 0) AS igst
      INTO lines FROM invoice.invoice_lines WHERE invoice_id = the_invoice;
    IF lines.last <> lines.n
       OR i.discount_paise <> lines.discount
       OR i.taxable_paise <> lines.taxable
       OR i.cgst_paise <> lines.cgst
       OR i.sgst_paise <> lines.sgst
       OR i.igst_paise <> lines.igst THEN
        RAISE EXCEPTION 'invoice % does not add up to its lines (invoices_add_up)', i.number
            USING ERRCODE = 'check_violation', CONSTRAINT = 'invoices_add_up';
    END IF;
    RETURN NULL;
END
$$;
CREATE CONSTRAINT TRIGGER invoices_add_up AFTER INSERT ON invoice.invoices
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION invoice.invoice_adds_up();
CREATE CONSTRAINT TRIGGER invoice_lines_add_up AFTER INSERT ON invoice.invoice_lines
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION invoice.invoice_adds_up();
