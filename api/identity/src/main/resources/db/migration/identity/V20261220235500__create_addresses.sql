-- What the shopper wants to be called. Nobody has to say it.
ALTER TABLE identity.users
    ADD COLUMN name text CONSTRAINT users_name_ck CHECK (char_length(name) BETWEEN 1 AND 100);

-- Where a shopper wants their orders. An order keeps a copy, so these may change at any time.
CREATE TABLE identity.addresses (
    id         uuid        PRIMARY KEY DEFAULT uuidv7(),
    user_id    uuid        NOT NULL REFERENCES identity.users (id) ON DELETE CASCADE,
    -- Of whoever takes the parcel, with the number that the courier calls.
    name       text        NOT NULL CONSTRAINT addresses_name_ck CHECK (char_length(name) BETWEEN 1 AND 100),
    phone      text        NOT NULL CONSTRAINT addresses_phone_ck CHECK (phone ~ '^[6-9][0-9]{9}$'),
    line1      text        NOT NULL CONSTRAINT addresses_line1_ck CHECK (char_length(line1) BETWEEN 1 AND 100),
    line2      text        CONSTRAINT addresses_line2_ck CHECK (char_length(line2) BETWEEN 1 AND 100),
    landmark   text        CONSTRAINT addresses_landmark_ck CHECK (char_length(landmark) BETWEEN 1 AND 100),
    city       text        NOT NULL CONSTRAINT addresses_city_ck CHECK (char_length(city) BETWEEN 1 AND 50),
    -- The name of an IndianState in the code, which knows its GST number.
    state      text        NOT NULL CONSTRAINT addresses_state_ck CHECK (state <> ''),
    pincode    text        NOT NULL CONSTRAINT addresses_pincode_ck CHECK (pincode ~ '^[1-9][0-9]{5}$'),
    created_at timestamptz NOT NULL,
    -- When the shopper chose it as their default. The last choice counts, and without any the oldest
    -- address does. So there is always exactly one, whatever happens at the same moment.
    chosen_at  timestamptz
);

CREATE INDEX addresses_user_id_idx ON identity.addresses (user_id);
