-- How shoppers reach the shop, which every page shows beside the seller's legal name, address and GSTIN (#171). The
-- Consumer Protection (E-Commerce) Rules, 2020 ask for the contact of customer care and the name, designation and
-- contact of a grievance officer, who handles complaints (rules 4(2) and 4(4)). The owner is that officer, reached at
-- the email and phone of customer care. A table of its own, with a version of its own, so that a form of the details
-- that does not know these fields can never empty them, and neither form makes the other one look old.
CREATE TABLE invoice.store_contact (
    -- One shop, so the table holds exactly one row, and this column makes sure.
    id                            boolean PRIMARY KEY DEFAULT true CONSTRAINT store_contact_one_row CHECK (id),
    -- As the browser's email field takes it, with a dot after the at sign. EmailAddress.FORM is the same rule.
    support_email                 text CONSTRAINT store_contact_support_email_form CHECK (
        length(support_email) <= 254
        AND support_email ~ '^[A-Za-z0-9.!#$%&''*+/=?^_`{|}~-]{1,64}@[A-Za-z0-9-]{1,63}(\.[A-Za-z0-9-]{1,63})+$'),
    -- A mobile number of India, its 10 digits without +91.
    support_phone                 text CONSTRAINT store_contact_support_phone_form CHECK (support_phone ~ '^[6-9][0-9]{9}$'),
    -- As printed on the GST certificate, where the officer signs.
    grievance_officer_name        text CONSTRAINT store_contact_grievance_officer_name_length
                                       CHECK (length(grievance_officer_name) BETWEEN 1 AND 100),
    -- The officer's job title, such as Proprietor.
    grievance_officer_designation text CONSTRAINT store_contact_grievance_officer_designation_length
                                       CHECK (length(grievance_officer_designation) BETWEEN 1 AND 100),
    -- Counts the changes, so that two admins cannot overwrite each other without noticing.
    version                       bigint NOT NULL DEFAULT 0,
    -- An admin types them in together, so no page ever shows half a contact.
    CONSTRAINT store_contact_all_or_none CHECK (
        num_nonnulls(support_email, support_phone, grievance_officer_name, grievance_officer_designation) IN (0, 4))
);
-- A new shop has no contact yet, and its pages show no seller until an admin types it in.
INSERT INTO invoice.store_contact DEFAULT VALUES;

-- The shop reads and changes the one row. It never adds a second one, and never takes the first away.
REVOKE INSERT, DELETE ON invoice.store_contact FROM pk_app;
