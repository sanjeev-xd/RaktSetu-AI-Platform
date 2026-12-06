-- DRAFT ONLY — read-only port-5434 rehearsal verifier.
-- PostgreSQL roles are cluster-wide; use only the isolated PostgreSQL 18
-- instance at 127.0.0.1:5434, never ports 5432 or 5433.
-- Target: database raktsetu_restore_verify_20261122 and data directory:
-- C:\Users\<LOCAL_USER>\AppData\Local\RaktSetu\PostgreSQL18Rehearsal5434\data
-- The read-only transaction and target guard below perform no DDL or DML.
-- Run after role setup either before migrations (missing objects report NOT YET CREATED)
-- or after all migrations (object ownership and effective privileges are reported).
-- No passwords or secrets are read or displayed.
BEGIN TRANSACTION READ ONLY;
SET LOCAL search_path = pg_catalog;

DO $target_guard$
BEGIN
    IF current_database() <> 'raktsetu_restore_verify_20261122' THEN
        RAISE EXCEPTION 'Wrong database; expected raktsetu_restore_verify_20261122';
    END IF;
    IF inet_server_addr() IS DISTINCT FROM '127.0.0.1'::pg_catalog.inet THEN
        RAISE EXCEPTION 'Wrong server address; expected isolated server 127.0.0.1';
    END IF;
    IF current_setting('port') <> '5434' THEN
        RAISE EXCEPTION 'Wrong server port; expected isolated port 5434';
    END IF;
    IF pg_catalog.lower(
           pg_catalog.rtrim(
               pg_catalog.replace(current_setting('data_directory'), pg_catalog.chr(92), '/'),
               '/'
           )
       ) <> 'c:/users/hp world/appdata/local/raktsetu/postgresql18rehearsal5434/data' THEN
        RAISE EXCEPTION 'Wrong data directory; expected isolated PostgreSQL rehearsal directory';
    END IF;
END;
$target_guard$;


-- Role attributes and exact direct membership options.
SELECT rolname, rolcanlogin, rolinherit, rolsuper, rolcreatedb, rolcreaterole,
       rolreplication, rolbypassrls
  FROM pg_catalog.pg_roles
 WHERE rolname IN ('raktsetu', 'raktsetu_migrator', 'raktsetu_schema_owner', 'raktsetu_db_owner')
 ORDER BY rolname;

SELECT member.rolname AS member_role,
       granted.rolname AS granted_role,
       am.inherit_option,
       am.set_option,
       am.admin_option
  FROM pg_catalog.pg_auth_members am
  JOIN pg_catalog.pg_roles member ON member.oid = am.member
  JOIN pg_catalog.pg_roles granted ON granted.oid = am.roleid
 WHERE member.rolname IN ('raktsetu', 'raktsetu_migrator')
    OR granted.rolname = 'raktsetu_schema_owner'
 ORDER BY member.rolname, granted.rolname;

-- Enumerate every reachable membership path and retain options at each edge.
WITH RECURSIVE membership_paths(root_member, traversed_role, role_path, option_path) AS (
    SELECT am.member,
           am.roleid,
           ARRAY[am.member, am.roleid]::oid[],
           ARRAY[pg_catalog.format('%s -> %s [INHERIT=%s, SET=%s, ADMIN=%s]',
                   member.rolname, granted.rolname,
                   am.inherit_option, am.set_option, am.admin_option)]::text[]
      FROM pg_catalog.pg_auth_members am
      JOIN pg_catalog.pg_roles member ON member.oid = am.member
      JOIN pg_catalog.pg_roles granted ON granted.oid = am.roleid
    UNION ALL
    SELECT paths.root_member,
           am.roleid,
           paths.role_path || am.roleid,
           paths.option_path || pg_catalog.format('%s -> %s [INHERIT=%s, SET=%s, ADMIN=%s]',
                   member.rolname, granted.rolname,
                   am.inherit_option, am.set_option, am.admin_option)
      FROM membership_paths paths
      JOIN pg_catalog.pg_auth_members am ON am.member = paths.traversed_role
      JOIN pg_catalog.pg_roles member ON member.oid = am.member
      JOIN pg_catalog.pg_roles granted ON granted.oid = am.roleid
     WHERE NOT am.roleid = ANY(paths.role_path)
)
SELECT root.rolname AS starting_role,
       target.rolname AS reachable_role,
       membership_paths.option_path
  FROM membership_paths
  JOIN pg_catalog.pg_roles root ON root.oid = membership_paths.root_member
  JOIN pg_catalog.pg_roles target ON target.oid = membership_paths.traversed_role
 WHERE target.rolname = 'raktsetu_schema_owner'
 ORDER BY root.rolname, membership_paths.option_path;

-- Effective SET and immediate privilege availability. PostgreSQL 18 exposes
-- membership INHERIT through pg_auth_members.inherit_option; pg_has_role uses
-- USAGE for whether role privileges are available without SET ROLE.
SELECT pg_catalog.pg_has_role('raktsetu_migrator', 'raktsetu_schema_owner', 'SET') AS migrator_can_set_schema_owner,
       pg_catalog.pg_has_role('raktsetu_migrator', 'raktsetu_schema_owner', 'USAGE') AS migrator_has_immediate_owner_privileges,
       pg_catalog.pg_has_role('raktsetu', 'raktsetu_schema_owner', 'SET') AS app_can_set_schema_owner,
       pg_catalog.pg_has_role('raktsetu', 'raktsetu_schema_owner', 'USAGE') AS app_has_immediate_owner_privileges;

-- Schema and referenced-column privileges, including the app's pre-existing
-- CREATE privilege (reported, not changed by these role scripts).
SELECT role_name,
       pg_catalog.has_schema_privilege(role_name, 'public', 'USAGE') AS public_usage,
       pg_catalog.has_schema_privilege(role_name, 'public', 'CREATE') AS public_create,
       pg_catalog.has_column_privilege(role_name, 'public.blood_requests', 'id', 'REFERENCES') AS blood_requests_id_references
  FROM (VALUES ('raktsetu'), ('raktsetu_migrator'), ('raktsetu_schema_owner')) AS roles(role_name)
 ORDER BY role_name;

-- Database and schema ownership are observations only; this setup must not
-- transfer ownership of the database or any pre-existing application object.
SELECT d.datname, pg_catalog.pg_get_userbyid(d.datdba) AS database_owner
  FROM pg_catalog.pg_database d
 WHERE d.datname = current_database();

SELECT n.nspname, pg_catalog.pg_get_userbyid(n.nspowner) AS schema_owner
  FROM pg_catalog.pg_namespace n
 WHERE n.nspname = 'public';

-- Object ownership and creation state. to_regclass is safe for absent
-- migrations; pg_get_serial_sequence is called only if its table and column
-- exist.
WITH expected_tables(object_name, relation_oid) AS (
    SELECT 'public.ai_forecast_week_coverage_assessments',
           pg_catalog.to_regclass('public.ai_forecast_week_coverage_assessments')
    UNION ALL
    SELECT 'public.ai_blood_request_demand_snapshots',
           pg_catalog.to_regclass('public.ai_blood_request_demand_snapshots')
    UNION ALL
    SELECT 'public.blood_requests',
           pg_catalog.to_regclass('public.blood_requests')
)
SELECT e.object_name,
       CASE WHEN c.oid IS NULL THEN 'NOT YET CREATED' ELSE 'CREATED' END AS object_status,
       c.relkind,
       CASE WHEN c.oid IS NULL THEN NULL
            ELSE pg_catalog.pg_get_userbyid(c.relowner) END AS object_owner
  FROM expected_tables e
  LEFT JOIN pg_catalog.pg_class c ON c.oid = e.relation_oid
 ORDER BY e.object_name;

WITH coverage_table AS (
    SELECT pg_catalog.to_regclass('public.ai_forecast_week_coverage_assessments') AS relation_oid
),
coverage_column AS (
    SELECT relation_oid,
           EXISTS (
               SELECT 1 FROM pg_catalog.pg_attribute a
                WHERE a.attrelid = relation_oid
                  AND a.attname = 'assessment_sequence'
                  AND NOT a.attisdropped
           ) AS column_exists
      FROM coverage_table
),
expected_sequence(sequence_oid) AS (
    SELECT CASE WHEN relation_oid IS NULL OR NOT column_exists THEN NULL::regclass
                ELSE pg_catalog.to_regclass(pg_catalog.pg_get_serial_sequence(
                    'public.ai_forecast_week_coverage_assessments',
                    'assessment_sequence'))
           END
      FROM coverage_column
)
SELECT 'public.ai_forecast_week_coverage_assessments.assessment_sequence' AS object_name,
       CASE WHEN sequence_oid IS NULL THEN 'NOT YET CREATED' ELSE 'CREATED' END AS object_status,
       c.relkind,
       CASE WHEN c.oid IS NULL THEN NULL
            ELSE pg_catalog.pg_get_userbyid(c.relowner) END AS object_owner
  FROM expected_sequence e
  LEFT JOIN pg_catalog.pg_class c ON c.oid = e.sequence_oid;
WITH expected_functions(function_name) AS (
    VALUES
        ('prevent_ai_forecast_week_coverage_mutation'),
        ('prevent_ai_blood_request_demand_snapshot_mutation')
)
SELECT e.function_name,
       CASE WHEN p.oid IS NULL THEN 'NOT YET CREATED' ELSE 'CREATED' END AS object_status,
       CASE WHEN p.oid IS NULL THEN NULL
            ELSE pg_catalog.pg_get_userbyid(p.proowner) END AS function_owner,
       p.proacl
  FROM expected_functions e
  LEFT JOIN pg_catalog.pg_namespace n ON n.nspname = 'public'
  LEFT JOIN pg_catalog.pg_proc p
    ON p.pronamespace = n.oid
   AND p.proname = e.function_name
   AND p.pronargs = 0
 ORDER BY e.function_name;
WITH expected_triggers(table_name, trigger_name) AS (
    VALUES
        ('ai_forecast_week_coverage_assessments', 'trg_ai_forecast_week_coverage_no_update_delete'),
        ('ai_forecast_week_coverage_assessments', 'trg_ai_forecast_week_coverage_no_truncate'),
        ('ai_blood_request_demand_snapshots', 'trg_ai_blood_request_demand_snapshot_no_update_delete'),
        ('ai_blood_request_demand_snapshots', 'trg_ai_blood_request_demand_snapshot_no_truncate')
)
SELECT e.table_name,
       e.trigger_name,
       CASE WHEN t.oid IS NULL THEN 'NOT YET CREATED' ELSE 'CREATED' END AS object_status,
       t.tgenabled AS trigger_enabled,
       CASE WHEN c.oid IS NULL THEN NULL
            ELSE pg_catalog.pg_get_userbyid(c.relowner) END AS table_owner,
       p.proname AS trigger_function,
       CASE WHEN p.oid IS NULL THEN NULL
            ELSE pg_catalog.pg_get_userbyid(p.proowner) END AS function_owner
  FROM expected_triggers e
  LEFT JOIN pg_catalog.pg_namespace n ON n.nspname = 'public'
  LEFT JOIN pg_catalog.pg_class c ON c.relnamespace = n.oid
                                 AND c.relname = e.table_name
  LEFT JOIN pg_catalog.pg_trigger t ON t.tgrelid = c.oid
                                   AND t.tgname = e.trigger_name
                                   AND NOT t.tgisinternal
  LEFT JOIN pg_catalog.pg_proc p ON p.oid = t.tgfoid
 ORDER BY e.table_name, e.trigger_name;
-- Effective application table privileges, including inherited grants.
-- Missing target relations are reported without resolving invalid names.
WITH expected_tables(table_name, relation_oid) AS (
    SELECT 'ai_forecast_week_coverage_assessments',
           pg_catalog.to_regclass('public.ai_forecast_week_coverage_assessments')
    UNION ALL
    SELECT 'ai_blood_request_demand_snapshots',
           pg_catalog.to_regclass('public.ai_blood_request_demand_snapshots')
)
SELECT e.table_name, privileges.privilege,
       CASE WHEN e.relation_oid IS NULL THEN 'NOT YET CREATED'
            ELSE pg_catalog.has_table_privilege(
                     'raktsetu', e.relation_oid, privileges.privilege
                 )::text
       END AS effective_for_application
  FROM expected_tables e
 CROSS JOIN (VALUES ('SELECT'), ('INSERT'), ('UPDATE'), ('DELETE'), ('TRUNCATE'), ('TRIGGER')) AS privileges(privilege)
 ORDER BY e.table_name, privileges.privilege;
WITH expected_functions(function_name, function_oid) AS (
    SELECT function_name,
           pg_catalog.to_regprocedure('public.' || function_name || '()')
      FROM (VALUES
          ('prevent_ai_forecast_week_coverage_mutation'),
          ('prevent_ai_blood_request_demand_snapshot_mutation')
      ) AS names(function_name)
)
SELECT function_name,
       CASE WHEN function_oid IS NULL THEN 'NOT YET CREATED'
            ELSE pg_catalog.has_function_privilege(
                     'raktsetu', function_oid, 'EXECUTE'
                 )::text
       END AS effective_execute_for_application
  FROM expected_functions
 ORDER BY function_name;
-- Confirm expected columns without resolving missing tables/columns as errors.
WITH expected_columns(table_name, column_name, relation_oid) AS (
    SELECT 'blood_requests', 'id', pg_catalog.to_regclass('public.blood_requests')
    UNION ALL
    SELECT 'ai_forecast_week_coverage_assessments', 'aggregation_source_version',
           pg_catalog.to_regclass('public.ai_forecast_week_coverage_assessments')
)
SELECT 'public' AS table_schema,
       e.table_name,
       e.column_name,
       CASE WHEN e.relation_oid IS NULL OR a.attnum IS NULL
            THEN 'NOT YET CREATED' ELSE 'CREATED' END AS object_status,
       CASE WHEN a.attnum IS NULL THEN NULL
            ELSE pg_catalog.format_type(a.atttypid, a.atttypmod) END AS data_type,
       CASE WHEN a.attnum IS NULL THEN NULL
            ELSE (NOT a.attnotnull)::text END AS is_nullable,
       pg_catalog.pg_get_expr(d.adbin, d.adrelid) AS column_default
  FROM expected_columns e
  LEFT JOIN pg_catalog.pg_class c ON c.oid = e.relation_oid
  LEFT JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid
                                     AND a.attname = e.column_name
                                     AND NOT a.attisdropped
  LEFT JOIN pg_catalog.pg_attrdef d ON d.adrelid = c.oid
                                   AND d.adnum = a.attnum
 ORDER BY e.table_name, e.column_name;
ROLLBACK;
