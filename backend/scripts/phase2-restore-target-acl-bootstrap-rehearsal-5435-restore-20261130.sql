-- DRAFT ONLY — independently reviewed as source, not yet executed.
-- Restore-target ACL bootstrap for the isolated rehearsal database only.
-- Connect as an authorized rehearsal superuser to:
--   127.0.0.1:5435/raktsetu_prod_restore_rehearsal_20261130
-- Data directory must be:
--   C:\Users\<LOCAL_USER>\AppData\Local\RaktSetu\PostgreSQL18Rehearsal5435\data
-- Never connect this file to port 5432 or to database raktsetu.
--
-- This script does not create or alter roles, does not grant role membership,
-- and does not revoke any privilege. It grants only a missing privilege from
-- this set, and only when its provenance is absent rather than unexpected:
--   * USAGE on schema public for raktsetu_schema_owner
--   * CREATE on schema public for raktsetu_schema_owner, non-grantable,
--     with grantor pg_database_owner
--   * REFERENCES(id) on public.blood_requests for raktsetu_schema_owner
-- A direct privilege with an unexpected grantor or GRANT OPTION aborts the
-- transaction before any GRANT. Effective USAGE through the standard PUBLIC
-- grant from pg_database_owner is left unchanged.

BEGIN;
SET LOCAL search_path = pg_catalog;

DO $acl_bootstrap$
DECLARE
    v_database_owner name;
    v_public_owner name;
    v_blood_requests_owner name;
    v_id_attnum smallint;
    v_schema_owner oid;
    v_direct_usage boolean;
    v_bad_usage boolean;
    v_public_usage boolean;
    v_bad_public_usage boolean;
    v_good_create boolean;
    v_bad_create boolean;
    v_good_references boolean;
    v_bad_references boolean;
    v_profiles_references boolean;
    v_users_references boolean;
    v_inventory_references boolean;
    v_grant_usage boolean := false;
    v_grant_create boolean := false;
    v_grant_references boolean := false;
BEGIN
    IF current_database() <> 'raktsetu_prod_restore_rehearsal_20261130' THEN
        RAISE EXCEPTION 'Wrong database; expected raktsetu_prod_restore_rehearsal_20261130';
    END IF;
    IF inet_server_addr() IS DISTINCT FROM '127.0.0.1'::pg_catalog.inet
       OR inet_server_port() <> 5435
       OR pg_catalog.lower(
              pg_catalog.rtrim(
                  pg_catalog.replace(current_setting('data_directory'), pg_catalog.chr(92), '/'),
                  '/'
              )
          ) <> 'c:/users/hp world/appdata/local/raktsetu/postgresql18rehearsal5435/data' THEN
        RAISE EXCEPTION 'Wrong PostgreSQL target; expected the exact isolated rehearsal cluster';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_roles
        WHERE rolname = current_user AND rolsuper
    ) THEN
        RAISE EXCEPTION 'ACL bootstrap requires an authorized PostgreSQL superuser session';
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

    SELECT oid INTO v_schema_owner
      FROM pg_catalog.pg_roles
     WHERE rolname = 'raktsetu_schema_owner';
    IF v_schema_owner IS NULL THEN
        RAISE EXCEPTION 'raktsetu_schema_owner is missing; this script does not create roles';
    END IF;
    IF EXISTS (
        SELECT 1 FROM pg_catalog.pg_roles
        WHERE oid = v_schema_owner
          AND (rolcanlogin OR rolinherit OR rolsuper OR rolcreatedb
               OR rolcreaterole OR rolreplication OR rolbypassrls)
    ) THEN
        RAISE EXCEPTION 'raktsetu_schema_owner does not match the restricted NOLOGIN role design';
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

    SELECT EXISTS (
        SELECT 1
          FROM pg_catalog.pg_namespace n
          CROSS JOIN LATERAL pg_catalog.aclexplode(n.nspacl) acl
         WHERE n.nspname = 'public'
           AND acl.grantee = v_schema_owner
           AND acl.privilege_type = 'USAGE'
    ) INTO v_direct_usage;
    SELECT EXISTS (
        SELECT 1
          FROM pg_catalog.pg_namespace n
          CROSS JOIN LATERAL pg_catalog.aclexplode(n.nspacl) acl
          JOIN pg_catalog.pg_roles grantor ON grantor.oid = acl.grantor
         WHERE n.nspname = 'public'
           AND acl.grantee = v_schema_owner
           AND acl.privilege_type = 'USAGE'
           AND (grantor.rolname <> 'pg_database_owner' OR acl.is_grantable)
    ) INTO v_bad_usage;
    IF v_bad_usage THEN
        RAISE EXCEPTION 'Unexpected USAGE ACL provenance for raktsetu_schema_owner';
    END IF;

    SELECT EXISTS (
        SELECT 1
          FROM pg_catalog.pg_namespace n
          CROSS JOIN LATERAL pg_catalog.aclexplode(
              COALESCE(n.nspacl, pg_catalog.acldefault('n', n.nspowner))
          ) acl
          JOIN pg_catalog.pg_roles grantor ON grantor.oid = acl.grantor
         WHERE n.nspname = 'public'
           AND acl.grantee = 0
           AND acl.privilege_type = 'USAGE'
           AND grantor.rolname = 'pg_database_owner'
           AND NOT acl.is_grantable
    ) INTO v_public_usage;
    SELECT EXISTS (
        SELECT 1
          FROM pg_catalog.pg_namespace n
          CROSS JOIN LATERAL pg_catalog.aclexplode(
              COALESCE(n.nspacl, pg_catalog.acldefault('n', n.nspowner))
          ) acl
          JOIN pg_catalog.pg_roles grantor ON grantor.oid = acl.grantor
         WHERE n.nspname = 'public'
           AND acl.grantee = 0
           AND acl.privilege_type = 'USAGE'
           AND (grantor.rolname <> 'pg_database_owner' OR acl.is_grantable)
    ) INTO v_bad_public_usage;
    IF v_bad_public_usage THEN
        RAISE EXCEPTION 'Unexpected PUBLIC USAGE provenance on schema public';
    END IF;
    IF NOT v_direct_usage AND NOT v_public_usage THEN
        v_grant_usage := true;
    END IF;

    SELECT EXISTS (
        SELECT 1
          FROM pg_catalog.pg_namespace n
          CROSS JOIN LATERAL pg_catalog.aclexplode(n.nspacl) acl
          JOIN pg_catalog.pg_roles grantor ON grantor.oid = acl.grantor
         WHERE n.nspname = 'public'
           AND acl.grantee = v_schema_owner
           AND acl.privilege_type = 'CREATE'
           AND grantor.rolname = 'pg_database_owner'
           AND NOT acl.is_grantable
    ) INTO v_good_create;
    SELECT EXISTS (
        SELECT 1
          FROM pg_catalog.pg_namespace n
          CROSS JOIN LATERAL pg_catalog.aclexplode(n.nspacl) acl
          LEFT JOIN pg_catalog.pg_roles grantor ON grantor.oid = acl.grantor
         WHERE n.nspname = 'public'
           AND acl.grantee = v_schema_owner
           AND acl.privilege_type = 'CREATE'
           AND (grantor.rolname IS DISTINCT FROM 'pg_database_owner' OR acl.is_grantable)
    ) INTO v_bad_create;
    IF v_bad_create THEN
        RAISE EXCEPTION 'Unexpected CREATE ACL provenance for raktsetu_schema_owner';
    END IF;
    IF NOT v_good_create THEN
        v_grant_create := true;
    END IF;

    SELECT EXISTS (
        SELECT 1
          FROM pg_catalog.pg_attribute a
          CROSS JOIN LATERAL pg_catalog.aclexplode(a.attacl) acl
          JOIN pg_catalog.pg_roles grantor ON grantor.oid = acl.grantor
         WHERE a.attrelid = pg_catalog.to_regclass('public.blood_requests')
           AND a.attname = 'id'
           AND NOT a.attisdropped
           AND acl.grantee = v_schema_owner
           AND acl.privilege_type = 'REFERENCES'
           AND grantor.rolname = 'raktsetu'
           AND NOT acl.is_grantable
    ) INTO v_good_references;
    SELECT EXISTS (
        SELECT 1
          FROM pg_catalog.pg_attribute a
          CROSS JOIN LATERAL pg_catalog.aclexplode(a.attacl) acl
          LEFT JOIN pg_catalog.pg_roles grantor ON grantor.oid = acl.grantor
         WHERE a.attrelid = pg_catalog.to_regclass('public.blood_requests')
           AND a.attname = 'id'
           AND NOT a.attisdropped
           AND acl.grantee = v_schema_owner
           AND acl.privilege_type = 'REFERENCES'
           AND (grantor.rolname IS DISTINCT FROM 'raktsetu' OR acl.is_grantable)
    ) INTO v_bad_references;
    IF v_bad_references THEN
        RAISE EXCEPTION 'Unexpected REFERENCES ACL provenance on blood_requests(id)';
    END IF;
    IF NOT v_good_references THEN
        v_grant_references := true;
    END IF;

    v_profiles_references := pg_catalog.has_column_privilege(
        'raktsetu_schema_owner', 'public.blood_bank_profiles', 'id', 'REFERENCES');
    v_users_references := pg_catalog.has_column_privilege(
        'raktsetu_schema_owner', 'public.users', 'id', 'REFERENCES');
    v_inventory_references := pg_catalog.has_column_privilege(
        'raktsetu_schema_owner', 'public.blood_bank_inventory', 'id', 'REFERENCES');

    IF v_grant_usage OR v_grant_create THEN
        SET LOCAL ROLE pg_database_owner;
        IF v_grant_usage THEN
            GRANT USAGE ON SCHEMA public TO raktsetu_schema_owner;
        END IF;
        IF v_grant_create THEN
            GRANT CREATE ON SCHEMA public TO raktsetu_schema_owner;
        END IF;
        RESET ROLE;
    END IF;
    IF v_grant_references THEN
        GRANT REFERENCES (id) ON TABLE public.blood_requests TO raktsetu_schema_owner;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_roles
        WHERE rolname = current_user AND rolsuper
    ) THEN
        RAISE EXCEPTION 'ACL bootstrap did not return to the authorized superuser';
    END IF;
    IF NOT pg_catalog.has_schema_privilege('raktsetu_schema_owner', 'public', 'USAGE') THEN
        RAISE EXCEPTION 'USAGE on schema public is not effective for raktsetu_schema_owner';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM pg_catalog.pg_namespace n
          CROSS JOIN LATERAL pg_catalog.aclexplode(n.nspacl) acl
          JOIN pg_catalog.pg_roles grantor ON grantor.oid = acl.grantor
         WHERE n.nspname = 'public'
           AND acl.grantee = v_schema_owner
           AND grantor.rolname = 'pg_database_owner'
           AND acl.privilege_type = 'CREATE'
           AND NOT acl.is_grantable
    ) OR NOT pg_catalog.has_schema_privilege('raktsetu_schema_owner', 'public', 'CREATE') THEN
        RAISE EXCEPTION 'CREATE on schema public is missing, grantable, or not granted by pg_database_owner';
    END IF;
    IF NOT pg_catalog.has_column_privilege(
        'raktsetu_schema_owner', 'public.blood_requests', 'id', 'REFERENCES'
    ) THEN
        RAISE EXCEPTION 'REFERENCES(id) on blood_requests is not effective';
    END IF;
    IF pg_catalog.has_column_privilege(
           'raktsetu_schema_owner', 'public.blood_bank_profiles', 'id', 'REFERENCES')
           IS DISTINCT FROM v_profiles_references
       OR pg_catalog.has_column_privilege(
           'raktsetu_schema_owner', 'public.users', 'id', 'REFERENCES')
           IS DISTINCT FROM v_users_references
       OR pg_catalog.has_column_privilege(
           'raktsetu_schema_owner', 'public.blood_bank_inventory', 'id', 'REFERENCES')
           IS DISTINCT FROM v_inventory_references THEN
        RAISE EXCEPTION 'This bootstrap changed a REFERENCES privilege it must not change';
    END IF;
END;
$acl_bootstrap$;

COMMIT;
