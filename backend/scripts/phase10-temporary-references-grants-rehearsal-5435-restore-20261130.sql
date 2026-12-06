-- DRAFT ONLY — target-specific restore rehearsal copy. Original migration remains unchanged.
-- DRAFT ONLY — review and authorize before execution.
-- Adds the temporary column-level REFERENCES grants needed to create the
-- Phase 10 / 10.1 foreign keys. This does not run a migration, create objects,
-- alter role membership, or change application privileges.
--
-- Strict target guard: database raktsetu_prod_restore_rehearsal_20261130 on 127.0.0.1:5435 with the exact
-- isolated PostgreSQL 18 rehearsal data directory below. Every other target,
-- including production port 5432, is rejected by the preflight.
-- This file contains no credentials or connection command.
--
-- Prerequisites:
--   * The approved target database is raktsetu_prod_restore_rehearsal_20261130 and schema public is in use.
--   * raktsetu_schema_owner exists as a restricted NOLOGIN role.
--   * raktsetu_schema_owner already has USAGE and temporary CREATE on public.
--   * The required parent tables and their id keys exist.
--   * Execute as an authorized superuser. This matches the existing role-setup
--     design and avoids depending on unverified table grant-option state.
--   * The existing REFERENCES(id) on blood_requests is managed separately by
--     the role-setup draft and is intentionally neither granted nor revoked here.
--
-- Order: after role setup and before Phase 10, Phase 10.1, and any other
-- approved migration that creates FKs to users, blood_bank_profiles, or
-- blood_bank_inventory. Grants are transactional and safe to repeat.

BEGIN;
SET LOCAL search_path = pg_catalog;

DO $preflight$
DECLARE
    schema_owner pg_catalog.pg_roles%ROWTYPE;
    migrator pg_catalog.pg_roles%ROWTYPE;
    app_role pg_catalog.pg_roles%ROWTYPE;
BEGIN
    -- Pin this privilege change to the approved rehearsal cluster, not merely
    -- to any server or database other than the exact approved restore rehearsal target.
    IF current_database() <> 'raktsetu_prod_restore_rehearsal_20261130' THEN
        RAISE EXCEPTION 'Wrong database; expected raktsetu_prod_restore_rehearsal_20261130';
    END IF;
    IF inet_server_addr() IS DISTINCT FROM '127.0.0.1'::pg_catalog.inet
       OR inet_server_port() <> 5435
       OR replace(current_setting('data_directory'), chr(92), '/') <>
          'C:/Users/hp world/AppData/Local/RaktSetu/PostgreSQL18Rehearsal5435/data' THEN
        RAISE EXCEPTION 'Wrong PostgreSQL target; expected the exact isolated rehearsal cluster';
    END IF;

    -- Role and schema grants are DBA operations; require the documented
    -- authorized superuser instead of relying on unknown grant-option state.
    IF NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_roles
        WHERE rolname = current_user AND rolsuper
    ) THEN
        RAISE EXCEPTION 'Grant setup requires an authorized PostgreSQL superuser session';
    END IF;

    SELECT * INTO schema_owner FROM pg_catalog.pg_roles
    WHERE rolname = 'raktsetu_schema_owner';
    IF NOT FOUND THEN
        RAISE EXCEPTION 'raktsetu_schema_owner is missing';
    END IF;
    -- The schema owner must remain a non-login, non-inheriting, unprivileged role.
    IF schema_owner.rolcanlogin OR schema_owner.rolinherit OR schema_owner.rolsuper OR schema_owner.rolcreatedb
       OR schema_owner.rolcreaterole OR schema_owner.rolreplication OR schema_owner.rolbypassrls THEN
        RAISE EXCEPTION 'raktsetu_schema_owner does not match the restricted NOLOGIN role design';
    END IF;

    -- The migrator may be in its staged NOLOGIN state or separately activated
    -- for an approved migration; it must never inherit or hold elevated rights.
    SELECT * INTO migrator FROM pg_catalog.pg_roles
    WHERE rolname = 'raktsetu_migrator';
    IF NOT FOUND THEN
        RAISE EXCEPTION 'raktsetu_migrator is missing';
    END IF;
    IF migrator.rolinherit OR migrator.rolsuper OR migrator.rolcreatedb
       OR migrator.rolcreaterole OR migrator.rolreplication OR migrator.rolbypassrls THEN
        RAISE EXCEPTION 'raktsetu_migrator does not match the restricted NOINHERIT role design';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_auth_members m
        WHERE m.member = migrator.oid AND m.roleid = schema_owner.oid
          AND NOT m.inherit_option AND m.set_option AND NOT m.admin_option
    ) OR pg_catalog.pg_has_role(migrator.rolname, schema_owner.rolname, 'USAGE')
       OR NOT pg_catalog.pg_has_role(migrator.rolname, schema_owner.rolname, 'SET') THEN
        RAISE EXCEPTION 'Migrator membership must be INHERIT FALSE, SET TRUE, ADMIN FALSE';
    END IF;

    -- The application must not receive schema-owner privileges either by
    -- inheritance or by an explicit/transitive SET ROLE path.
    SELECT * INTO app_role FROM pg_catalog.pg_roles WHERE rolname = 'raktsetu';
    IF NOT FOUND OR app_role.rolsuper THEN
        RAISE EXCEPTION 'Expected non-superuser application role raktsetu is missing';
    END IF;
    IF pg_catalog.pg_has_role(app_role.rolname, schema_owner.rolname, 'USAGE')
       OR pg_catalog.pg_has_role(app_role.rolname, schema_owner.rolname, 'SET') THEN
        RAISE EXCEPTION 'Application role must not inherit or SET ROLE to raktsetu_schema_owner';
    END IF;

    -- Verify the owner already has the two schema privileges needed for the
    -- approved object migrations; this script does not add or alter either.
    IF NOT pg_catalog.has_schema_privilege('raktsetu_schema_owner', 'public', 'USAGE')
       OR NOT pg_catalog.has_schema_privilege('raktsetu_schema_owner', 'public', 'CREATE') THEN
        RAISE EXCEPTION 'Schema owner must already have USAGE and temporary CREATE on public';
    END IF;

    IF pg_catalog.to_regclass('public.blood_bank_profiles') IS NULL
       OR pg_catalog.to_regclass('public.users') IS NULL
       OR pg_catalog.to_regclass('public.blood_bank_inventory') IS NULL
       OR pg_catalog.to_regclass('public.blood_requests') IS NULL THEN
        RAISE EXCEPTION 'A required REFERENCES parent table is missing';
    END IF;

    IF NOT pg_catalog.has_column_privilege(
        'raktsetu_schema_owner', 'public.blood_requests', 'id', 'REFERENCES'
    ) THEN
        RAISE EXCEPTION 'Existing REFERENCES(id) on blood_requests must be present before this grant step';
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_catalog.pg_attribute
                   WHERE attrelid = 'public.blood_bank_profiles'::pg_catalog.regclass
                     AND attname = 'id' AND NOT attisdropped)
       OR NOT EXISTS (SELECT 1 FROM pg_catalog.pg_attribute
                      WHERE attrelid = 'public.users'::pg_catalog.regclass
                        AND attname = 'id' AND NOT attisdropped)
       OR NOT EXISTS (SELECT 1 FROM pg_catalog.pg_attribute
                      WHERE attrelid = 'public.blood_bank_inventory'::pg_catalog.regclass
                        AND attname = 'id' AND NOT attisdropped) THEN
        RAISE EXCEPTION 'A required parent id column is missing';
    END IF;
END;
$preflight$;

GRANT REFERENCES (id)
    ON TABLE public.blood_bank_profiles
    TO raktsetu_schema_owner;
GRANT REFERENCES (id)
    ON TABLE public.users
    TO raktsetu_schema_owner;
GRANT REFERENCES (id)
    ON TABLE public.blood_bank_inventory
    TO raktsetu_schema_owner;

DO $postflight$
BEGIN
    IF NOT pg_catalog.has_column_privilege('raktsetu_schema_owner', 'public.blood_bank_profiles', 'id', 'REFERENCES')
       OR NOT pg_catalog.has_column_privilege('raktsetu_schema_owner', 'public.users', 'id', 'REFERENCES')
       OR NOT pg_catalog.has_column_privilege('raktsetu_schema_owner', 'public.blood_bank_inventory', 'id', 'REFERENCES')
       OR NOT pg_catalog.has_column_privilege('raktsetu_schema_owner', 'public.blood_requests', 'id', 'REFERENCES') THEN
        RAISE EXCEPTION 'A required REFERENCES privilege is not effective after grants';
    END IF;
    IF NOT pg_catalog.has_schema_privilege('raktsetu_schema_owner', 'public', 'USAGE')
       OR NOT pg_catalog.has_schema_privilege('raktsetu_schema_owner', 'public', 'CREATE') THEN
        RAISE EXCEPTION 'Schema USAGE and temporary CREATE must remain effective during migrations';
    END IF;
END;
$postflight$;

COMMIT;
