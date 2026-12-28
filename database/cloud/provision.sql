\set ON_ERROR_STOP on
-- Run once as owner of a dedicated database in an isolated project.
BEGIN;
DO $check$
BEGIN
    IF current_database() <> 'raktsetu_demo'
       OR current_setting('server_version_num')::int / 10000 <> 18
       OR NOT EXISTS (SELECT FROM pg_database WHERE datname = current_database()
                      AND pg_get_userbyid(datdba) = current_user)
       OR EXISTS (SELECT FROM pg_class WHERE relnamespace = 'public'::regnamespace)
       OR to_regnamespace('raktsetu_meta') IS NOT NULL THEN
        RAISE EXCEPTION 'Expected an empty dedicated PostgreSQL 18 demo database owned by this login';
    END IF;
END $check$;
COMMENT ON DATABASE raktsetu_demo IS 'raktsetu:synthetic-demo:v1';
-- Never take over pre-existing roles. Logins start without passwords.
CREATE ROLE raktsetu_migrator LOGIN;
CREATE ROLE raktsetu_persistent_app LOGIN;
REVOKE ALL ON DATABASE raktsetu_demo FROM PUBLIC;
GRANT CONNECT ON DATABASE raktsetu_demo TO raktsetu_migrator, raktsetu_persistent_app;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO raktsetu_migrator;
CREATE EXTENSION IF NOT EXISTS pgcrypto WITH SCHEMA public;
CREATE SCHEMA raktsetu_meta;
REVOKE ALL ON SCHEMA raktsetu_meta FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA raktsetu_meta TO raktsetu_migrator;
CREATE TABLE raktsetu_meta.environment (
    purpose text PRIMARY KEY CHECK (purpose = 'synthetic-demo')
);
INSERT INTO raktsetu_meta.environment VALUES ('synthetic-demo');
GRANT SELECT ON raktsetu_meta.environment TO raktsetu_migrator;
COMMIT;
