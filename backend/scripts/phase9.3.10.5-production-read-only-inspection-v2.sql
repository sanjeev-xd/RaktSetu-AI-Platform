\set ON_ERROR_STOP on

BEGIN READ ONLY;

-- Confirm target before catalog inspection.
SELECT CASE
         WHEN current_database() = 'raktsetu'
          AND inet_server_addr() IS NOT DISTINCT FROM '127.0.0.1'::inet
          AND inet_server_port() = 5432
         THEN 'true'
         ELSE 'false'
       END AS target_matches
\gset

\if :target_matches
\echo 'Target confirmed: raktsetu at 127.0.0.1:5432'
\else
\echo 'Target mismatch; rolling back and stopping.'
ROLLBACK;
\quit 3
\endif

-- Connection identity and transaction mode.
SELECT current_database() AS database_name,
       current_user,
       session_user,
       inet_server_addr() AS server_address,
       inet_server_port() AS server_port,
       version() AS server_version,
       pg_is_in_recovery() AS in_recovery,
       current_setting('transaction_read_only') AS transaction_read_only;

-- Database and public schema owners.
SELECT d.datname,
       pg_catalog.pg_get_userbyid(d.datdba) AS database_owner,
       n.nspname AS schema_name,
       pg_catalog.pg_get_userbyid(n.nspowner) AS schema_owner
FROM pg_catalog.pg_database d
CROSS JOIN pg_catalog.pg_namespace n
WHERE d.datname = current_database()
  AND n.nspname = 'public';

-- Database and public-schema ACLs, including grantor and PUBLIC.
SELECT 'DATABASE' AS object_type,
       d.datname AS object_name,
       CASE WHEN x.grantee = 0 THEN 'PUBLIC'
            ELSE pg_catalog.pg_get_userbyid(x.grantee) END AS grantee,
       pg_catalog.pg_get_userbyid(x.grantor) AS grantor,
       x.privilege_type,
       x.is_grantable
FROM pg_catalog.pg_database d
CROSS JOIN LATERAL pg_catalog.unnest(
    COALESCE(d.datacl, pg_catalog.acldefault('d', d.datdba))
) AS acl_source(acl_item)
CROSS JOIN LATERAL pg_catalog.aclexplode(ARRAY[acl_source.acl_item]) AS x
WHERE d.datname = current_database()

UNION ALL

SELECT 'SCHEMA',
       n.nspname,
       CASE WHEN x.grantee = 0 THEN 'PUBLIC'
            ELSE pg_catalog.pg_get_userbyid(x.grantee) END,
       pg_catalog.pg_get_userbyid(x.grantor),
       x.privilege_type,
       x.is_grantable
FROM pg_catalog.pg_namespace n
CROSS JOIN LATERAL pg_catalog.unnest(
    COALESCE(n.nspacl, pg_catalog.acldefault('n', n.nspowner))
) AS acl_source(acl_item)
CROSS JOIN LATERAL pg_catalog.aclexplode(ARRAY[acl_source.acl_item]) AS x
WHERE n.nspname = 'public'
ORDER BY 1, 2, 3, 5;

-- Relevant role attributes. No credential fields are selected.
SELECT rolname,
       rolcanlogin,
       rolinherit,
       rolsuper,
       rolcreatedb,
       rolcreaterole,
       rolreplication,
       rolbypassrls
FROM pg_catalog.pg_roles
WHERE rolname IN (
    'raktsetu',
    'raktsetu_migrator',
    'raktsetu_schema_owner',
    'raktsetu_db_owner'
)
ORDER BY rolname;

-- Direct membership edges and PostgreSQL 18 membership options.
SELECT member.rolname AS member_role,
       granted.rolname AS granted_role,
       am.inherit_option,
       am.set_option,
       am.admin_option
FROM pg_catalog.pg_auth_members am
JOIN pg_catalog.pg_roles member ON member.oid = am.member
JOIN pg_catalog.pg_roles granted ON granted.oid = am.roleid
WHERE member.rolname IN (
          'raktsetu',
          'raktsetu_migrator',
          'raktsetu_schema_owner',
          'raktsetu_db_owner'
      )
   OR granted.rolname IN (
          'raktsetu',
          'raktsetu_migrator',
          'raktsetu_schema_owner',
          'raktsetu_db_owner'
      )
ORDER BY member.rolname, granted.rolname;

-- Reachable membership paths, retaining options for every edge.
WITH RECURSIVE membership_paths
    (root_member, traversed_role, role_path, option_path) AS (
    SELECT am.member,
           am.roleid,
           ARRAY[am.member, am.roleid]::oid[],
           ARRAY[pg_catalog.format(
               '%s -> %s [INHERIT=%s, SET=%s, ADMIN=%s]',
               member.rolname, granted.rolname,
               am.inherit_option, am.set_option, am.admin_option
           )]::text[]
    FROM pg_catalog.pg_auth_members am
    JOIN pg_catalog.pg_roles member ON member.oid = am.member
    JOIN pg_catalog.pg_roles granted ON granted.oid = am.roleid
    WHERE member.rolname IN (
        'raktsetu',
        'raktsetu_migrator',
        'raktsetu_schema_owner',
        'raktsetu_db_owner'
    )

    UNION ALL

    SELECT paths.root_member,
           am.roleid,
           paths.role_path || am.roleid,
           paths.option_path || pg_catalog.format(
               '%s -> %s [INHERIT=%s, SET=%s, ADMIN=%s]',
               member.rolname, granted.rolname,
               am.inherit_option, am.set_option, am.admin_option
           )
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
ORDER BY root.rolname, target.rolname, membership_paths.option_path;

-- Effective SET and USAGE checks; missing roles return NULL.
SELECT member_role.rolname AS member_role,
       granted_role.rolname AS granted_role,
       CASE WHEN member_role.oid IS NOT NULL AND granted_role.oid IS NOT NULL
            THEN pg_catalog.pg_has_role(
                member_role.oid, granted_role.oid, 'SET'
            ) END AS can_set,
       CASE WHEN member_role.oid IS NOT NULL AND granted_role.oid IS NOT NULL
            THEN pg_catalog.pg_has_role(
                member_role.oid, granted_role.oid, 'USAGE'
            ) END AS has_immediate_usage
FROM (VALUES ('raktsetu'), ('raktsetu_migrator'))
     AS wanted_member(role_name)
LEFT JOIN pg_catalog.pg_roles member_role
       ON member_role.rolname = wanted_member.role_name
CROSS JOIN (VALUES ('raktsetu_schema_owner'))
     AS wanted_granted(role_name)
LEFT JOIN pg_catalog.pg_roles granted_role
       ON granted_role.rolname = wanted_granted.role_name
ORDER BY wanted_member.role_name;

-- Effective database and public-schema privileges for raktsetu.
SELECT r.rolname,
       d.datname,
       CASE WHEN r.oid IS NOT NULL
            THEN pg_catalog.has_database_privilege(r.oid, d.oid, 'CONNECT') END
            AS can_connect,
       CASE WHEN r.oid IS NOT NULL
            THEN pg_catalog.has_database_privilege(r.oid, d.oid, 'CREATE') END
            AS can_create_database_objects,
       CASE WHEN r.oid IS NOT NULL
            THEN pg_catalog.has_database_privilege(r.oid, d.oid, 'TEMP') END
            AS can_create_temp,
       CASE WHEN r.oid IS NOT NULL
            THEN pg_catalog.has_schema_privilege(r.oid, n.oid, 'USAGE') END
            AS public_usage,
       CASE WHEN r.oid IS NOT NULL
            THEN pg_catalog.has_schema_privilege(r.oid, n.oid, 'CREATE') END
            AS public_create
FROM (SELECT oid, rolname
      FROM pg_catalog.pg_roles
      WHERE rolname = 'raktsetu') r
CROSS JOIN pg_catalog.pg_database d
CROSS JOIN pg_catalog.pg_namespace n
WHERE d.datname = current_database()
  AND n.nspname = 'public';

-- Public tables/views and ownership.
SELECT c.relname AS relation_name,
       c.relkind,
       pg_catalog.pg_get_userbyid(c.relowner) AS relation_owner
FROM pg_catalog.pg_class c
JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname = 'public'
  AND c.relkind IN ('r', 'p', 'v', 'm', 'f')
ORDER BY c.relkind, c.relname;

-- Presence and ownership of relations relevant to these migrations.
SELECT expected.relname AS expected_relation,
       c.oid IS NOT NULL AS relation_exists,
       c.relkind,
       CASE WHEN c.oid IS NOT NULL
            THEN pg_catalog.pg_get_userbyid(c.relowner) END AS relation_owner
FROM (VALUES
    ('blood_requests'),
    ('ai_forecast_week_coverage_assessments'),
    ('ai_blood_request_demand_snapshots')
) AS expected(relname)
LEFT JOIN pg_catalog.pg_namespace n ON n.nspname = 'public'
LEFT JOIN pg_catalog.pg_class c
       ON c.relnamespace = n.oid
      AND c.relname = expected.relname
ORDER BY expected.relname;

-- Expected columns, types, nullability, defaults and identity modes.
-- Missing relations or columns appear with NULL metadata.
WITH expected_columns(relname, attname) AS (
    VALUES
    ('ai_forecast_week_coverage_assessments', 'assessment_id'),
    ('ai_forecast_week_coverage_assessments', 'assessment_sequence'),
    ('ai_forecast_week_coverage_assessments', 'week_start'),
    ('ai_forecast_week_coverage_assessments', 'coverage_scope'),
    ('ai_forecast_week_coverage_assessments', 'city_key'),
    ('ai_forecast_week_coverage_assessments', 'coverage_status'),
    ('ai_forecast_week_coverage_assessments', 'coverage_basis'),
    ('ai_forecast_week_coverage_assessments', 'covered_from_local'),
    ('ai_forecast_week_coverage_assessments', 'covered_to_local'),
    ('ai_forecast_week_coverage_assessments', 'assessed_by'),
    ('ai_forecast_week_coverage_assessments', 'evidence_reference'),
    ('ai_forecast_week_coverage_assessments', 'notes'),
    ('ai_forecast_week_coverage_assessments', 'assessed_at'),
    ('ai_forecast_week_coverage_assessments', 'aggregation_source_version'),
    ('ai_blood_request_demand_snapshots', 'request_id'),
    ('ai_blood_request_demand_snapshots', 'original_created_at'),
    ('ai_blood_request_demand_snapshots', 'original_blood_group'),
    ('ai_blood_request_demand_snapshots', 'original_component'),
    ('ai_blood_request_demand_snapshots', 'original_units'),
    ('ai_blood_request_demand_snapshots', 'original_city_key'),
    ('ai_blood_request_demand_snapshots', 'snapshot_created_at'),
    ('blood_requests', 'id')
)
SELECT e.relname AS expected_relation,
       e.attname AS expected_column,
       a.attnum IS NOT NULL AS column_exists,
       CASE WHEN a.attnum IS NOT NULL
            THEN pg_catalog.format_type(a.atttypid, a.atttypmod) END AS data_type,
       a.attnotnull AS not_null,
       a.attidentity AS identity_kind,
       pg_catalog.pg_get_expr(ad.adbin, ad.adrelid) AS default_expression,
       a.attacl AS explicit_column_acl
FROM expected_columns e
LEFT JOIN pg_catalog.pg_namespace n ON n.nspname = 'public'
LEFT JOIN pg_catalog.pg_class c
       ON c.relnamespace = n.oid
      AND c.relname = e.relname
LEFT JOIN pg_catalog.pg_attribute a
       ON a.attrelid = c.oid
      AND a.attname = e.attname
      AND a.attnum > 0
      AND NOT a.attisdropped
LEFT JOIN pg_catalog.pg_attrdef ad
       ON ad.adrelid = c.oid
      AND ad.adnum = a.attnum
ORDER BY e.relname, a.attnum NULLS LAST, e.attname;

-- The base migration requires GENERATED ALWAYS ('a').
-- 'd' is also recognized as an identity but is a mode mismatch.
SELECT c.relname AS table_name,
       a.attname AS identity_column,
       a.attidentity AS actual_identity_mode,
       CASE a.attidentity
           WHEN 'a' THEN 'GENERATED ALWAYS'
           WHEN 'd' THEN 'GENERATED BY DEFAULT'
           ELSE 'NOT AN IDENTITY COLUMN'
       END AS actual_identity_description,
       CASE a.attidentity
           WHEN 'a' THEN 'MATCH'
           WHEN 'd' THEN 'MODE MISMATCH'
           ELSE 'MISSING'
       END AS expected_always_result
FROM pg_catalog.pg_class c
JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid
WHERE n.nspname = 'public'
  AND c.relname = 'ai_forecast_week_coverage_assessments'
  AND a.attname = 'assessment_sequence'
  AND a.attnum > 0
  AND NOT a.attisdropped;

-- Constraints, validation states and foreign-key definitions.
SELECT n.nspname AS schema_name,
       t.relname AS table_name,
       con.conname AS constraint_name,
       con.contype AS constraint_type,
       con.convalidated,
       pg_catalog.pg_get_constraintdef(con.oid, true) AS definition
FROM pg_catalog.pg_constraint con
JOIN pg_catalog.pg_class t ON t.oid = con.conrelid
JOIN pg_catalog.pg_namespace n ON n.oid = t.relnamespace
WHERE n.nspname = 'public'
  AND t.relname IN (
      'blood_requests',
      'ai_forecast_week_coverage_assessments',
      'ai_blood_request_demand_snapshots'
  )
ORDER BY t.relname, con.contype, con.conname;

-- Index definitions and validity.
SELECT t.relname AS table_name,
       i.relname AS index_name,
       x.indisprimary,
       x.indisunique,
       x.indisvalid,
       x.indisready,
       x.indislive,
       pg_catalog.pg_get_indexdef(x.indexrelid) AS definition
FROM pg_catalog.pg_index x
JOIN pg_catalog.pg_class t ON t.oid = x.indrelid
JOIN pg_catalog.pg_class i ON i.oid = x.indexrelid
JOIN pg_catalog.pg_namespace n ON n.oid = t.relnamespace
WHERE n.nspname = 'public'
  AND t.relname IN (
      'blood_requests',
      'ai_forecast_week_coverage_assessments',
      'ai_blood_request_demand_snapshots'
  )
ORDER BY t.relname, i.relname;

-- Identity sequence ownership and dependency.
-- Both sides of pg_depend are explicitly constrained to pg_class objects.
SELECT tn.nspname AS table_schema,
       t.relname AS table_name,
       a.attname AS identity_column,
       a.attidentity AS identity_mode,
       sn.nspname AS sequence_schema,
       s.relname AS sequence_name,
       pg_catalog.pg_get_userbyid(s.relowner) AS sequence_owner,
       q.seqstart,
       q.seqincrement,
       q.seqmin,
       q.seqmax,
       q.seqcache,
       q.seqcycle
FROM pg_catalog.pg_depend d
JOIN pg_catalog.pg_class s
     ON d.classid = 'pg_catalog.pg_class'::pg_catalog.regclass
    AND d.objid = s.oid
    AND d.objsubid = 0
    AND s.relkind = 'S'
JOIN pg_catalog.pg_namespace sn ON sn.oid = s.relnamespace
JOIN pg_catalog.pg_class t
     ON d.refclassid = 'pg_catalog.pg_class'::pg_catalog.regclass
    AND d.refobjid = t.oid
JOIN pg_catalog.pg_namespace tn ON tn.oid = t.relnamespace
JOIN pg_catalog.pg_attribute a
     ON a.attrelid = t.oid
    AND a.attnum = d.refobjsubid
JOIN pg_catalog.pg_sequence q ON q.seqrelid = s.oid
WHERE d.deptype = 'i'
  AND tn.nspname = 'public'
  AND t.relname = 'ai_forecast_week_coverage_assessments'
  AND a.attname = 'assessment_sequence'
  AND a.attnum > 0
  AND NOT a.attisdropped
  AND a.attidentity IN ('a', 'd')
ORDER BY t.relname, a.attname;

-- Effective table privileges for raktsetu.
-- Missing roles or relations produce no rows rather than name-resolution errors.
WITH app AS (
    SELECT oid, rolname
    FROM pg_catalog.pg_roles
    WHERE rolname = 'raktsetu'
),
relations AS (
    SELECT c.oid, c.relname, c.relkind
    FROM pg_catalog.pg_class c
    JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
    WHERE n.nspname = 'public'
      AND c.relname IN (
          'blood_requests',
          'ai_forecast_week_coverage_assessments',
          'ai_blood_request_demand_snapshots'
      )
),
table_privileges(privilege_name) AS (
    VALUES ('SELECT'), ('INSERT'), ('UPDATE'), ('DELETE'),
           ('TRUNCATE'), ('REFERENCES'), ('TRIGGER')
)
SELECT app.rolname,
       relations.relname,
       table_privileges.privilege_name,
       pg_catalog.has_table_privilege(
           app.oid, relations.oid, table_privileges.privilege_name
       ) AS effective_privilege
FROM app
CROSS JOIN relations
CROSS JOIN table_privileges
WHERE relations.relkind IN ('r', 'p', 'v', 'm', 'f')
ORDER BY relations.relname, table_privileges.privilege_name;

-- Direct ACL entries for relevant tables/views.
-- These are relation ACLs, so acldefault uses the 'r' object type.
SELECT c.relname AS relation_name,
       CASE WHEN x.grantee = 0 THEN 'PUBLIC'
            ELSE pg_catalog.pg_get_userbyid(x.grantee) END AS grantee,
       pg_catalog.pg_get_userbyid(x.grantor) AS grantor,
       x.privilege_type,
       x.is_grantable
FROM pg_catalog.pg_class c
JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
CROSS JOIN LATERAL pg_catalog.unnest(
    COALESCE(c.relacl, pg_catalog.acldefault('r', c.relowner))
) AS acl_source(acl_item)
CROSS JOIN LATERAL pg_catalog.aclexplode(ARRAY[acl_source.acl_item]) AS x
WHERE n.nspname = 'public'
  AND c.relname IN (
      'blood_requests',
      'ai_forecast_week_coverage_assessments',
      'ai_blood_request_demand_snapshots'
  )
ORDER BY c.relname, grantee, x.privilege_type;

-- Explicit column ACL on blood_requests.id, if present.
SELECT c.relname AS table_name,
       a.attname AS column_name,
       CASE WHEN x.grantee = 0 THEN 'PUBLIC'
            ELSE pg_catalog.pg_get_userbyid(x.grantee) END AS grantee,
       pg_catalog.pg_get_userbyid(x.grantor) AS grantor,
       x.privilege_type,
       x.is_grantable
FROM pg_catalog.pg_class c
JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid
CROSS JOIN LATERAL pg_catalog.unnest(
    COALESCE(a.attacl, '{}'::pg_catalog.aclitem[])
) AS acl_source(acl_item)
CROSS JOIN LATERAL pg_catalog.aclexplode(ARRAY[acl_source.acl_item]) AS x
WHERE n.nspname = 'public'
  AND c.relname = 'blood_requests'
  AND a.attname = 'id'
  AND a.attnum > 0
  AND NOT a.attisdropped
ORDER BY grantee, x.privilege_type;

-- Effective REFERENCES on blood_requests.id; absent roles/objects return NULL.
SELECT wanted.role_name,
       c.relname AS table_name,
       a.attname AS column_name,
       CASE WHEN r.oid IS NOT NULL
              AND c.oid IS NOT NULL
              AND a.attnum IS NOT NULL
            THEN pg_catalog.has_column_privilege(
                r.oid, c.oid, a.attname, 'REFERENCES'
            )
       END AS effective_references
FROM (VALUES
    ('raktsetu'),
    ('raktsetu_schema_owner'),
    ('raktsetu_migrator')
) AS wanted(role_name)
LEFT JOIN pg_catalog.pg_roles r ON r.rolname = wanted.role_name
LEFT JOIN pg_catalog.pg_namespace n ON n.nspname = 'public'
LEFT JOIN pg_catalog.pg_class c
       ON c.relnamespace = n.oid
      AND c.relname = 'blood_requests'
LEFT JOIN pg_catalog.pg_attribute a
       ON a.attrelid = c.oid
      AND a.attname = 'id'
      AND a.attnum > 0
      AND NOT a.attisdropped
ORDER BY wanted.role_name;

-- Effective privileges on the coverage identity sequence, if it exists.
SELECT r.rolname,
       s.relname AS sequence_name,
       pg_catalog.pg_get_userbyid(s.relowner) AS sequence_owner,
       pg_catalog.has_sequence_privilege(r.oid, s.oid, 'USAGE') AS can_use,
       pg_catalog.has_sequence_privilege(r.oid, s.oid, 'SELECT') AS can_select,
       pg_catalog.has_sequence_privilege(r.oid, s.oid, 'UPDATE') AS can_update
FROM pg_catalog.pg_roles r
JOIN pg_catalog.pg_depend d
     ON d.classid = 'pg_catalog.pg_class'::pg_catalog.regclass
    AND d.objsubid = 0
    AND d.deptype = 'i'
JOIN pg_catalog.pg_class s
     ON s.oid = d.objid
    AND s.relkind = 'S'
JOIN pg_catalog.pg_namespace sn ON sn.oid = s.relnamespace
JOIN pg_catalog.pg_class t
     ON d.refclassid = 'pg_catalog.pg_class'::pg_catalog.regclass
    AND t.oid = d.refobjid
JOIN pg_catalog.pg_namespace tn ON tn.oid = t.relnamespace
JOIN pg_catalog.pg_attribute a
     ON a.attrelid = t.oid
    AND a.attnum = d.refobjsubid
WHERE r.rolname = 'raktsetu'
  AND sn.nspname = 'public'
  AND tn.nspname = 'public'
  AND t.relname = 'ai_forecast_week_coverage_assessments'
  AND a.attname = 'assessment_sequence'
  AND a.attidentity IN ('a', 'd');

-- Protection functions, ownership, settings and effective application EXECUTE.
SELECT n.nspname AS function_schema,
       p.proname AS function_name,
       pg_catalog.pg_get_userbyid(p.proowner) AS function_owner,
       p.prosecdef AS security_definer,
       p.proconfig AS function_settings,
       pg_catalog.pg_get_function_identity_arguments(p.oid) AS arguments,
       CASE WHEN r.oid IS NOT NULL
            THEN pg_catalog.has_function_privilege(r.oid, p.oid, 'EXECUTE') END
            AS app_effective_execute
FROM pg_catalog.pg_proc p
JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
LEFT JOIN pg_catalog.pg_roles r ON r.rolname = 'raktsetu'
WHERE n.nspname = 'public'
  AND p.proname IN (
      'prevent_ai_forecast_week_coverage_mutation',
      'prevent_ai_blood_request_demand_snapshot_mutation'
  )
ORDER BY p.proname;

-- Protection function ACL entries, including PUBLIC.
SELECT n.nspname AS function_schema,
       p.proname AS function_name,
       CASE WHEN x.grantee = 0 THEN 'PUBLIC'
            ELSE pg_catalog.pg_get_userbyid(x.grantee) END AS grantee,
       pg_catalog.pg_get_userbyid(x.grantor) AS grantor,
       x.privilege_type,
       x.is_grantable
FROM pg_catalog.pg_proc p
JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
CROSS JOIN LATERAL pg_catalog.unnest(
    COALESCE(p.proacl, pg_catalog.acldefault('f', p.proowner))
) AS acl_source(acl_item)
CROSS JOIN LATERAL pg_catalog.aclexplode(ARRAY[acl_source.acl_item]) AS x
WHERE n.nspname = 'public'
  AND p.proname IN (
      'prevent_ai_forecast_week_coverage_mutation',
      'prevent_ai_blood_request_demand_snapshot_mutation'
  )
ORDER BY p.proname, grantee, x.privilege_type;

-- Protection triggers, definitions, enabled states and function owners.
SELECT n.nspname AS table_schema,
       t.relname AS table_name,
       tr.tgname AS trigger_name,
       tr.tgenabled AS enabled_code,
       CASE tr.tgenabled
           WHEN 'O' THEN 'enabled'
           WHEN 'D' THEN 'disabled'
           WHEN 'R' THEN 'replica'
           WHEN 'A' THEN 'always'
           ELSE 'unknown'
       END AS enabled_state,
       p.proname AS function_name,
       pg_catalog.pg_get_userbyid(p.proowner) AS function_owner,
       pg_catalog.pg_get_triggerdef(tr.oid, true) AS definition
FROM pg_catalog.pg_trigger tr
JOIN pg_catalog.pg_class t ON t.oid = tr.tgrelid
JOIN pg_catalog.pg_namespace n ON n.oid = t.relnamespace
JOIN pg_catalog.pg_proc p ON p.oid = tr.tgfoid
WHERE n.nspname = 'public'
  AND t.relname IN (
      'ai_forecast_week_coverage_assessments',
      'ai_blood_request_demand_snapshots'
  )
  AND NOT tr.tgisinternal
ORDER BY t.relname, tr.tgname;

-- Migration-history-like objects, if present. Names only; no ledger is assumed
-- and no table contents are read.
SELECT n.nspname,
       c.relname,
       c.relkind,
       pg_catalog.pg_get_userbyid(c.relowner) AS object_owner
FROM pg_catalog.pg_class c
JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
WHERE lower(c.relname) ~ '(flyway|liquibase|schema_version|migration|changelog)'
  AND c.relkind IN ('r', 'p', 'v', 'm')
ORDER BY n.nspname, c.relname;

-- Expected-object presence by migration stage. Presence alone does not prove
-- definitions, validity, ownership or privileges; inspect the detailed results.
WITH expected(stage, kind, relname, object_name) AS (
    VALUES
    ('9.3.10 base', 'table', 'ai_forecast_week_coverage_assessments', 'ai_forecast_week_coverage_assessments'),
    ('9.3.10 base', 'identity', 'ai_forecast_week_coverage_assessments', 'assessment_sequence'),
    ('9.3.10 base', 'column', 'ai_forecast_week_coverage_assessments', 'assessment_id'),
    ('9.3.10 base', 'column', 'ai_forecast_week_coverage_assessments', 'assessment_sequence'),
    ('9.3.10 base', 'column', 'ai_forecast_week_coverage_assessments', 'week_start'),
    ('9.3.10 base', 'column', 'ai_forecast_week_coverage_assessments', 'coverage_scope'),
    ('9.3.10 base', 'column', 'ai_forecast_week_coverage_assessments', 'city_key'),
    ('9.3.10 base', 'column', 'ai_forecast_week_coverage_assessments', 'coverage_status'),
    ('9.3.10 base', 'column', 'ai_forecast_week_coverage_assessments', 'coverage_basis'),
    ('9.3.10 base', 'column', 'ai_forecast_week_coverage_assessments', 'covered_from_local'),
    ('9.3.10 base', 'column', 'ai_forecast_week_coverage_assessments', 'covered_to_local'),
    ('9.3.10 base', 'column', 'ai_forecast_week_coverage_assessments', 'assessed_by'),
    ('9.3.10 base', 'column', 'ai_forecast_week_coverage_assessments', 'evidence_reference'),
    ('9.3.10 base', 'column', 'ai_forecast_week_coverage_assessments', 'notes'),
    ('9.3.10 base', 'column', 'ai_forecast_week_coverage_assessments', 'assessed_at'),
    ('9.3.10 base', 'constraint', 'ai_forecast_week_coverage_assessments', 'pk_ai_forecast_week_coverage_assessments'),
    ('9.3.10 base', 'constraint', 'ai_forecast_week_coverage_assessments', 'uq_ai_forecast_week_coverage_sequence'),
    ('9.3.10 base', 'constraint', 'ai_forecast_week_coverage_assessments', 'uq_ai_forecast_week_coverage_reference'),
    ('9.3.10 base', 'constraint', 'ai_forecast_week_coverage_assessments', 'ck_ai_forecast_coverage_scope'),
    ('9.3.10 base', 'constraint', 'ai_forecast_week_coverage_assessments', 'ck_ai_forecast_coverage_week_start_monday'),
    ('9.3.10 base', 'constraint', 'ai_forecast_week_coverage_assessments', 'ck_ai_forecast_coverage_status'),
    ('9.3.10 base', 'constraint', 'ai_forecast_week_coverage_assessments', 'ck_ai_forecast_coverage_basis'),
    ('9.3.10 base', 'constraint', 'ai_forecast_week_coverage_assessments', 'ck_ai_forecast_coverage_assessed_by_nonempty'),
    ('9.3.10 base', 'constraint', 'ai_forecast_week_coverage_assessments', 'ck_ai_forecast_coverage_notes_length'),
    ('9.3.10 base', 'constraint', 'ai_forecast_week_coverage_assessments', 'ck_ai_forecast_coverage_city_scope'),
    ('9.3.10 base', 'constraint', 'ai_forecast_week_coverage_assessments', 'ck_ai_forecast_coverage_reconciliation_evidence'),
    ('9.3.10 base', 'constraint', 'ai_forecast_week_coverage_assessments', 'ck_ai_forecast_coverage_status_window'),
    ('9.3.10 base', 'constraint', 'ai_forecast_week_coverage_assessments', 'ck_ai_forecast_coverage_complete_requires_verifier'),
    ('9.3.10 base', 'index', 'ai_forecast_week_coverage_assessments', 'ix_ai_forecast_coverage_latest'),
    ('9.3.10 base', 'function', 'ai_forecast_week_coverage_assessments', 'prevent_ai_forecast_week_coverage_mutation'),
    ('9.3.10 base', 'trigger', 'ai_forecast_week_coverage_assessments', 'trg_ai_forecast_week_coverage_no_update_delete'),
    ('9.3.10 base', 'trigger', 'ai_forecast_week_coverage_assessments', 'trg_ai_forecast_week_coverage_no_truncate'),

    ('9.3.11B source', 'column', 'ai_forecast_week_coverage_assessments', 'aggregation_source_version'),
    ('9.3.11B source', 'constraint', 'ai_forecast_week_coverage_assessments', 'ck_ai_forecast_coverage_source_version'),
    ('9.3.11B source', 'index', 'ai_forecast_week_coverage_assessments', 'ix_ai_forecast_coverage_source_latest'),

    ('9.3.10.3 snapshots', 'table', 'ai_blood_request_demand_snapshots', 'ai_blood_request_demand_snapshots'),
    ('9.3.10.3 snapshots', 'column', 'ai_blood_request_demand_snapshots', 'request_id'),
    ('9.3.10.3 snapshots', 'column', 'ai_blood_request_demand_snapshots', 'original_created_at'),
    ('9.3.10.3 snapshots', 'column', 'ai_blood_request_demand_snapshots', 'original_blood_group'),
    ('9.3.10.3 snapshots', 'column', 'ai_blood_request_demand_snapshots', 'original_component'),
    ('9.3.10.3 snapshots', 'column', 'ai_blood_request_demand_snapshots', 'original_units'),
    ('9.3.10.3 snapshots', 'column', 'ai_blood_request_demand_snapshots', 'original_city_key'),
    ('9.3.10.3 snapshots', 'column', 'ai_blood_request_demand_snapshots', 'snapshot_created_at'),
    ('9.3.10.3 snapshots', 'constraint', 'ai_blood_request_demand_snapshots', 'pk_ai_blood_request_demand_snapshots'),
    ('9.3.10.3 snapshots', 'constraint', 'ai_blood_request_demand_snapshots', 'fk_ai_blood_request_demand_snapshots_request'),
    ('9.3.10.3 snapshots', 'constraint', 'ai_blood_request_demand_snapshots', 'ck_ai_blood_request_demand_snapshot_units'),
    ('9.3.10.3 snapshots', 'constraint', 'ai_blood_request_demand_snapshots', 'ck_ai_blood_request_demand_snapshot_blood_group'),
    ('9.3.10.3 snapshots', 'constraint', 'ai_blood_request_demand_snapshots', 'ck_ai_blood_request_demand_snapshot_component'),
    ('9.3.10.3 snapshots', 'constraint', 'ai_blood_request_demand_snapshots', 'ck_ai_blood_request_demand_snapshot_city_key'),
    ('9.3.10.3 snapshots', 'function', 'ai_blood_request_demand_snapshots', 'prevent_ai_blood_request_demand_snapshot_mutation'),
    ('9.3.10.3 snapshots', 'trigger', 'ai_blood_request_demand_snapshots', 'trg_ai_blood_request_demand_snapshot_no_update_delete'),
    ('9.3.10.3 snapshots', 'trigger', 'ai_blood_request_demand_snapshots', 'trg_ai_blood_request_demand_snapshot_no_truncate')
),
presence AS (
    SELECT e.*,
           CASE e.kind
             WHEN 'table' THEN EXISTS (
               SELECT 1
               FROM pg_catalog.pg_class c
               JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
               WHERE n.nspname = 'public'
                 AND c.relname = e.object_name
                 AND c.relkind IN ('r', 'p')
             )
             WHEN 'column' THEN EXISTS (
               SELECT 1
               FROM pg_catalog.pg_class c
               JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
               JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid
               WHERE n.nspname = 'public'
                 AND c.relname = e.relname
                 AND a.attname = e.object_name
                 AND a.attnum > 0
                 AND NOT a.attisdropped
             )
             WHEN 'identity' THEN EXISTS (
               SELECT 1
               FROM pg_catalog.pg_depend d
               JOIN pg_catalog.pg_class s
                 ON d.classid = 'pg_catalog.pg_class'::pg_catalog.regclass
                AND d.objid = s.oid
                AND d.objsubid = 0
                AND s.relkind = 'S'
               JOIN pg_catalog.pg_class t
                 ON d.refclassid = 'pg_catalog.pg_class'::pg_catalog.regclass
                AND d.refobjid = t.oid
               JOIN pg_catalog.pg_namespace n ON n.oid = t.relnamespace
               JOIN pg_catalog.pg_attribute a
                 ON a.attrelid = t.oid
                AND a.attnum = d.refobjsubid
               WHERE d.deptype = 'i'
                 AND n.nspname = 'public'
                 AND t.relname = e.relname
                 AND a.attname = e.object_name
                 AND a.attidentity IN ('a', 'd')
             )
             WHEN 'constraint' THEN EXISTS (
               SELECT 1
               FROM pg_catalog.pg_constraint con
               JOIN pg_catalog.pg_class t ON t.oid = con.conrelid
               JOIN pg_catalog.pg_namespace n ON n.oid = t.relnamespace
               WHERE n.nspname = 'public'
                 AND t.relname = e.relname
                 AND con.conname = e.object_name
             )
             WHEN 'index' THEN EXISTS (
               SELECT 1
               FROM pg_catalog.pg_index x
               JOIN pg_catalog.pg_class t ON t.oid = x.indrelid
               JOIN pg_catalog.pg_namespace n ON n.oid = t.relnamespace
               JOIN pg_catalog.pg_class i ON i.oid = x.indexrelid
               WHERE n.nspname = 'public'
                 AND t.relname = e.relname
                 AND i.relname = e.object_name
             )
             WHEN 'function' THEN EXISTS (
               SELECT 1
               FROM pg_catalog.pg_proc p
               JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
               WHERE n.nspname = 'public'
                 AND p.proname = e.object_name
                 AND p.pronargs = 0
             )
             WHEN 'trigger' THEN EXISTS (
               SELECT 1
               FROM pg_catalog.pg_trigger tr
               JOIN pg_catalog.pg_class t ON t.oid = tr.tgrelid
               JOIN pg_catalog.pg_namespace n ON n.oid = t.relnamespace
               WHERE n.nspname = 'public'
                 AND t.relname = e.relname
                 AND tr.tgname = e.object_name
                 AND NOT tr.tgisinternal
             )
           END AS object_present
    FROM expected e
),
stage_totals AS (
    SELECT stage,
           count(*) AS expected_count,
           count(*) FILTER (WHERE object_present) AS present_count
    FROM presence
    GROUP BY stage
)
SELECT p.stage,
       CASE WHEN st.present_count = 0 THEN 'NOT APPLIED'
            WHEN st.present_count < st.expected_count THEN 'PARTIALLY APPLIED'
            ELSE 'APPLIED'
       END AS object_presence_assessment,
       st.present_count,
       st.expected_count,
       p.kind,
       p.relname,
       p.object_name,
       p.object_present
FROM presence p
JOIN stage_totals st USING (stage)
ORDER BY p.stage, p.kind, p.relname, p.object_name;

-- Successful path ends with explicit rollback.
ROLLBACK;
