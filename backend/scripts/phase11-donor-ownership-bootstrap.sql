-- Isolated Phase 11 rehearsal only. Run with psql ON_ERROR_STOP as an
-- authorized superuser after saving and verifying the target backup.
BEGIN;
SET LOCAL search_path = pg_catalog;
SET LOCAL lock_timeout = '5s';

DO $bootstrap$
DECLARE
    profile oid;
    schema_owner oid;
    app_role oid;
    foreign_keys oid[];
    indexes oid[];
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
        RAISE EXCEPTION 'Bootstrap requires an authorized superuser login without SET ROLE';
    END IF;
    IF EXISTS (SELECT FROM pg_stat_activity WHERE datname = current_database()
               AND pid <> pg_backend_pid() AND backend_type = 'client backend')
       OR EXISTS (SELECT FROM pg_prepared_xacts WHERE database = current_database()) THEN
        RAISE EXCEPTION 'Another client or prepared transaction is present on the isolated target';
    END IF;

    SELECT oid INTO schema_owner FROM pg_roles WHERE rolname = 'raktsetu_schema_owner'
        AND NOT (rolcanlogin OR rolsuper OR rolcreaterole OR rolcreatedb OR rolreplication OR rolbypassrls);
    SELECT oid INTO app_role FROM pg_roles WHERE rolname = 'raktsetu' AND rolcanlogin
        AND NOT (rolsuper OR rolcreaterole OR rolcreatedb OR rolreplication OR rolbypassrls);
    IF schema_owner IS NULL OR app_role IS NULL OR NOT EXISTS (
        SELECT FROM pg_roles WHERE rolname = 'raktsetu_migrator' AND rolcanlogin
            AND NOT (rolinherit OR rolsuper OR rolcreaterole OR rolcreatedb OR rolreplication OR rolbypassrls)
    ) THEN
        RAISE EXCEPTION 'Expected restricted schema-owner, application and migrator roles';
    END IF;
    IF NOT pg_has_role('raktsetu_migrator', schema_owner, 'SET')
       OR pg_has_role('raktsetu_migrator', app_role, 'MEMBER')
       OR pg_has_role(app_role, schema_owner, 'MEMBER')
       OR pg_has_role(app_role, 'raktsetu_migrator', 'MEMBER')
       OR pg_has_role(schema_owner, app_role, 'MEMBER') THEN
        RAISE EXCEPTION 'Unexpected role membership across application and migration roles';
    END IF;
    IF NOT has_schema_privilege(schema_owner, 'public', 'CREATE')
       OR NOT has_schema_privilege(schema_owner, 'public', 'USAGE')
       OR NOT has_schema_privilege(app_role, 'public', 'USAGE') THEN
        RAISE EXCEPTION 'Required public schema CREATE or USAGE is missing';
    END IF;

    LOCK TABLE public.donor_profiles IN ACCESS EXCLUSIVE MODE;
    profile := 'public.donor_profiles'::regclass;
    IF NOT EXISTS (
        SELECT FROM pg_class WHERE oid = profile AND relkind = 'r' AND NOT relispartition
            AND relowner = app_role AND relacl IS NULL AND NOT relrowsecurity AND NOT relforcerowsecurity
    ) OR EXISTS (SELECT FROM pg_inherits WHERE inhrelid = profile OR inhparent = profile)
      OR EXISTS (SELECT FROM pg_attribute WHERE attrelid = profile AND attacl IS NOT NULL)
      OR EXISTS (SELECT FROM pg_trigger WHERE tgrelid = profile AND NOT tgisinternal)
      OR EXISTS (SELECT FROM pg_rewrite WHERE ev_class = profile)
      OR EXISTS (SELECT FROM pg_attribute WHERE attrelid = profile AND NOT attisdropped
                 AND attname IN ('verification_status', 'rejection_reason', 'review_revision')) THEN
        RAISE EXCEPTION 'Unexpected donor table ownership, ACL, relation features or migration state';
    END IF;
    IF to_regclass('public.user_notifications') IS NULL OR to_regclass('public.admin_audit_logs') IS NULL THEN
        RAISE EXCEPTION 'Missing Phase 7 notification or Phase 8 audit table';
    END IF;

    SELECT array_agg(oid ORDER BY oid) INTO foreign_keys FROM pg_constraint
        WHERE contype = 'f' AND (conrelid = profile OR confrelid = profile);
    IF cardinality(coalesce(foreign_keys, ARRAY[]::oid[])) <> 3 OR EXISTS (
        SELECT FROM (VALUES
          ('public.donor_contact_requests'::regclass, 'donor_profile_id', profile, 'id', 'r'),
          ('public.donor_profile_donation_dates'::regclass, 'donor_profile_id', profile, 'id', 'c'),
          (profile, 'user_id', 'public.users'::regclass, 'id', 'c')
        ) AS expected(child, child_col, parent, parent_col, delete_action)
        WHERE NOT EXISTS (
            SELECT FROM pg_constraint fk
            JOIN pg_attribute src ON src.attrelid = fk.conrelid AND src.attname = expected.child_col
            JOIN pg_attribute dst ON dst.attrelid = fk.confrelid AND dst.attname = expected.parent_col
            JOIN pg_index backing ON backing.indexrelid = fk.conindid AND backing.indrelid = fk.confrelid
            WHERE fk.oid = ANY(foreign_keys) AND fk.conrelid = expected.child AND fk.confrelid = expected.parent
                AND fk.conkey = ARRAY[src.attnum] AND fk.confkey = ARRAY[dst.attnum]
                AND fk.confdeltype::text = expected.delete_action AND fk.convalidated AND fk.conenforced
                AND backing.indisunique AND backing.indisvalid AND backing.indisready AND backing.indislive
        )
    ) THEN
        RAISE EXCEPTION 'Unexpected donor foreign key definitions';
    END IF;
    SELECT array_agg(indexrelid ORDER BY indexrelid) INTO indexes FROM pg_index WHERE indrelid = profile;
    IF indexes IS NULL OR NOT EXISTS (SELECT FROM pg_index WHERE indrelid = profile AND indisprimary)
       OR EXISTS (SELECT FROM pg_index i JOIN pg_class c ON c.oid = i.indexrelid
                  WHERE i.indrelid = profile AND
                    (NOT i.indisvalid OR NOT i.indisready OR NOT i.indislive OR c.relowner <> app_role)) THEN
        RAISE EXCEPTION 'Unexpected donor index state or ownership';
    END IF;
    IF EXISTS (
        SELECT FROM pg_depend d JOIN pg_class s ON s.oid = d.objid AND s.relkind = 'S'
        WHERE d.classid = 'pg_class'::regclass AND d.refclassid = 'pg_class'::regclass AND d.refobjid = profile
    ) OR EXISTS (
        SELECT FROM pg_attrdef a JOIN pg_depend d ON d.objid = a.oid AND d.classid = 'pg_attrdef'::regclass
        JOIN pg_class s ON s.oid = d.refobjid AND s.relkind = 'S'
        WHERE a.adrelid = profile AND d.refclassid = 'pg_class'::regclass
    ) OR EXISTS (
        SELECT FROM pg_attribute WHERE attrelid = profile AND attidentity <> ''
    ) THEN
        RAISE EXCEPTION 'Unexpected sequence dependency; review sequence ownership and access first';
    END IF;
    IF NOT (has_table_privilege(app_role, 'public.users', 'SELECT')
            AND has_table_privilege(app_role, 'public.donor_contact_requests', 'SELECT')
            AND has_table_privilege(app_role, 'public.donor_contact_requests', 'INSERT')
            AND has_table_privilege(app_role, 'public.donor_contact_requests', 'UPDATE')
            AND has_table_privilege(app_role, 'public.donor_profile_donation_dates', 'SELECT')
            AND has_table_privilege(app_role, 'public.donor_profile_donation_dates', 'INSERT')
            AND has_table_privilege(app_role, 'public.donor_profile_donation_dates', 'DELETE')) THEN
        RAISE EXCEPTION 'Existing application access to donor workflow dependency tables is incomplete';
    END IF;

    ALTER TABLE public.donor_profiles OWNER TO raktsetu_schema_owner;
    GRANT SELECT, INSERT, UPDATE ON TABLE public.donor_profiles TO raktsetu;

    IF (SELECT relowner FROM pg_class WHERE oid = profile) <> schema_owner
       OR indexes IS DISTINCT FROM (SELECT array_agg(indexrelid ORDER BY indexrelid)
                                    FROM pg_index WHERE indrelid = profile)
       OR EXISTS (SELECT FROM pg_class WHERE oid = ANY(indexes) AND relowner <> schema_owner)
       OR foreign_keys IS DISTINCT FROM (SELECT array_agg(oid ORDER BY oid) FROM pg_constraint
            WHERE contype = 'f' AND convalidated AND conenforced AND (conrelid = profile OR confrelid = profile)) THEN
        RAISE EXCEPTION 'Ownership transfer did not preserve the expected indexes and foreign keys';
    END IF;
    IF EXISTS (
        SELECT FROM unnest(ARRAY['SELECT', 'INSERT', 'UPDATE']) AS p(privilege)
        WHERE NOT has_table_privilege(app_role, profile, p.privilege)
            OR has_table_privilege(app_role, profile, p.privilege || ' WITH GRANT OPTION')
    ) OR EXISTS (
        SELECT FROM unnest(ARRAY['DELETE', 'TRUNCATE', 'REFERENCES', 'TRIGGER', 'MAINTAIN']) AS p(privilege)
        WHERE has_table_privilege(app_role, profile, p.privilege)
    ) OR has_any_column_privilege(app_role, profile, 'REFERENCES') THEN
        RAISE EXCEPTION 'Application role does not have the reviewed donor-profile privilege set';
    END IF;
    PERFORM pg_stat_clear_snapshot();
    IF EXISTS (SELECT FROM pg_stat_activity WHERE datname = current_database()
               AND pid <> pg_backend_pid() AND backend_type = 'client backend') THEN
        RAISE EXCEPTION 'Another client connected during the bootstrap';
    END IF;
END
$bootstrap$;

COMMIT;
