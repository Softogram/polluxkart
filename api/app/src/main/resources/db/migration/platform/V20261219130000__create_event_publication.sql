-- What happened in one service and which listener still has to hear of it, so that a restart loses nothing.
-- The library Spring Modulith reads and writes it, and gives the columns their names. The program itself
-- retries, gives up and cleans up: see EventRetry and EventCleanup.
CREATE TABLE platform.event_publication (
    id                     uuid        PRIMARY KEY,
    listener_id            text        NOT NULL,
    event_type             text        NOT NULL,
    serialized_event       text        NOT NULL,
    publication_date       timestamptz NOT NULL,
    completion_date        timestamptz,
    status                 text        NOT NULL,
    completion_attempts    integer     NOT NULL,
    last_resubmission_date timestamptz NOT NULL
);

-- Nearly every row is finished, and the program looks for the others every minute.
CREATE INDEX event_publication_unfinished_idx ON platform.event_publication (publication_date)
    WHERE completion_date IS NULL;
CREATE INDEX event_publication_completion_date_idx ON platform.event_publication (completion_date);
