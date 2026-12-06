-- DRAFT ONLY — consolidated final cleanup for the isolated restore rehearsal.
-- Replaces Phase 9.3 cleanup; run once after all Phase 9.3, Phase 10 and Phase 10.1 checks pass.
-- Do not also execute phase9.3.10.4C-cleanup-temporary-grants-rehearsal-5435.sql.
-- DRAFT ONLY — review and authorize before execution.
-- Revokes temporary public schema CREATE from raktsetu_schema_owner after
-- dependent migrations have completed and their objects have been verified.
-- Preserves schema USAGE and the four required parent-key REFERENCES(id)
-- privileges on blood_requests, blood_bank_profiles, users, and
-- blood_bank_inventory. This does not drop or alter tables, constraints,
-- triggers, data, or roles.
--
-- Strict target guard: database raktsetu_prod_restore_rehearsal_20261130 on 127.0.0.1:5435 with the exact
-- isolated PostgreSQL 18 rehearsal data directory below. Every other target,
-- including production port 5432, is rejected by the preflight.
-- This file contains no credentials or connection command.
--
-- Prerequisites:
--   * Phase 9.3 coverage base/source migrations and demand snapshots, Phase 10,
--     and Phase 10.1 have all completed successfully.
--   * The expected foreign keys are present and validated; all new migration
--     tables are owned by raktsetu_schema_owner; append-only triggers are on.
--   * raktsetu_schema_owner currently has USAGE and CREATE on public.
--   * This cleanup preserves REFERENCES(id) on blood_requests,
--     blood_bank_profiles, users, and blood_bank_inventory. Phase 6,
--     demand-snapshot, Phase 10, and Phase 10.1 migration SQL contain FKs to
--     these parent keys. Existing role-setup cleanup retains blood_requests(id)
--     REFERENCES, and Phase 10/10.1 still require the other three parent-key
--     grants. Temporary CREATE is the only privilege removed here.
--   * Execute as an authorized PostgreSQL superuser, as required by the
--     existing cleanup design. This script fails closed if verification fails.
--
-- Important: Phase 10.1 is still marked DRAFT ONLY and hard-guarded to its
-- isolated rehearsal target. This cleanup is not approval to run it or to
-- change that guard. Do not use this cleanup until a separately approved,
-- production-applicable migration plan has completed all required FKs.

BEGIN;
SET LOCAL search_path = pg_catalog;

DO $preflight$
DECLARE
    owner_oid pg_catalog.oid;
    schema_owner pg_catalog.pg_roles%ROWTYPE;
    migrator pg_catalog.pg_roles%ROWTYPE;
    app_role pg_catalog.pg_roles%ROWTYPE;
BEGIN
    -- Pin cleanup to the exact isolated rehearsal cluster before any REVOKE.
    IF current_database() <> 'raktsetu_prod_restore_rehearsal_20261130' THEN
        RAISE EXCEPTION 'Wrong database; expected raktsetu_prod_restore_rehearsal_20261130';
    END IF;
    IF inet_server_addr() IS DISTINCT FROM '127.0.0.1'::pg_catalog.inet
       OR inet_server_port() <> 5435
       OR replace(current_setting('data_directory'), chr(92), '/') <>
          'C:/Users/hp world/AppData/Local/RaktSetu/PostgreSQL18Rehearsal5435/data' THEN
        RAISE EXCEPTION 'Wrong PostgreSQL target; expected the exact isolated rehearsal cluster';
    END IF;

    -- Privilege cleanup is restricted to the authorized DBA identity.
    IF NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_roles
        WHERE rolname = current_user AND rolsuper
    ) THEN
        RAISE EXCEPTION 'Privilege cleanup requires an authorized PostgreSQL superuser session';
    END IF;

    SELECT * INTO schema_owner FROM pg_catalog.pg_roles
    WHERE rolname = 'raktsetu_schema_owner';
    IF NOT FOUND THEN
        RAISE EXCEPTION 'raktsetu_schema_owner is missing';
    END IF;
    owner_oid := schema_owner.oid;

    -- Preserve the intended NOLOGIN/NOINHERIT separation of the object owner.
    IF schema_owner.rolcanlogin OR schema_owner.rolinherit OR schema_owner.rolsuper
       OR schema_owner.rolcreatedb OR schema_owner.rolcreaterole
       OR schema_owner.rolreplication OR schema_owner.rolbypassrls THEN
        RAISE EXCEPTION 'raktsetu_schema_owner does not match the restricted NOLOGIN role design';
    END IF;

    -- Verify migrator membership flags and authority before changing grants.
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

    -- Revoke only from the schema owner if the application has no direct or
    -- transitive inheritance/SET path to that role; otherwise fail closed.
    SELECT * INTO app_role FROM pg_catalog.pg_roles WHERE rolname = 'raktsetu';
    IF NOT FOUND OR app_role.rolsuper THEN
        RAISE EXCEPTION 'Expected non-superuser application role raktsetu is missing';
    END IF;
    IF pg_catalog.pg_has_role(app_role.rolname, schema_owner.rolname, 'USAGE')
       OR pg_catalog.pg_has_role(app_role.rolname, schema_owner.rolname, 'SET') THEN
        RAISE EXCEPTION 'Application role must not inherit or SET ROLE to raktsetu_schema_owner';
    END IF;

    IF NOT pg_catalog.has_schema_privilege('raktsetu_schema_owner', 'public', 'USAGE')
       OR NOT pg_catalog.has_schema_privilege('raktsetu_schema_owner', 'public', 'CREATE') THEN
        RAISE EXCEPTION 'Expected schema-owner USAGE and temporary CREATE before cleanup';
    END IF;
    -- Require the exact temporary CREATE ACL provenance before revoking it.
    -- This confirms grantor, grantee, privilege, and non-grantable state.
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

    -- All role-owned migration tables must exist before temporary CREATE is removed.
    IF EXISTS (
        SELECT 1
        FROM (VALUES
            ('ai_forecast_week_coverage_assessments'),
            ('ai_blood_request_demand_snapshots'),
            ('blood_bank_request_assignments'),
            ('blood_bank_request_assignment_events'),
            ('blood_request_releases'),
            ('blood_request_release_lines')
        ) AS expected(table_name)
        WHERE NOT EXISTS (
            SELECT 1
            FROM pg_catalog.pg_class c
            JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = 'public' AND c.relname = expected.table_name
              AND c.relkind IN ('r', 'p') AND c.relowner = owner_oid
        )
    ) THEN
        RAISE EXCEPTION 'A required migration table is missing or has unexpected ownership';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_attribute a
        WHERE a.attrelid = 'public.ai_forecast_week_coverage_assessments'::pg_catalog.regclass
          AND a.attname = 'aggregation_source_version' AND NOT a.attisdropped
          AND a.attnotnull
    ) OR NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_attrdef d
        JOIN pg_catalog.pg_attribute a ON a.attrelid = d.adrelid AND a.attnum = d.adnum
        WHERE d.adrelid = 'public.ai_forecast_week_coverage_assessments'::pg_catalog.regclass
          AND a.attname = 'aggregation_source_version'
          AND pg_catalog.pg_get_expr(d.adbin, d.adrelid) LIKE '%BLOOD_REQUESTS_V1%'
    ) THEN
        RAISE EXCEPTION 'Coverage source-version migration is missing or has an unexpected default';
    END IF;
    -- Verify the Phase 9.3 source-latest index exists and is live, ready, valid,
    -- non-unique, non-partial, and built on the exact migration columns.
    IF NOT EXISTS (
        SELECT 1
        FROM pg_catalog.pg_index i
        JOIN pg_catalog.pg_class idx ON idx.oid = i.indexrelid
        WHERE idx.relnamespace = 'public'::pg_catalog.regnamespace
          AND idx.relname = 'ix_ai_forecast_coverage_source_latest'
          AND EXISTS (
              SELECT 1 FROM pg_catalog.pg_am am
              WHERE am.oid = idx.relam AND am.amname = 'btree'
          )
          AND i.indrelid = 'public.ai_forecast_week_coverage_assessments'::pg_catalog.regclass
          AND i.indisvalid AND i.indisready AND i.indislive
          AND NOT i.indisunique
          AND i.indpred IS NULL
          AND i.indnkeyatts = 5 AND i.indnatts = 5
          AND ARRAY(
              SELECT pg_catalog.pg_get_indexdef(i.indexrelid, key_position.position, true)
              FROM pg_catalog.generate_series(1, i.indnkeyatts) AS key_position(position)
              ORDER BY key_position.position
          ) = ARRAY[
              'aggregation_source_version', 'week_start', 'coverage_scope',
              'city_key', 'assessment_sequence'
          ]::text[]
    ) THEN
        RAISE EXCEPTION 'Phase 9.3 source-latest index is missing, invalid, or has unexpected columns';
    END IF;

    -- Verify every FK that relies on the required REFERENCES grants. Include
    -- the exact child/parent key columns and enforcement state: validated alone
    -- does not prove PostgreSQL 18 currently enforces a constraint.
    IF EXISTS (
        SELECT 1
        FROM (VALUES
            ('ai_blood_request_demand_snapshots', 'fk_ai_blood_request_demand_snapshots_request', 'request_id', 'blood_requests', 'id'),
            ('blood_bank_request_assignments', 'fk_blood_bank_request_assignments_request', 'blood_request_id', 'blood_requests', 'id'),
            ('blood_bank_request_assignments', 'fk_blood_bank_request_assignments_bank', 'blood_bank_profile_id', 'blood_bank_profiles', 'id'),
            ('blood_bank_request_assignment_events', 'fk_blood_bank_request_assignment_events_assignment', 'assignment_id', 'blood_bank_request_assignments', 'assignment_id'),
            ('blood_bank_request_assignment_events', 'fk_blood_bank_request_assignment_events_actor', 'actor_user_id', 'users', 'id'),
            ('blood_request_releases', 'fk_blood_request_releases_assignment', 'assignment_id', 'blood_bank_request_assignments', 'assignment_id'),
            ('blood_request_releases', 'fk_blood_request_releases_actor', 'released_by_user_id', 'users', 'id'),
            ('blood_request_release_lines', 'fk_blood_request_release_lines_release', 'release_id', 'blood_request_releases', 'release_id'),
            ('blood_request_release_lines', 'fk_blood_request_release_lines_inventory', 'inventory_id', 'blood_bank_inventory', 'id')
        ) AS expected(child_table, constraint_name, child_column, parent_table, parent_column)
        WHERE NOT EXISTS (
            SELECT 1
            FROM pg_catalog.pg_constraint c
            JOIN pg_catalog.pg_class child ON child.oid = c.conrelid
            JOIN pg_catalog.pg_namespace ns ON ns.oid = child.relnamespace
            WHERE ns.nspname = 'public'
              AND child.relname = expected.child_table
              AND c.conname = expected.constraint_name
              AND c.contype = 'f' AND c.convalidated AND c.conenforced
              AND c.confrelid = pg_catalog.to_regclass('public.' || expected.parent_table)
              AND c.conkey = ARRAY[(
                  SELECT a.attnum FROM pg_catalog.pg_attribute a
                  WHERE a.attrelid = child.oid AND a.attname = expected.child_column
                    AND NOT a.attisdropped
              )]::smallint[]
              AND c.confkey = ARRAY[(
                  SELECT a.attnum FROM pg_catalog.pg_attribute a
                  WHERE a.attrelid = c.confrelid AND a.attname = expected.parent_column
                    AND NOT a.attisdropped
              )]::smallint[]
        )
    ) THEN
        RAISE EXCEPTION 'A required REFERENCES-dependent foreign key is missing, has wrong key columns, or is not validated/enforced';
    END IF;

    -- Verify the database-level single-fulfiller safeguard, including that
    -- the index is unique, valid/ready, covers only request_id, and is partial
    -- specifically for status = FULFILLED.
    IF NOT EXISTS (
        SELECT 1
        FROM pg_catalog.pg_index i
        JOIN pg_catalog.pg_class idx ON idx.oid = i.indexrelid
        WHERE idx.relnamespace = 'public'::pg_catalog.regnamespace
          AND idx.relname = 'uq_blood_bank_request_assignments_one_fulfilled_per_request'
          AND i.indrelid = 'public.blood_bank_request_assignments'::pg_catalog.regclass
          AND i.indisunique AND i.indisvalid AND i.indisready AND i.indislive
          AND i.indpred IS NOT NULL AND i.indnkeyatts = 1 AND i.indnatts = 1
          AND pg_catalog.pg_get_indexdef(i.indexrelid, 1, true) = 'blood_request_id'
          AND lower(pg_catalog.regexp_replace(
              replace(replace(pg_catalog.pg_get_expr(i.indpred, i.indrelid),
                              '::character varying', ''), '::text', ''),
              '[[:space:]()]', '', 'g')) =
              'status=''fulfilled'''
    ) THEN
        RAISE EXCEPTION 'Required valid partial unique fulfilled-assignment index is missing or has the wrong predicate';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM (VALUES
            ('ai_forecast_week_coverage_assessments', 'ck_ai_forecast_coverage_complete_requires_verifier', 'c'),
            ('ai_forecast_week_coverage_assessments', 'ck_ai_forecast_coverage_source_version', 'c'),
            ('ai_blood_request_demand_snapshots', 'ck_ai_blood_request_demand_snapshot_units', 'c'),
            ('ai_blood_request_demand_snapshots', 'ck_ai_blood_request_demand_snapshot_blood_group', 'c'),
            ('ai_blood_request_demand_snapshots', 'ck_ai_blood_request_demand_snapshot_component', 'c'),
            ('ai_blood_request_demand_snapshots', 'ck_ai_blood_request_demand_snapshot_city_key', 'c'),
            ('blood_bank_request_assignments', 'pk_blood_bank_request_assignments', 'p'),
            ('blood_bank_request_assignments', 'uq_blood_bank_request_assignment_pair', 'u'),
            ('blood_bank_request_assignments', 'ck_blood_bank_request_assignment_status', 'c'),
            ('blood_bank_request_assignments', 'ck_blood_bank_request_assignment_timestamps', 'c'),
            ('blood_bank_request_assignments', 'ck_blood_bank_request_assignment_version', 'c'),
            ('blood_bank_request_assignment_events', 'pk_blood_bank_request_assignment_events', 'p'),
            ('blood_bank_request_assignment_events', 'uq_blood_bank_request_assignment_event_key', 'u'),
            ('blood_bank_request_assignment_events', 'ck_blood_bank_request_assignment_event_type', 'c'),
            ('blood_bank_request_assignment_events', 'ck_blood_bank_request_assignment_event_from_status', 'c'),
            ('blood_bank_request_assignment_events', 'ck_blood_bank_request_assignment_event_to_status', 'c'),
            ('blood_bank_request_assignment_events', 'ck_blood_bank_request_assignment_event_transition', 'c'),
            ('blood_bank_request_assignment_events', 'ck_blood_bank_request_assignment_event_actor', 'c'),
            ('blood_request_releases', 'pk_blood_request_releases', 'p'),
            ('blood_request_releases', 'uq_blood_request_releases_assignment', 'u'),
            ('blood_request_releases', 'ck_blood_request_releases_units', 'c'),
            ('blood_request_release_lines', 'pk_blood_request_release_lines', 'p'),
            ('blood_request_release_lines', 'uq_blood_request_release_line_batch', 'u'),
            ('blood_request_release_lines', 'ck_blood_request_release_lines_units', 'c')
        ) AS expected(table_name, constraint_name, expected_type)
        WHERE NOT EXISTS (
            SELECT 1
            FROM pg_catalog.pg_constraint c
            JOIN pg_catalog.pg_class t ON t.oid = c.conrelid
            JOIN pg_catalog.pg_namespace n ON n.oid = t.relnamespace
            WHERE n.nspname = 'public' AND t.relname = expected.table_name
              AND c.conname = expected.constraint_name
              AND c.contype::text = expected.expected_type
              AND c.convalidated AND c.conenforced
        )
    ) THEN
        RAISE EXCEPTION 'A required migration constraint is missing, has the wrong type, or is not validated/enforced';
    END IF;

    -- Confirm the request status, cancellation, and fulfilment constraints are
    -- present, correctly typed, validated, and enforced before removing CREATE.
    -- Cancellation must keep the Phase 5 rule:
    -- (status = 'CANCELLED') = (cancelled_at IS NOT NULL).
    IF NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_constraint c
        WHERE c.conrelid = 'public.blood_requests'::pg_catalog.regclass
           AND c.conname = 'ck_blood_requests_status' AND c.contype = 'c'
           AND c.convalidated AND c.conenforced
    ) OR NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_constraint c
        WHERE c.conrelid = 'public.blood_requests'::pg_catalog.regclass
           AND c.conname = 'ck_blood_requests_cancelled_at' AND c.contype = 'c'
           AND c.convalidated AND c.conenforced
           AND lower(pg_catalog.regexp_replace(
               replace(replace(pg_catalog.pg_get_constraintdef(c.oid),
                               '::character varying', ''), '::text', ''),
               '[[:space:]()]', '', 'g')) =
               'checkstatus=''cancelled''=cancelled_atisnotnull'
    ) OR NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_constraint c
        WHERE c.conrelid = 'public.blood_requests'::pg_catalog.regclass
           AND c.conname = 'ck_blood_requests_fulfilled_at' AND c.contype = 'c'
           AND c.convalidated AND c.conenforced
    ) OR NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_attribute a
        WHERE a.attrelid = 'public.blood_requests'::pg_catalog.regclass
          AND a.attname = 'fulfilled_at' AND NOT a.attisdropped
    ) THEN
        RAISE EXCEPTION 'Phase 10.1 request status/fulfilment schema is incomplete';
    END IF;

    -- Check all expected append-only history triggers are enabled.
    IF EXISTS (
        SELECT 1
        FROM (VALUES
            ('ai_forecast_week_coverage_assessments', 'trg_ai_forecast_week_coverage_no_update_delete'),
            ('ai_forecast_week_coverage_assessments', 'trg_ai_forecast_week_coverage_no_truncate'),
            ('ai_blood_request_demand_snapshots', 'trg_ai_blood_request_demand_snapshot_no_update_delete'),
            ('ai_blood_request_demand_snapshots', 'trg_ai_blood_request_demand_snapshot_no_truncate'),
            ('blood_bank_request_assignment_events', 'trg_blood_bank_request_assignment_events_no_update_delete'),
            ('blood_bank_request_assignment_events', 'trg_blood_bank_request_assignment_events_no_truncate'),
            ('blood_request_releases', 'trg_blood_request_releases_no_update_delete'),
            ('blood_request_releases', 'trg_blood_request_releases_no_truncate'),
            ('blood_request_release_lines', 'trg_blood_request_release_lines_no_update_delete'),
            ('blood_request_release_lines', 'trg_blood_request_release_lines_no_truncate')
        ) AS expected(table_name, trigger_name)
        WHERE NOT EXISTS (
            SELECT 1
            FROM pg_catalog.pg_trigger t
            JOIN pg_catalog.pg_class c ON c.oid = t.tgrelid
            JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = 'public' AND c.relname = expected.table_name
              AND t.tgname = expected.trigger_name AND t.tgenabled IN ('O', 'A')
              AND NOT t.tgisinternal
        )
    ) THEN
        RAISE EXCEPTION 'An expected append-only trigger is missing or disabled';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM (VALUES
            ('prevent_ai_forecast_week_coverage_mutation'),
            ('prevent_ai_blood_request_demand_snapshot_mutation'),
            ('prevent_blood_bank_request_assignment_event_mutation'),
            ('prevent_blood_request_release_history_mutation')
        ) AS expected(function_name)
        WHERE NOT EXISTS (
            SELECT 1 FROM pg_catalog.pg_proc p
            JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
            WHERE n.nspname = 'public' AND p.proname = expected.function_name
              AND p.proowner = owner_oid
        )
    ) THEN
        RAISE EXCEPTION 'An append-only trigger function is missing or has unexpected ownership';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM (VALUES
            ('ai_forecast_week_coverage_assessments'),
            ('ai_blood_request_demand_snapshots'),
            ('blood_bank_request_assignments'),
            ('blood_bank_request_assignment_events'),
            ('blood_request_releases'),
            ('blood_request_release_lines')
        ) AS expected(table_name)
        WHERE NOT pg_catalog.has_table_privilege(
            'raktsetu', 'public.' || expected.table_name, 'SELECT'
        ) OR NOT pg_catalog.has_table_privilege(
            'raktsetu', 'public.' || expected.table_name, 'INSERT'
        )
    ) THEN
        RAISE EXCEPTION 'Application SELECT/INSERT privilege is missing on a migration table';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM (VALUES
            ('ai_forecast_week_coverage_assessments'),
            ('ai_blood_request_demand_snapshots'),
            ('blood_bank_request_assignment_events'),
            ('blood_request_releases'),
            ('blood_request_release_lines')
        ) AS immutable(table_name)
        WHERE pg_catalog.has_table_privilege('raktsetu', 'public.' || immutable.table_name, 'UPDATE')
           OR pg_catalog.has_any_column_privilege('raktsetu', 'public.' || immutable.table_name, 'UPDATE')
           OR pg_catalog.has_table_privilege('raktsetu', 'public.' || immutable.table_name, 'DELETE')
           OR pg_catalog.has_table_privilege('raktsetu', 'public.' || immutable.table_name, 'TRUNCATE')
           OR pg_catalog.has_table_privilege('raktsetu', 'public.' || immutable.table_name, 'TRIGGER')
    ) THEN
        RAISE EXCEPTION 'Application has a direct or inherited mutation privilege on append-only history';
    END IF;

    IF pg_catalog.has_function_privilege('raktsetu',
           'public.prevent_ai_forecast_week_coverage_mutation()', 'EXECUTE')
       OR pg_catalog.has_function_privilege('raktsetu',
           'public.prevent_ai_blood_request_demand_snapshot_mutation()', 'EXECUTE')
       OR pg_catalog.has_function_privilege('raktsetu',
           'public.prevent_blood_bank_request_assignment_event_mutation()', 'EXECUTE')
       OR pg_catalog.has_function_privilege('raktsetu',
           'public.prevent_blood_request_release_history_mutation()', 'EXECUTE') THEN
        RAISE EXCEPTION 'Application has EXECUTE on an append-only trigger function';
    END IF;

    IF NOT pg_catalog.has_column_privilege('raktsetu_schema_owner', 'public.blood_requests', 'id', 'REFERENCES')
       OR NOT pg_catalog.has_column_privilege('raktsetu_schema_owner', 'public.blood_bank_profiles', 'id', 'REFERENCES')
       OR NOT pg_catalog.has_column_privilege('raktsetu_schema_owner', 'public.users', 'id', 'REFERENCES')
       OR NOT pg_catalog.has_column_privilege('raktsetu_schema_owner', 'public.blood_bank_inventory', 'id', 'REFERENCES') THEN
        RAISE EXCEPTION 'Expected REFERENCES grants are not all effective';
    END IF;

    -- Phase 10 grants UPDATE only on assignment workflow columns, not the table.
    IF EXISTS (
        SELECT 1
        FROM (VALUES
            ('status'),
            ('updated_at'),
            ('responded_at'),
            ('closed_at'),
            ('fulfilled_at'),
            ('version')
        ) AS required(column_name)
        WHERE NOT pg_catalog.has_column_privilege(
            'raktsetu',
            'public.blood_bank_request_assignments',
            required.column_name,
            'UPDATE'
        )
    ) THEN
        RAISE EXCEPTION 'Application is missing a required column-level UPDATE privilege on blood_bank_request_assignments';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_catalog.pg_attribute a
        WHERE a.attrelid = 'public.blood_bank_request_assignments'::pg_catalog.regclass
          AND a.attnum > 0 AND NOT a.attisdropped
          AND pg_catalog.has_column_privilege(
              'raktsetu', a.attrelid, a.attname, 'UPDATE'
          )
          AND a.attname NOT IN (
              'status', 'updated_at', 'responded_at',
              'closed_at', 'fulfilled_at', 'version'
          )
    ) THEN
        RAISE EXCEPTION 'Application has UPDATE on an unintended blood_bank_request_assignments column';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_catalog.pg_class c
        JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
        CROSS JOIN LATERAL pg_catalog.aclexplode(
            COALESCE(c.relacl, '{}'::pg_catalog.aclitem[])
        ) acl
        LEFT JOIN pg_catalog.pg_roles grantee ON grantee.oid = acl.grantee
        WHERE n.nspname = 'public'
          AND c.relname = 'blood_bank_request_assignments'
          AND acl.privilege_type = 'UPDATE'
          AND (acl.grantee = 0 OR grantee.rolname = 'raktsetu')
    ) THEN
        RAISE EXCEPTION 'Application has table-wide UPDATE on blood_bank_request_assignments';
    END IF;
END;
$preflight$;

-- Preserve all four required parent-key REFERENCES grants. Role setup retains
-- blood_requests(id), and Phase 10/10.1 still require REFERENCES(id) on
-- blood_bank_profiles, users, and blood_bank_inventory.

-- Remove only temporary CREATE. USAGE is intentionally preserved.
REVOKE CREATE ON SCHEMA public FROM raktsetu_schema_owner;

DO $postflight$
BEGIN
    IF NOT pg_catalog.has_schema_privilege('raktsetu_schema_owner', 'public', 'USAGE') THEN
        RAISE EXCEPTION 'Cleanup unexpectedly removed required schema USAGE';
    END IF;
    IF pg_catalog.has_schema_privilege('raktsetu_schema_owner', 'public', 'CREATE') THEN
        RAISE EXCEPTION 'Schema-owner CREATE remains effective through a direct or inherited grant';
    END IF;
    IF NOT pg_catalog.has_column_privilege('raktsetu_schema_owner', 'public.blood_requests', 'id', 'REFERENCES')
       OR NOT pg_catalog.has_column_privilege('raktsetu_schema_owner', 'public.blood_bank_profiles', 'id', 'REFERENCES')
       OR NOT pg_catalog.has_column_privilege('raktsetu_schema_owner', 'public.users', 'id', 'REFERENCES')
       OR NOT pg_catalog.has_column_privilege('raktsetu_schema_owner', 'public.blood_bank_inventory', 'id', 'REFERENCES') THEN
        RAISE EXCEPTION 'A required REFERENCES privilege was lost during cleanup';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_constraint c
        WHERE c.conrelid = 'public.blood_requests'::pg_catalog.regclass
          AND c.conname = 'ck_blood_requests_cancelled_at' AND c.contype = 'c'
          AND c.convalidated AND c.conenforced
          AND lower(pg_catalog.regexp_replace(
              replace(replace(pg_catalog.pg_get_constraintdef(c.oid),
                              '::character varying', ''), '::text', ''),
              '[[:space:]()]', '', 'g')) =
              'checkstatus=''cancelled''=cancelled_atisnotnull'
    ) THEN
        RAISE EXCEPTION 'ck_blood_requests_cancelled_at is missing, unenforced, or has the wrong CHECK expression';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM (VALUES
            ('status'),
            ('updated_at'),
            ('responded_at'),
            ('closed_at'),
            ('fulfilled_at'),
            ('version')
        ) AS required(column_name)
        WHERE NOT pg_catalog.has_column_privilege(
            'raktsetu',
            'public.blood_bank_request_assignments',
            required.column_name,
            'UPDATE'
        )
    ) THEN
        RAISE EXCEPTION 'Cleanup lost a required column-level UPDATE privilege on blood_bank_request_assignments';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_catalog.pg_attribute a
        WHERE a.attrelid = 'public.blood_bank_request_assignments'::pg_catalog.regclass
          AND a.attnum > 0 AND NOT a.attisdropped
          AND pg_catalog.has_column_privilege(
              'raktsetu', a.attrelid, a.attname, 'UPDATE'
          )
          AND a.attname NOT IN (
              'status', 'updated_at', 'responded_at',
              'closed_at', 'fulfilled_at', 'version'
          )
    ) THEN
        RAISE EXCEPTION 'Application has UPDATE on an unintended blood_bank_request_assignments column after cleanup';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_catalog.pg_class c
        JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
        CROSS JOIN LATERAL pg_catalog.aclexplode(
            COALESCE(c.relacl, '{}'::pg_catalog.aclitem[])
        ) acl
        LEFT JOIN pg_catalog.pg_roles grantee ON grantee.oid = acl.grantee
        WHERE n.nspname = 'public'
          AND c.relname = 'blood_bank_request_assignments'
          AND acl.privilege_type = 'UPDATE'
          AND (acl.grantee = 0 OR grantee.rolname = 'raktsetu')
    ) THEN
        RAISE EXCEPTION 'Application has table-wide UPDATE on blood_bank_request_assignments after cleanup';
    END IF;
END;
$postflight$;

COMMIT;
