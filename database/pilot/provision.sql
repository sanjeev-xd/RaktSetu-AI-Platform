\set ON_ERROR_STOP on
BEGIN;
DO $guard$
BEGIN
  IF current_database() <> 'raktsetu_pilot'
     OR current_setting('server_version_num')::int / 10000 <> 18
     OR NOT EXISTS (SELECT FROM pg_database WHERE datname=current_database()
         AND pg_get_userbyid(datdba)=current_user AND shobj_description(oid,'pg_database') IS NULL)
     OR EXISTS (SELECT FROM pg_namespace WHERE nspname NOT IN ('public','information_schema')
                AND nspname NOT LIKE 'pg_%')
     OR EXISTS (SELECT FROM pg_class WHERE relnamespace='public'::regnamespace)
     OR EXISTS (SELECT FROM pg_proc WHERE pronamespace='public'::regnamespace)
     OR EXISTS (SELECT FROM pg_database WHERE datname='raktsetu_demo')
     OR EXISTS (SELECT FROM pg_roles WHERE rolname LIKE 'raktsetu%') THEN
    RAISE EXCEPTION 'Require a new isolated PostgreSQL 18 pilot database and owner';
  END IF;
END $guard$;
CREATE ROLE raktsetu_pilot_migrator NOLOGIN NOINHERIT;
CREATE ROLE raktsetu_pilot_app NOLOGIN NOINHERIT;
COMMENT ON DATABASE raktsetu_pilot IS 'raktsetu:controlled-pilot:v1';
REVOKE ALL ON DATABASE raktsetu_pilot FROM PUBLIC;
GRANT CONNECT ON DATABASE raktsetu_pilot TO raktsetu_pilot_migrator,raktsetu_pilot_app;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE,CREATE ON SCHEMA public TO raktsetu_pilot_migrator;
GRANT USAGE ON SCHEMA public TO raktsetu_pilot_app;
CREATE EXTENSION pgcrypto WITH SCHEMA public;
CREATE SCHEMA pilot_meta;
REVOKE ALL ON SCHEMA pilot_meta FROM PUBLIC;
GRANT USAGE,CREATE ON SCHEMA pilot_meta TO raktsetu_pilot_migrator;
GRANT USAGE ON SCHEMA pilot_meta TO raktsetu_pilot_app;
COMMIT;
