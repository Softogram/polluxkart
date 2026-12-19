-- Creates the shop's two database roles and its database. An administrator runs it once per database
-- server, with psql, PostgreSQL's command line program. See README.md in this folder.
-- Running it again is safe, and gives the roles the passwords that are set at that moment.

\set ON_ERROR_STOP on
\getenv app_password POLLUXKART_DATABASE_APP_PASSWORD
\getenv migrator_password POLLUXKART_DATABASE_MIGRATOR_PASSWORD
\if :{?database}
\else
  \set database polluxkart
\endif

-- pk_migrator owns the database and changes its structure. Only the migrate command uses it.
SELECT 'CREATE ROLE pk_migrator' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'pk_migrator') \gexec
ALTER ROLE pk_migrator LOGIN PASSWORD :'migrator_password';

-- pk_app is what the running shop uses. It gets its rights table by table, from the migrations.
SELECT 'CREATE ROLE pk_app' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'pk_app') \gexec
ALTER ROLE pk_app LOGIN PASSWORD :'app_password';

-- On AWS the administrator is not all-powerful, and may hand a database only to a role it belongs to.
GRANT pk_migrator TO CURRENT_USER;
SELECT format('CREATE DATABASE %I OWNER pk_migrator', :'database')
 WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = :'database') \gexec

REVOKE ALL ON DATABASE :"database" FROM PUBLIC;
GRANT CONNECT ON DATABASE :"database" TO pk_app;
