-- The thin bar with news above the header of every page for shoppers (#438): one sentence that an admin writes, such
-- as a day without deliveries, and no bar without one.
CREATE TABLE catalog.news_bar (
    -- One shop, so the table holds exactly one row, and this column makes sure.
    id       boolean PRIMARY KEY DEFAULT true CONSTRAINT news_bar_one_row CHECK (id),
    -- Plain text. Null when there is no bar. NewsBar.LONGEST is the same limit.
    sentence text CONSTRAINT news_bar_sentence_length CHECK (length(sentence) BETWEEN 1 AND 120),
    -- Counts the changes, so that two admins cannot overwrite each other without noticing.
    version  bigint NOT NULL DEFAULT 0
);
-- A new shop has no bar until an admin writes a sentence.
INSERT INTO catalog.news_bar DEFAULT VALUES;

-- The shop reads and changes the one row. It never adds a second one, and never takes the first away.
REVOKE INSERT, DELETE ON catalog.news_bar FROM pk_app;
