-- DRAFT ONLY — target-specific isolated restore rehearsal copy; never use for production.
-- Do not connect this script to any server except the exact guarded 5435 instance.
-- IMPORTANT: PostgreSQL roles are cluster-wide, not database-local. This
-- rehearsal creates roles for the entire server instance. Use only the
-- isolated PostgreSQL 18 instance at 127.0.0.1:5435 with data directory
-- C:\Users\<LOCAL_USER>\AppData\Local\RaktSetu\PostgreSQL18Rehearsal5435\data.
-- Purpose: create the dedicated migration roles and prerequisites for the
-- three coverage/snapshot migrations listed below. This file does not create
-- application tables or change ownership of existing application objects.
--
-- Required connection/execution identity:
--   * Connect only to database raktsetu_prod_restore_rehearsal_20261130 using an authorized PostgreSQL 18 superuser
--     session. The script deliberately requires superuser to keep the role,
--     membership, schema-grant, and REFERENCES grant setup atomic and explicit.
--   * Do not use the application credentials for this bootstrap.
--   * The migrator is created NOLOGIN as a fail-closed staging state. After this
--     transaction commits, set its password in psql using the interactive
--     `\password raktsetu_migrator` command, then enable login with
--     `ALTER ROLE raktsetu_migrator LOGIN;` as the authorized DBA. Never put a
--     password, hash, or secret in this file, a command argument, or logs. Do
--     not enable login until credential provisioning is complete.
--
-- Required order after this setup (run each target-specific migration only after
-- the preceding migration and its verification succeed):
--   1. phase9.3.10-coverage-assessments-rehearsal-5435-restore-20261130.sql
--   2. phase9.3.11B-coverage-source-version-rehearsal-5435-restore-20261130.sql
--   3. phase9.3.10.3-demand-snapshots-rehearsal-5435-restore-20261130.sql
--   4. phase10-temporary-references-grants-rehearsal-5435-restore-20261130.sql
--   5. phase10-blood-bank-request-assignments-rehearsal-5435-restore-20261130.sql
--   6. phase10.1-blood-request-fulfilment-rehearsal-5435-restore-20261130.sql
--   7. phase9.3-phase10-consolidated-cleanup-rehearsal-5435-restore-20261130.sql
-- Do not run the original Phase 9.3 cleanup; the final consolidated cleanup
-- validates its Phase 9.3 prerequisites and revokes temporary schema CREATE once.
--
-- Safety: any failed precondition or statement aborts the transaction. The
-- script refuses to reuse pre-existing role names with unknown attributes.
-- It does not create raktsetu_db_owner, grant role membership to raktsetu,
-- change existing object ownership, or revoke existing application grants.

BEGIN;
SET LOCAL search_path = pg_catalog;

DO $preflight$
DECLARE
    v_database_owner name;
    v_public_owner name;
    v_blood_requests_owner name;
    v_id_attnum smallint;
BEGIN
    IF current_database() <> 'raktsetu_prod_restore_rehearsal_20261130' THEN
        RAISE EXCEPTION 'Wrong database; expected raktsetu_prod_restore_rehearsal_20261130';
    END IF;

    IF inet_server_addr() IS DISTINCT FROM '127.0.0.1'::pg_catalog.inet THEN
        RAISE EXCEPTION 'Wrong server address; expected isolated server 127.0.0.1';
    END IF;
    IF current_setting('port') <> '5435' THEN
        RAISE EXCEPTION 'Wrong server port; expected isolated port 5435';
    END IF;
    IF pg_catalog.lower(
           pg_catalog.rtrim(
               pg_catalog.replace(current_setting('data_directory'), pg_catalog.chr(92), '/'),
               '/'
           )
       ) <> 'c:/users/hp world/appdata/local/raktsetu/postgresql18rehearsal5435/data' THEN
        RAISE EXCEPTION 'Wrong data directory; expected isolated PostgreSQL rehearsal directory';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_roles
        WHERE rolname = current_user AND rolsuper
    ) THEN
        RAISE EXCEPTION 'Role setup requires an authorized PostgreSQL superuser session';
    END IF;

    IF EXISTS (SELECT 1 FROM pg_catalog.pg_roles WHERE rolname = 'raktsetu_schema_owner')
       OR EXISTS (SELECT 1 FROM pg_catalog.pg_roles WHERE rolname = 'raktsetu_migrator') THEN
        RAISE EXCEPTION 'A migration role name already exists; inspect its attributes and memberships before proceeding';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_roles
        WHERE rolname = 'raktsetu' AND rolcanlogin
    ) THEN
        RAISE EXCEPTION 'Expected application login role raktsetu is missing or cannot log in';
    END IF;

    SELECT pg_catalog.pg_get_userbyid(d.datdba)
      INTO v_database_owner
      FROM pg_catalog.pg_database d
     WHERE d.datname = current_database();
    IF v_database_owner <> 'raktsetu' THEN
        RAISE EXCEPTION 'Unexpected database owner; expected raktsetu';
    END IF;

    SELECT pg_catalog.pg_get_userbyid(n.nspowner)
      INTO v_public_owner
      FROM pg_catalog.pg_namespace n
     WHERE n.nspname = 'public';
    IF v_public_owner <> 'pg_database_owner' THEN
        RAISE EXCEPTION 'Unexpected public schema owner; expected pg_database_owner';
    END IF;

    IF pg_catalog.to_regclass('public.blood_requests') IS NULL THEN
        RAISE EXCEPTION 'Required public.blood_requests table is missing';
    END IF;

    SELECT a.attnum
      INTO v_id_attnum
      FROM pg_catalog.pg_attribute a
     WHERE a.attrelid = pg_catalog.to_regclass('public.blood_requests')
       AND a.attname = 'id'
       AND a.atttypid = 'uuid'::pg_catalog.regtype
       AND a.attnotnull
       AND NOT a.attisdropped;
    IF v_id_attnum IS NULL OR NOT EXISTS (
        SELECT 1
          FROM pg_catalog.pg_constraint c
         WHERE c.conrelid = pg_catalog.to_regclass('public.blood_requests')
           AND c.contype = 'p'
           AND c.conkey = ARRAY[v_id_attnum]::smallint[]
    ) THEN
        RAISE EXCEPTION 'public.blood_requests(id) must be a NOT NULL UUID primary key';
    END IF;

    SELECT pg_catalog.pg_get_userbyid(c.relowner)
      INTO v_blood_requests_owner
      FROM pg_catalog.pg_class c
     WHERE c.oid = pg_catalog.to_regclass('public.blood_requests');
    IF v_blood_requests_owner <> 'raktsetu' THEN
        RAISE EXCEPTION 'Unexpected blood_requests owner; expected raktsetu';
    END IF;
END;
$preflight$;

CREATE ROLE raktsetu_schema_owner
    NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;

CREATE ROLE raktsetu_migrator
    NOLOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;

-- Explicit SET is allowed; automatic inheritance and ADMIN OPTION are denied.
GRANT raktsetu_schema_owner TO raktsetu_migrator
    WITH INHERIT FALSE, SET TRUE, ADMIN FALSE;

-- Grants are scoped to the dedicated schema-owner role. No grants are made to
-- the application role, and existing table/view ownership is unchanged.
-- Because this is executed by a superuser, PostgreSQL records this schema
-- privilege grant as made by the object owner. The preflight requires public
-- to be owned by pg_database_owner, which cleanup verifies as the grantor.
GRANT USAGE, CREATE ON SCHEMA public TO raktsetu_schema_owner;
GRANT REFERENCES (id) ON TABLE public.blood_requests TO raktsetu_schema_owner;

COMMIT;

-- Separate secure activation step after interactive credential provisioning:
--   psql> \password raktsetu_migrator
--   psql> ALTER ROLE raktsetu_migrator LOGIN;
-- Both lines above are instructions, not executed SQL in this draft.
