-- Where the shop delivers, and how many days it takes (#122).
-- A zone is one state or union territory. An admin says for each one whether the shop delivers there and in how
-- many days. Each pincode belongs to the zone of its state, as the India Post directory names it.
CREATE TABLE inventory.delivery_zones (
    -- The name of the state in IndianState, the same that addresses use.
    state       text    PRIMARY KEY,
    -- NOT_DECIDED: nobody has said anything yet, so shoppers read that the shop cannot say.
    -- IN_DAYS: the shop delivers in fewest_days to most_days days. NOT_DELIVERED: the shop does not deliver here.
    rule        text    NOT NULL DEFAULT 'NOT_DECIDED' CONSTRAINT delivery_zones_rule_known
                CHECK (rule IN ('NOT_DECIDED', 'IN_DAYS', 'NOT_DELIVERED')),
    -- Days from the order to the shopper's door. Only a zone that the shop delivers to has them.
    fewest_days integer,
    most_days   integer,
    -- Counts the changes, so that two admins cannot overwrite each other without noticing.
    version     bigint  NOT NULL DEFAULT 0,
    CONSTRAINT delivery_zones_days_only_in_days CHECK (
        CASE WHEN rule = 'IN_DAYS' THEN fewest_days IS NOT NULL AND most_days IS NOT NULL
             ELSE fewest_days IS NULL AND most_days IS NULL END),
    CONSTRAINT delivery_zones_days_in_order CHECK (1 <= fewest_days AND fewest_days <= most_days AND most_days <= 30)
);

INSERT INTO inventory.delivery_zones (state) VALUES
    ('JAMMU_AND_KASHMIR'),
    ('HIMACHAL_PRADESH'),
    ('PUNJAB'),
    ('CHANDIGARH'),
    ('UTTARAKHAND'),
    ('HARYANA'),
    ('DELHI'),
    ('RAJASTHAN'),
    ('UTTAR_PRADESH'),
    ('BIHAR'),
    ('SIKKIM'),
    ('ARUNACHAL_PRADESH'),
    ('NAGALAND'),
    ('MANIPUR'),
    ('MIZORAM'),
    ('TRIPURA'),
    ('MEGHALAYA'),
    ('ASSAM'),
    ('WEST_BENGAL'),
    ('JHARKHAND'),
    ('ODISHA'),
    ('CHHATTISGARH'),
    ('MADHYA_PRADESH'),
    ('GUJARAT'),
    ('DADRA_AND_NAGAR_HAVELI_AND_DAMAN_AND_DIU'),
    ('MAHARASHTRA'),
    ('KARNATAKA'),
    ('GOA'),
    ('LAKSHADWEEP'),
    ('KERALA'),
    ('TAMIL_NADU'),
    ('PUDUCHERRY'),
    ('ANDAMAN_AND_NICOBAR_ISLANDS'),
    ('TELANGANA'),
    ('ANDHRA_PRADESH'),
    ('LADAKH');

-- The shop changes a zone. It never adds one and never takes one away: there are exactly these 36.
REVOKE INSERT, DELETE ON inventory.delivery_zones FROM pk_app;

-- Every pincode of the India Post directory that somebody imported, with its district and its state.
CREATE TABLE inventory.pincodes (
    -- Text, never a number: six digits, and the first is never 0.
    pincode  text PRIMARY KEY CONSTRAINT pincodes_pincode_six_digits CHECK (pincode ~ '^[1-9][0-9]{5}$'),
    district text NOT NULL CONSTRAINT pincodes_district_named CHECK (char_length(district) BETWEEN 1 AND 80),
    state    text NOT NULL CONSTRAINT pincodes_state_is_a_zone REFERENCES inventory.delivery_zones (state)
);
-- How many pincodes each zone has, for the page of the admins.
CREATE INDEX pincodes_state_idx ON inventory.pincodes (state);

-- The import adds and changes pincodes. It never deletes one: a file of one state must not empty the others.
REVOKE DELETE ON inventory.pincodes FROM pk_app;
