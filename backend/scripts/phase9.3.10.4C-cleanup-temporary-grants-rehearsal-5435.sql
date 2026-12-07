-- DRAFT ONLY — isolated port-5435 rehearsal copy; never use for production.
-- Do not connect this script to any server except the exact guarded 5435 instance.
-- Do not execute without separate approval after all three
-- migrations have completed and their post-migration verification has passed.
--
-- Required execution identity: an authorized PostgreSQL superuser login. For
-- object privileges, PostgreSQL records a superuser GRANT/REVOKE as performed
-- by the affected object's owner. The setup preflight requires public to be
-- owned by pg_database_owner, so the expected CREATE ACL grantor is
-- pg_database_owner, not necessarily the session's CURRENT_USER.
-- The ACL precheck matches that exact grantor, grantee, CREATE privilege, and
-- non-grantable state. The REVOKE below targets only CREATE for this grantee.
-- ACLs do not retain per-statement history: do not issue another CREATE grant
-- to this grantee from pg_database_owner between setup and cleanup.
-- Connect only to raktsetu on the isolated
-- PostgreSQL instance at 127.0.0.1:5435 with the exact rehearsal data directory. This script revokes only CREATE on public from
-- raktsetu_schema_owner. It preserves USAGE and REFERENCES on blood_requests(id)
-- because the FK remains installed and the project has not approved removing
-- that narrowly scoped grant. It does not revoke unrelated ACLs or drop objects.
--
-- Fail-safe behavior: it refuses cleanup unless both coverage migrations and
-- the snapshot migration are present, owned by raktsetu_schema_owner, and the
-- required app read/insert grants and REFERENCES privilege remain effective.
-- A failed check aborts the transaction without a partial cleanup.

BEGIN;
SET LOCAL search_path = pg_catalog;

DO $preflight$
DECLARE
    v_owner oid;
BEGIN
    IF current_database() <> 'raktsetu' THEN
        RAISE EXCEPTION 'Wrong database; expected raktsetu';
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
        RAISE EXCEPTION 'Cleanup requires an authorized PostgreSQL superuser session';
    END IF;

    SELECT oid INTO v_owner FROM pg_catalog.pg_roles
     WHERE rolname = 'raktsetu_schema_owner';
    IF v_owner IS NULL THEN
        RAISE EXCEPTION 'raktsetu_schema_owner is missing';
    END IF;

    IF pg_catalog.to_regclass('public.ai_forecast_week_coverage_assessments') IS NULL
       OR pg_catalog.to_regclass('public.ai_blood_request_demand_snapshots') IS NULL THEN
        RAISE EXCEPTION 'All required migration tables must exist before temporary CREATE cleanup';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
         WHERE table_schema = 'public'
           AND table_name = 'ai_forecast_week_coverage_assessments'
           AND column_name = 'aggregation_source_version'
           AND is_nullable = 'NO'
           AND column_default LIKE '%BLOOD_REQUESTS_V1%'
    ) THEN
        RAISE EXCEPTION 'Source-version migration is not verified on the coverage table';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM pg_catalog.pg_class c
         WHERE c.oid IN (
             pg_catalog.to_regclass('public.ai_forecast_week_coverage_assessments'),
             pg_catalog.to_regclass('public.ai_blood_request_demand_snapshots')
         )
           AND c.relowner <> v_owner
    ) THEN
        RAISE EXCEPTION 'A migration table is not owned by raktsetu_schema_owner';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM (VALUES
              ('ai_forecast_week_coverage_assessments', 'ck_ai_forecast_coverage_complete_requires_verifier'),
              ('ai_forecast_week_coverage_assessments', 'ck_ai_forecast_coverage_source_version'),
              ('ai_blood_request_demand_snapshots', 'fk_ai_blood_request_demand_snapshots_request')
          ) AS required_constraints(table_name, constraint_name)
         WHERE NOT EXISTS (
             SELECT 1
               FROM pg_catalog.pg_constraint c
               JOIN pg_catalog.pg_class t ON t.oid = c.conrelid
               JOIN pg_catalog.pg_namespace n ON n.oid = t.relnamespace
              WHERE n.nspname = 'public'
                AND t.relname = required_constraints.table_name
                AND c.conname = required_constraints.constraint_name
                AND c.convalidated
         )
    ) THEN
        RAISE EXCEPTION 'A required COMPLETE/source/FK constraint is missing or unvalidated';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM (VALUES
              ('ai_forecast_week_coverage_assessments', 'trg_ai_forecast_week_coverage_no_update_delete'),
              ('ai_forecast_week_coverage_assessments', 'trg_ai_forecast_week_coverage_no_truncate'),
              ('ai_blood_request_demand_snapshots', 'trg_ai_blood_request_demand_snapshot_no_update_delete'),
              ('ai_blood_request_demand_snapshots', 'trg_ai_blood_request_demand_snapshot_no_truncate')
          ) AS required_triggers(table_name, trigger_name)
         WHERE NOT EXISTS (
             SELECT 1
               FROM pg_catalog.pg_trigger t
               JOIN pg_catalog.pg_class c ON c.oid = t.tgrelid
               JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
              WHERE n.nspname = 'public'
                AND c.relname = required_triggers.table_name
                AND t.tgname = required_triggers.trigger_name
                AND t.tgenabled = 'O'
                AND NOT t.tgisinternal
         )
    ) THEN
        RAISE EXCEPTION 'A required append-only trigger is missing or disabled';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM (VALUES
              ('prevent_ai_forecast_week_coverage_mutation'),
              ('prevent_ai_blood_request_demand_snapshot_mutation')
          ) AS required_functions(function_name)
         WHERE NOT EXISTS (
             SELECT 1
               FROM pg_catalog.pg_proc p
               JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
              WHERE n.nspname = 'public'
                AND p.proname = required_functions.function_name
                AND p.proowner = v_owner
         )
    ) THEN
        RAISE EXCEPTION 'A required append-only trigger function is missing or has unexpected ownership';
    END IF;

    IF NOT pg_catalog.has_schema_privilege('raktsetu_schema_owner', 'public', 'USAGE')
       OR NOT pg_catalog.has_schema_privilege('raktsetu_schema_owner', 'public', 'CREATE') THEN
        RAISE EXCEPTION 'Expected schema-owner USAGE and temporary CREATE before cleanup';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM pg_catalog.pg_namespace n
          CROSS JOIN LATERAL pg_catalog.aclexplode(
              COALESCE(n.nspacl, pg_catalog.acldefault('n', n.nspowner))
          ) acl
          JOIN pg_catalog.pg_roles grantee ON grantee.oid = acl.grantee
          JOIN pg_catalog.pg_roles grantor ON grantor.oid = acl.grantor
         WHERE n.nspname = 'public'
           AND grantee.rolname = 'raktsetu_schema_owner'
           AND grantor.rolname = 'pg_database_owner'
           AND acl.privilege_type = 'CREATE'
           AND NOT acl.is_grantable
    ) THEN
        RAISE EXCEPTION 'No matching non-grantable CREATE ACL from pg_database_owner to raktsetu_schema_owner';
    END IF;
    IF NOT pg_catalog.has_column_privilege(
        'raktsetu_schema_owner', 'public.blood_requests', 'id', 'REFERENCES'
    ) THEN
        RAISE EXCEPTION 'Required REFERENCES privilege is absent; inspect before cleanup';
    END IF;

    IF NOT pg_catalog.has_table_privilege('raktsetu', 'public.ai_forecast_week_coverage_assessments', 'SELECT')
       OR NOT pg_catalog.has_table_privilege('raktsetu', 'public.ai_forecast_week_coverage_assessments', 'INSERT')
       OR NOT pg_catalog.has_table_privilege('raktsetu', 'public.ai_blood_request_demand_snapshots', 'SELECT')
       OR NOT pg_catalog.has_table_privilege('raktsetu', 'public.ai_blood_request_demand_snapshots', 'INSERT') THEN
        RAISE EXCEPTION 'Expected application SELECT/INSERT privileges are missing';
    END IF;
END;
$preflight$;

REVOKE CREATE ON SCHEMA public FROM raktsetu_schema_owner;

DO $postcheck$
BEGIN
    IF NOT pg_catalog.has_schema_privilege('raktsetu_schema_owner', 'public', 'USAGE') THEN
        RAISE EXCEPTION 'Schema USAGE must remain after cleanup';
    END IF;
    IF pg_catalog.has_schema_privilege('raktsetu_schema_owner', 'public', 'CREATE') THEN
        RAISE EXCEPTION 'Effective CREATE remains; inspect inherited grants before committing cleanup';
    END IF;
    IF NOT pg_catalog.has_column_privilege(
        'raktsetu_schema_owner', 'public.blood_requests', 'id', 'REFERENCES'
    ) THEN
        RAISE EXCEPTION 'REFERENCES must be preserved by this cleanup script';
    END IF;
END;
$postcheck$;

COMMIT;
