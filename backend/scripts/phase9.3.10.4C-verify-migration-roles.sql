-- DRAFT ONLY — read-only verification queries; do not treat their presence as
-- evidence that any role, grant, migration, or object currently exists.
-- This script uses BEGIN TRANSACTION READ ONLY and ends with ROLLBACK; it has
-- no DDL or DML. For production, connect to raktsetu after setup/migrations.
-- For isolated rehearsal, connect to raktsetu_restore_verify_20261122_clean
-- on 127.0.0.1:5433 only after independently confirming the isolated server's
-- data directory is C:\Users\<LOCAL_USER>\AppData\Local\RaktSetu\PostgreSQL18RestoreTest\data.
-- This verifier is read-only but does not itself enforce a server/database guard.
-- No passwords or secrets are read or displayed.

BEGIN TRANSACTION READ ONLY;
SET LOCAL search_path = pg_catalog;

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
WITH RECURSIVE membership_paths(root_member, current_role, role_path, option_path) AS (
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
      JOIN pg_catalog.pg_auth_members am ON am.member = paths.current_role
      JOIN pg_catalog.pg_roles member ON member.oid = am.member
      JOIN pg_catalog.pg_roles granted ON granted.oid = am.roleid
     WHERE NOT am.roleid = ANY(paths.role_path)
)
SELECT root.rolname AS starting_role,
       target.rolname AS reachable_role,
       membership_paths.option_path
  FROM membership_paths
  JOIN pg_catalog.pg_roles root ON root.oid = membership_paths.root_member
  JOIN pg_catalog.pg_roles target ON target.oid = membership_paths.current_role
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

-- Object ownership. The coverage identity sequence is table-owned; triggers
-- are attached to their tables and have no independent owner field.
SELECT c.relname AS object_name,
       c.relkind,
       pg_catalog.pg_get_userbyid(c.relowner) AS object_owner
  FROM pg_catalog.pg_class c
 WHERE c.oid IN (
       pg_catalog.to_regclass('public.ai_forecast_week_coverage_assessments'),
       pg_catalog.to_regclass('public.ai_blood_request_demand_snapshots'),
       pg_catalog.to_regclass(pg_catalog.pg_get_serial_sequence(
           'public.ai_forecast_week_coverage_assessments', 'assessment_sequence')),
       pg_catalog.to_regclass('public.blood_requests')
 )
 ORDER BY c.relkind, c.relname;

SELECT p.proname AS function_name,
       pg_catalog.pg_get_userbyid(p.proowner) AS function_owner,
       p.proacl
  FROM pg_catalog.pg_proc p
  JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
 WHERE n.nspname = 'public'
   AND p.proname IN (
       'prevent_ai_forecast_week_coverage_mutation',
       'prevent_ai_blood_request_demand_snapshot_mutation'
   )
 ORDER BY p.proname;

SELECT t.tgname AS trigger_name,
       t.tgenabled AS trigger_enabled,
       c.relname AS attached_table,
       pg_catalog.pg_get_userbyid(c.relowner) AS table_owner,
       p.proname AS trigger_function,
       pg_catalog.pg_get_userbyid(p.proowner) AS function_owner
  FROM pg_catalog.pg_trigger t
  JOIN pg_catalog.pg_class c ON c.oid = t.tgrelid
  JOIN pg_catalog.pg_proc p ON p.oid = t.tgfoid
  JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
 WHERE NOT t.tgisinternal
   AND n.nspname = 'public'
   AND c.relname IN ('ai_forecast_week_coverage_assessments', 'ai_blood_request_demand_snapshots')
 ORDER BY c.relname, t.tgname;

-- Effective application table privileges, including inherited grants.
SELECT table_name, privilege,
       pg_catalog.has_table_privilege(
           'raktsetu', 'public.' || table_name, privilege
       ) AS effective_for_application
  FROM (VALUES
       ('ai_forecast_week_coverage_assessments'),
       ('ai_blood_request_demand_snapshots')
  ) AS tables(table_name)
 CROSS JOIN (VALUES ('SELECT'), ('INSERT'), ('UPDATE'), ('DELETE'), ('TRUNCATE'), ('TRIGGER')) AS privileges(privilege)
 ORDER BY table_name, privilege;

SELECT function_name,
       pg_catalog.has_function_privilege('raktsetu', 'public.' || function_name || '()', 'EXECUTE')
           AS effective_execute_for_application
  FROM (VALUES
       ('prevent_ai_forecast_week_coverage_mutation'),
       ('prevent_ai_blood_request_demand_snapshot_mutation')
  ) AS functions(function_name)
 ORDER BY function_name;

-- Confirm the parent key and the migration-specific expected source column.
SELECT table_schema, table_name, column_name, data_type, is_nullable, column_default
  FROM information_schema.columns
 WHERE (table_schema = 'public' AND table_name = 'blood_requests' AND column_name = 'id')
    OR (table_schema = 'public' AND table_name = 'ai_forecast_week_coverage_assessments'
        AND column_name = 'aggregation_source_version')
 ORDER BY table_name, ordinal_position;

ROLLBACK;
