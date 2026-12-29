-- How a category looks in the tiles of the front page and in the menu (#436): an icon from a fixed list, and a
-- picture that an admin uploaded. The picture wins when both are there, and a parcel stands in for neither.

ALTER TABLE catalog.categories
    -- What the icon shows, in our own words. The website draws each with a drawing of its own, so a new name of
    -- a drawing in the website's library never changes a row. The list is CategoryIcon's.
    ADD COLUMN icon       text
               CONSTRAINT categories_icon_known CHECK (icon IN (
                   'PHONE', 'TABLET', 'LAPTOP', 'COMPUTER', 'HEADPHONES', 'SPEAKER', 'TELEVISION', 'CAMERA',
                   'GAMING', 'SMARTWATCH', 'CHARGER', 'POWER_BANK', 'CABLE', 'STORAGE', 'NETWORKING', 'PRINTER',
                   'KEYBOARD', 'SMART_HOME', 'SECURITY_CAMERA', 'KITCHEN', 'REFRIGERATOR', 'WASHING_MACHINE',
                   'AIR_CONDITIONER', 'FAN')),
    -- From the media service, so without a foreign key. A picture is never deleted there.
    ADD COLUMN picture_id uuid,
    -- Only a category at the top has a tile, so only it has a look.
    ADD CONSTRAINT categories_look_only_at_the_top
        CHECK (parent_id IS NULL OR (icon IS NULL AND picture_id IS NULL));
