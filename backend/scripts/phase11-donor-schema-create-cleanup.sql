-- Run only after the operator confirms the existing CREATE ACL is temporary,
-- approved for removal, and no pending migration or job still needs it.
BEGIN;
SET LOCAL search_path = pg_catalog;
SET LOCAL lock_timeout = '5s';

DO $cleanup$
DECLARE
    schema_owner oid := 'raktsetu_schema_owner'::regrole;
    public_owner oid;
BEGIN
    IF current_database() <> 'raktsetu_pg_test'
       OR inet_server_addr() IS DISTINCT FROM '127.0.0.1'::inet
       OR inet_server_port() IS DISTINCT FROM 5435
       OR current_setting('server_version_num')::integer <> 180006 THEN
        RAISE EXCEPTION 'Expected isolated raktsetu_pg_test on 127.0.0.1:5435, PostgreSQL 18.6';
    END IF;
    IF current_user <> session_user OR NOT EXISTS (
        SELECT FROM pg_roles WHERE rolname = current_user AND rolsuper
    ) THEN
        RAISE EXCEPTION 'Cleanup requires an authorized superuser login without SET ROLE';
    END IF;
    IF EXISTS (SELECT FROM pg_stat_activity WHERE datname = current_database()
               AND pid <> pg_backend_pid() AND backend_type = 'client backend')
       OR EXISTS (SELECT FROM pg_prepared_xacts WHERE database = current_database()) THEN
        RAISE EXCEPTION 'Another client or prepared transaction is present on the isolated target';
    END IF;
    LOCK TABLE public.donor_profiles IN ACCESS SHARE MODE;
    IF NOT EXISTS (
        SELECT FROM pg_class WHERE oid = 'public.donor_profiles'::regclass AND relowner = schema_owner
    ) OR EXISTS (
        SELECT FROM unnest(ARRAY['ck_donor_profiles_verification_status', 'ck_donor_profiles_rejection_reason',
                                'ck_donor_profiles_review_revision']) AS e(constraint_name)
        WHERE NOT EXISTS (
            SELECT FROM pg_constraint WHERE conrelid = 'public.donor_profiles'::regclass
                AND conname = e.constraint_name AND contype = 'c' AND convalidated AND conenforced
        )
    ) OR NOT EXISTS (
        SELECT FROM pg_index i JOIN pg_class c ON c.oid = i.indexrelid
        WHERE i.indrelid = 'public.donor_profiles'::regclass
            AND i.indexrelid = to_regclass('public.ix_donor_profiles_verification_status_created')
            AND i.indisvalid AND i.indisready AND i.indislive AND c.relowner = schema_owner
    ) THEN
        RAISE EXCEPTION 'Phase 11 owner, constraints or queue index have not been verified';
    END IF;
    SELECT nspowner INTO STRICT public_owner FROM pg_namespace WHERE nspname = 'public';
    IF public_owner = schema_owner OR NOT EXISTS (
        SELECT FROM pg_namespace n CROSS JOIN LATERAL aclexplode(n.nspacl) acl
        WHERE n.nspname = 'public' AND acl.grantor = public_owner AND acl.grantee = schema_owner
            AND acl.privilege_type = 'CREATE' AND NOT acl.is_grantable
    ) OR EXISTS (
        SELECT FROM pg_namespace n CROSS JOIN LATERAL aclexplode(n.nspacl) acl
        WHERE n.nspname = 'public' AND acl.privilege_type = 'CREATE'
            AND (acl.grantor = schema_owner OR (acl.grantee = schema_owner AND
                (acl.grantor <> public_owner OR acl.is_grantable)))
    ) THEN
        RAISE EXCEPTION 'CREATE does not match the reviewed direct non-grantable ACL or has downstream grants';
    END IF;

    REVOKE CREATE ON SCHEMA public FROM raktsetu_schema_owner RESTRICT;

    IF has_schema_privilege(schema_owner, 'public', 'CREATE')
       OR NOT has_schema_privilege(schema_owner, 'public', 'USAGE')
       OR NOT has_schema_privilege('raktsetu', 'public', 'USAGE')
       OR NOT has_table_privilege('raktsetu', 'public.donor_profiles', 'SELECT')
       OR NOT has_table_privilege('raktsetu', 'public.donor_profiles', 'INSERT')
       OR NOT has_table_privilege('raktsetu', 'public.donor_profiles', 'UPDATE') THEN
        RAISE EXCEPTION 'Cleanup left effective CREATE or failed to preserve required application access';
    END IF;
END
$cleanup$;

COMMIT;
