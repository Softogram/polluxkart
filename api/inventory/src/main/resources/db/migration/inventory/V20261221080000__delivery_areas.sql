-- Delivery areas that admins add (#327). They replace the 36 state zones of #122.
-- An area covers states, districts, pincodes and circles around a point. The areas stand in an order that
-- admins choose: for a pincode, the first area that covers it answers, and "Everywhere else" answers when
-- none does. Nothing here stores which area answers for a pincode: the views below work it out each time.

-- The zones become the list of states. The pincodes keep pointing at it, and the parts below point at it too.
-- Its other columns are read once more, below, and then dropped.
ALTER TABLE inventory.delivery_zones RENAME TO states;
ALTER TABLE inventory.states RENAME CONSTRAINT delivery_zones_pkey TO states_pkey;
ALTER TABLE inventory.pincodes RENAME CONSTRAINT pincodes_state_is_a_zone TO pincodes_state_known;

CREATE TABLE inventory.delivery_areas (
    id               uuid    PRIMARY KEY DEFAULT uuidv7(),
    -- Such as "Delhi city". Unique without regard to case, see the index below.
    name             text    NOT NULL CONSTRAINT delivery_areas_name_length CHECK (char_length(name) BETWEEN 1 AND 60),
    -- True for exactly one row, which answers for every pincode that no other area covers.
    everywhere_else  boolean NOT NULL DEFAULT false,
    -- Its place in the list: the smallest answers first. "Everywhere else" has none, and always answers last.
    position         integer,
    -- NOT_DECIDED: shoppers read that the shop cannot say yet. IN_DAYS: delivered in fewest_days to most_days.
    -- NOT_DELIVERED: the shop does not deliver here.
    rule             text    NOT NULL DEFAULT 'NOT_DECIDED' CONSTRAINT delivery_areas_rule_known
                     CHECK (rule IN ('NOT_DECIDED', 'IN_DAYS', 'NOT_DELIVERED')),
    -- Days from the order to the shopper's door. Only an area that the shop delivers to has them.
    fewest_days      integer,
    most_days        integer,
    -- Whether a shopper here may pay the courier in cash. Only where the shop delivers.
    cash_on_delivery boolean NOT NULL DEFAULT false,
    -- Counts the changes, so that two admins cannot overwrite each other without noticing.
    version          bigint  NOT NULL DEFAULT 0,
    CONSTRAINT delivery_areas_days_only_in_days CHECK (
        CASE WHEN rule = 'IN_DAYS' THEN fewest_days IS NOT NULL AND most_days IS NOT NULL
             ELSE fewest_days IS NULL AND most_days IS NULL END),
    CONSTRAINT delivery_areas_days_in_order CHECK (1 <= fewest_days AND fewest_days <= most_days AND most_days <= 30),
    CONSTRAINT delivery_areas_cash_only_where_delivered CHECK (NOT cash_on_delivery OR rule = 'IN_DAYS'),
    CONSTRAINT delivery_areas_everywhere_else_last CHECK (everywhere_else = (position IS NULL)),
    CONSTRAINT delivery_areas_everywhere_else_named CHECK (NOT everywhere_else OR name = 'Everywhere else'),
    -- Checked at the end of the transaction, so that a new order can be written one row after another.
    CONSTRAINT delivery_areas_position_uq UNIQUE (position) DEFERRABLE INITIALLY DEFERRED,
    -- For the foreign key of the parts, which may only belong to an area that is not "Everywhere else".
    CONSTRAINT delivery_areas_id_kind_uq UNIQUE (id, everywhere_else)
);
CREATE UNIQUE INDEX delivery_areas_name_uq ON inventory.delivery_areas (lower(name));
CREATE UNIQUE INDEX delivery_areas_one_everywhere_else ON inventory.delivery_areas (everywhere_else)
    WHERE everywhere_else;

-- What each area covers. One row for each state, district, pincode or circle.
CREATE TABLE inventory.delivery_area_parts (
    id                 uuid          PRIMARY KEY DEFAULT uuidv7(),
    area_id            uuid          NOT NULL,
    -- Always false. With the foreign key below, it makes sure that "Everywhere else" has no parts.
    of_everywhere_else boolean       NOT NULL DEFAULT false
                       CONSTRAINT delivery_area_parts_not_of_everywhere_else CHECK (NOT of_everywhere_else),
    kind               text          NOT NULL CONSTRAINT delivery_area_parts_kind_known
                       CHECK (kind IN ('STATE', 'DISTRICT', 'PINCODE', 'CIRCLE')),
    state              text          CONSTRAINT delivery_area_parts_state_known REFERENCES inventory.states (state),
    -- As the directory names it after the import tidied it, such as "Lucknow".
    district           text          CONSTRAINT delivery_area_parts_district_named
                       CHECK (char_length(district) BETWEEN 1 AND 80),
    pincode            text          CONSTRAINT delivery_area_parts_pincode_six_digits
                       CHECK (pincode ~ '^[1-9][0-9]{5}$'),
    -- The middle of a circle, inside India, with six decimals, which is about ten centimetres.
    latitude           numeric(8, 6) CONSTRAINT delivery_area_parts_latitude_in_india CHECK (latitude BETWEEN 6 AND 38),
    longitude          numeric(8, 6) CONSTRAINT delivery_area_parts_longitude_in_india
                       CHECK (longitude BETWEEN 68 AND 98),
    -- From the middle to the edge, from 1 to 500 km.
    radius_metres      integer       CONSTRAINT delivery_area_parts_radius_range
                       CHECK (radius_metres BETWEEN 1000 AND 500000),
    -- Each kind has its own columns, and no others.
    CONSTRAINT delivery_area_parts_shape CHECK (CASE kind
        WHEN 'STATE'    THEN state IS NOT NULL AND num_nonnulls(district, pincode, latitude, longitude, radius_metres) = 0
        WHEN 'DISTRICT' THEN state IS NOT NULL AND district IS NOT NULL
                             AND num_nonnulls(pincode, latitude, longitude, radius_metres) = 0
        WHEN 'PINCODE'  THEN pincode IS NOT NULL AND num_nonnulls(state, district, latitude, longitude, radius_metres) = 0
        ELSE num_nonnulls(latitude, longitude, radius_metres) = 3 AND num_nonnulls(state, district, pincode) = 0
    END),
    CONSTRAINT delivery_area_parts_area FOREIGN KEY (area_id, of_everywhere_else)
               REFERENCES inventory.delivery_areas (id, everywhere_else) ON DELETE CASCADE
);
CREATE INDEX delivery_area_parts_area_idx ON inventory.delivery_area_parts (area_id);
-- One area names a state, a district or a pincode once.
CREATE UNIQUE INDEX delivery_area_parts_state_uq ON inventory.delivery_area_parts (area_id, state)
    WHERE kind = 'STATE';
CREATE UNIQUE INDEX delivery_area_parts_district_uq ON inventory.delivery_area_parts (area_id, state, district)
    WHERE kind = 'DISTRICT';
CREATE UNIQUE INDEX delivery_area_parts_pincode_uq ON inventory.delivery_area_parts (area_id, pincode)
    WHERE kind = 'PINCODE';
-- To find the areas of one pincode.
CREATE INDEX delivery_area_parts_place_idx ON inventory.delivery_area_parts (state, district)
    WHERE kind IN ('STATE', 'DISTRICT');
CREATE INDEX delivery_area_parts_pincode_idx ON inventory.delivery_area_parts (pincode) WHERE kind = 'PINCODE';

-- The list as a whole: the version of its order, and which area is "Everywhere else".
CREATE TABLE inventory.delivery_area_list (
    -- One list for the whole shop, so the table holds exactly one row, and this column makes sure.
    id              boolean PRIMARY KEY DEFAULT true CONSTRAINT delivery_area_list_one_row CHECK (id),
    -- Points at "Everywhere else", so that nobody can delete it.
    everywhere_else uuid    NOT NULL CONSTRAINT delivery_area_list_keeps_everywhere_else
                    REFERENCES inventory.delivery_areas (id),
    -- Grows when an area is added, deleted or moved, so that a move from an older list is refused.
    version         bigint  NOT NULL DEFAULT 0
);

-- "Everywhere else", as every zone began in #122: not decided.
WITH everywhere_else AS (
    INSERT INTO inventory.delivery_areas (name, everywhere_else) VALUES ('Everywhere else', true) RETURNING id
)
INSERT INTO inventory.delivery_area_list (everywhere_else) SELECT id FROM everywhere_else;

-- Each state that an admin decided under #122 becomes an area of that state alone, named as the state is
-- written, such as "Jammu and Kashmir", with the same rule and days. A state that nobody decided becomes no
-- area: "Everywhere else" answers for it with the same "not decided". So no answer changes. States never
-- overlap, so their order changes nothing either.
WITH decided AS (
    SELECT state, rule, fewest_days, most_days,
           replace(initcap(replace(state, '_', ' ')), ' And ', ' and ') AS name
      FROM inventory.states
     WHERE rule <> 'NOT_DECIDED'
), areas AS (
    INSERT INTO inventory.delivery_areas (name, position, rule, fewest_days, most_days)
    SELECT name, row_number() OVER (ORDER BY name), rule, fewest_days, most_days FROM decided
    RETURNING id, name
)
INSERT INTO inventory.delivery_area_parts (area_id, kind, state)
SELECT areas.id, 'STATE', decided.state FROM areas JOIN decided USING (name);

-- The states keep only their names, and the shop only reads them.
ALTER TABLE inventory.states DROP COLUMN rule, DROP COLUMN fewest_days, DROP COLUMN most_days, DROP COLUMN version;
REVOKE UPDATE ON inventory.states FROM pk_app;

-- The shop adds, changes and deletes areas, but never makes another one "Everywhere else", or that one an
-- ordinary area: it may change every column but everywhere_else and id.
REVOKE UPDATE ON inventory.delivery_areas FROM pk_app;
GRANT UPDATE (name, position, rule, fewest_days, most_days, cash_on_delivery, version)
    ON inventory.delivery_areas TO pk_app;
-- A part is added or deleted, never changed.
REVOKE UPDATE ON inventory.delivery_area_parts FROM pk_app;
-- The one row of the list: only its version changes.
REVOKE INSERT, UPDATE, DELETE ON inventory.delivery_area_list FROM pk_app;
GRANT UPDATE (version) ON inventory.delivery_area_list TO pk_app;

-- The point of each pincode: the median of the points of its post offices in the directory, inside India.
-- A pincode without one is never inside a circle.
ALTER TABLE inventory.pincodes
    ADD COLUMN latitude  numeric(8, 6) CONSTRAINT pincodes_latitude_in_india CHECK (latitude BETWEEN 6 AND 38),
    ADD COLUMN longitude numeric(8, 6) CONSTRAINT pincodes_longitude_in_india CHECK (longitude BETWEEN 68 AND 98),
    ADD CONSTRAINT pincodes_point_whole CHECK ((latitude IS NULL) = (longitude IS NULL));
-- For the parts of kind DISTRICT, which name a district of a state.
DROP INDEX inventory.pincodes_state_idx;
CREATE INDEX pincodes_place_idx ON inventory.pincodes (state, district);

-- The distance between two points along the surface of the Earth, in metres, by the haversine formula, with
-- the Earth's mean radius. least() keeps the inner value at 1 at most, which rounding can push a hair above.
CREATE FUNCTION inventory.metres_between(
    from_latitude numeric, from_longitude numeric, to_latitude numeric, to_longitude numeric)
RETURNS double precision
LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE
RETURN 2 * 6371008.8 * asin(sqrt(least(1,
      sin(radians((to_latitude - from_latitude)::double precision) / 2) ^ 2
    + cos(radians(from_latitude::double precision)) * cos(radians(to_latitude::double precision))
      * sin(radians((to_longitude - from_longitude)::double precision) / 2) ^ 2)));

-- Whether a point lies in a circle. Measured to the nearest metre, so a point on the edge is inside. First a
-- quick test against a box around the circle, a kilometre larger on each side, which needs no trigonometry
-- for most points. A degree of latitude is 111,195 metres; a degree of longitude is shorter by the cosine of
-- the latitude, taken at the edge of the box nearest the pole, where it is shortest.
CREATE FUNCTION inventory.in_circle(
    latitude numeric, longitude numeric, middle_latitude numeric, middle_longitude numeric, radius_metres integer)
RETURNS boolean
LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE
RETURN abs(latitude - middle_latitude) <= (radius_metres + 1000) / 111195.0
   AND abs(longitude - middle_longitude) <= (radius_metres + 1000)
       / (111195.0 * cos(radians(least(abs(middle_latitude) + (radius_metres + 1000) / 111195.0, 89)::double precision)))
   AND round(inventory.metres_between(middle_latitude, middle_longitude, latitude, longitude)) <= radius_metres;

-- Every pair of a pincode and a part of an area that covers it, with how far it is from the middle of a
-- circle. The one place that says what "covers" means. A question about one pincode reaches each of the four
-- parts below through an index.
CREATE VIEW inventory.delivery_coverage AS
    SELECT p.pincode, part.area_id, part.id AS part_id, part.kind, NULL::integer AS metres
      FROM inventory.delivery_area_parts part
      JOIN inventory.pincodes p ON p.state = part.state
     WHERE part.kind = 'STATE'
    UNION ALL
    SELECT p.pincode, part.area_id, part.id, part.kind, NULL
      FROM inventory.delivery_area_parts part
      JOIN inventory.pincodes p ON p.state = part.state AND p.district = part.district
     WHERE part.kind = 'DISTRICT'
    UNION ALL
    SELECT p.pincode, part.area_id, part.id, part.kind, NULL
      FROM inventory.delivery_area_parts part
      JOIN inventory.pincodes p ON p.pincode = part.pincode
     WHERE part.kind = 'PINCODE'
    UNION ALL
    SELECT p.pincode, part.area_id, part.id, part.kind,
           round(inventory.metres_between(part.latitude, part.longitude, p.latitude, p.longitude))::integer
      FROM inventory.delivery_area_parts part
      JOIN inventory.pincodes p
        ON inventory.in_circle(p.latitude, p.longitude, part.latitude, part.longitude, part.radius_metres)
     WHERE part.kind = 'CIRCLE';

-- For every pincode of the directory, the area that answers for it: the first in the list that covers it, or
-- "Everywhere else".
CREATE VIEW inventory.delivery_answers AS
    SELECT p.pincode, coalesce(first.area_id, list.everywhere_else) AS area_id
      FROM inventory.pincodes p
     CROSS JOIN inventory.delivery_area_list list
      LEFT JOIN (SELECT DISTINCT ON (c.pincode) c.pincode, c.area_id
                   FROM inventory.delivery_coverage c
                   JOIN inventory.delivery_areas a ON a.id = c.area_id
                  ORDER BY c.pincode, a.position) first ON first.pincode = p.pincode;

-- The shop reads the views, and writes nothing through them.
REVOKE INSERT, UPDATE, DELETE ON inventory.delivery_coverage, inventory.delivery_answers FROM pk_app;
