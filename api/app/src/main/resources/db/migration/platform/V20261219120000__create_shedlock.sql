-- Which job is running, so that two servers never run it at once. The library ShedLock reads and writes
-- it, and gives the columns their names. A row says "until when at the latest", so a server that dies in
-- the middle of a job does not block it for ever.
CREATE TABLE platform.shedlock (
    name       text        PRIMARY KEY,
    lock_until timestamptz NOT NULL,
    locked_at  timestamptz NOT NULL,
    locked_by  text        NOT NULL
);
