-- The platform schema is for tables the program itself needs, such as job locks and stored events.
-- Flyway has already created the schema, and pk_migrator owns it.
GRANT USAGE ON SCHEMA platform TO pk_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA platform GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO pk_app;

-- citext compares text without regard to case, for emails and coupon codes. pg_trgm finds misspelled words.
-- They go into public, which every connection can see. Anywhere else, PostgreSQL would not find the citext
-- comparison and would quietly fall back to one that does regard case.
CREATE EXTENSION IF NOT EXISTS citext SCHEMA public;
CREATE EXTENSION IF NOT EXISTS pg_trgm SCHEMA public;
