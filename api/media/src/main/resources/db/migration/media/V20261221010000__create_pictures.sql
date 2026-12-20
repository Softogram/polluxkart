-- The pictures that admins have uploaded. The files themselves are in Amazon's storage, each picture in
-- several sizes. Their names are made from the content, so none can ever replace another.

-- A picture never changes and never goes, because an old page or email may still show it. So the running
-- shop may not even do it by mistake.
GRANT USAGE ON SCHEMA media TO pk_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA media GRANT SELECT, INSERT ON TABLES TO pk_app;

CREATE TABLE media.pictures (
    id          uuid        PRIMARY KEY DEFAULT uuidv7(),
    -- SHA-256 of what the admin sent. The names of the files begin with it.
    sha256      text        NOT NULL
                CONSTRAINT pictures_sha256_uq UNIQUE
                CONSTRAINT pictures_sha256_form CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    -- What was sent, in pixels. The sizes of the files follow from it.
    width       integer     NOT NULL CONSTRAINT pictures_width_range CHECK (width > 0),
    height      integer     NOT NULL CONSTRAINT pictures_height_range CHECK (height > 0),
    uploaded_at timestamptz NOT NULL
);
