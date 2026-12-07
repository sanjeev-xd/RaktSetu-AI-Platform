\set ON_ERROR_STOP on
\if :{?phase_stage}
\else
\set phase_stage missing
\endif
BEGIN READ ONLY;
SET LOCAL search_path = pg_catalog;
SELECT set_config('raktsetu.phase_stage', :'phase_stage', true);
DO $inspect$
DECLARE
    stage text := current_setting('raktsetu.phase_stage');
    expected_database text;
BEGIN
    expected_database := CASE stage
        WHEN 'source' THEN 'raktsetu_phased_test'
        WHEN 'preflight' THEN 'raktsetu_phasee_test'
        WHEN 'postflight' THEN 'raktsetu_phasee_test'
        WHEN 'restore' THEN 'raktsetu_phasee_restore_verify'
        WHEN 'manual' THEN 'raktsetu_phasee_manual'
    END;
    IF current_database() IS DISTINCT FROM expected_database
        OR inet_server_addr() IS DISTINCT FROM '127.0.0.1'::inet
        OR inet_server_port() IS DISTINCT FROM 5435
        OR current_setting('server_version_num')::integer <> 180006
        OR lower(translate(current_setting('data_directory'), chr(92), '/')) IS DISTINCT FROM
           lower('C:/Users/hp world/AppData/Local/RaktSetu/PostgreSQL18Rehearsal5435/data') THEN
        RAISE EXCEPTION 'Unexpected Phase E inspection endpoint';
    END IF;
    IF NOT EXISTS (SELECT FROM pg_attribute WHERE attrelid = 'public.donor_profiles'::regclass
                   AND attname = 'review_revision' AND atttypid = 'bigint'::regtype AND attnotnull AND NOT attisdropped)
       OR (SELECT count(*) FROM pg_constraint WHERE conrelid = 'public.donor_profiles'::regclass
            AND conname IN ('ck_donor_profiles_review_revision','ck_donor_profiles_verification_status',
                            'ck_donor_profiles_rejection_reason') AND convalidated AND conenforced) <> 3
       OR (SELECT count(*) FROM pg_trigger WHERE tgrelid = 'public.donor_reward_events'::regclass
            AND tgname IN ('donor_reward_source_guard','donor_reward_append_only')
            AND tgenabled = 'O' AND NOT tgisinternal) <> 2 THEN
        RAISE EXCEPTION 'Expected Phase B or C protections are missing';
    END IF;
    IF NOT EXISTS (SELECT FROM pg_database
                   WHERE datname = current_database() AND datdba = 'postgres'::regrole)
        OR NOT EXISTS (SELECT FROM pg_class
                       WHERE oid = 'public.users'::regclass AND relowner = 'raktsetu'::regrole)
        OR NOT pg_has_role('raktsetu_migrator', 'raktsetu_schema_owner', 'SET')
        OR pg_has_role('raktsetu_migrator', 'raktsetu', 'MEMBER')
        OR pg_has_role('raktsetu_migrator', 'raktsetu', 'SET')
        OR pg_has_role('raktsetu', 'raktsetu_schema_owner', 'MEMBER')
        OR pg_has_role('raktsetu', 'raktsetu_schema_owner', 'SET')
        OR NOT has_column_privilege('raktsetu_schema_owner', 'public.users', 'id', 'REFERENCES')
        OR NOT has_schema_privilege('raktsetu_schema_owner', 'public', 'CREATE')
        OR NOT has_schema_privilege('raktsetu_schema_owner', 'public', 'USAGE')
        OR NOT has_schema_privilege('raktsetu', 'public', 'USAGE')
        OR NOT has_column_privilege('raktsetu', 'public.users', 'id', 'SELECT')
        OR NOT has_any_column_privilege('raktsetu', 'public.users', 'UPDATE') THEN
        RAISE EXCEPTION 'Unexpected Phase E owner or privileges';
    END IF;
    IF EXISTS (SELECT FROM pg_database d
        CROSS JOIN LATERAL aclexplode(coalesce(d.datacl, acldefault('d', d.datdba))) acl
        WHERE d.datname = current_database() AND acl.grantee = 0) THEN
        RAISE EXCEPTION 'Unexpected PUBLIC database privileges';
    END IF;
    IF stage = 'source' AND EXISTS (SELECT FROM pg_database WHERE datname IN
          ('raktsetu_phasee_test','raktsetu_phasee_restore_verify','raktsetu_phasee_manual')) THEN
        RAISE EXCEPTION 'A proposed Phase E target already exists';
    END IF;
    IF EXISTS (
        SELECT FROM (VALUES ('raktsetu'), ('raktsetu_migrator')) AS r(role_name)
        WHERE has_database_privilege(role_name::name, current_database(), 'CONNECT') IS DISTINCT FROM
            (stage IN ('source','preflight','postflight') OR (stage = 'manual' AND role_name = 'raktsetu'))
           OR has_database_privilege(role_name::name, current_database(), 'CREATE,TEMPORARY,CONNECT WITH GRANT OPTION')
    ) THEN
        RAISE EXCEPTION 'Unexpected Phase E database privileges';
    END IF;
    IF EXISTS (SELECT FROM pg_stat_activity WHERE datname = current_database()
               AND backend_type = 'client backend' AND pid <> pg_backend_pid())
        OR EXISTS (SELECT FROM pg_prepared_xacts WHERE database = current_database())
        OR (to_regclass('public.account_security_state') IS NOT NULL) IS DISTINCT FROM (stage IN ('postflight','manual'))
        OR (to_regclass('public.account_deletion_requests') IS NOT NULL) IS DISTINCT FROM (stage IN ('postflight','manual'))
        OR (to_regclass('public.account_lifecycle_events') IS NOT NULL) IS DISTINCT FROM (stage IN ('postflight','manual'))
        OR to_regclass('public.donor_profiles') IS NULL
        OR to_regclass('public.donor_reward_events') IS NULL
        OR to_regclass('public.notification_preferences') IS NULL
        OR to_regclass('public.notification_delivery_receipts') IS NULL THEN
        RAISE EXCEPTION 'Unexpected Phase E pre-migration activity or schema';
    END IF;
END;
$inspect$;
\ir phase13-notification-preferences-verify.sql
SELECT current_database() AS database, inet_server_addr() AS address, inet_server_port() AS port,
       current_setting('server_version') AS version, current_setting('data_directory') AS data_directory,
       pg_get_userbyid(datdba) AS owner, datacl
FROM pg_database WHERE datname = current_database();
SELECT pg_get_userbyid(relowner) AS users_owner,
       has_column_privilege('raktsetu_schema_owner', oid, 'id', 'REFERENCES') AS schema_owner_can_reference_users,
       has_any_column_privilege('raktsetu', oid, 'UPDATE') AS runtime_can_lock_users
FROM pg_class WHERE oid = 'public.users'::regclass;
SELECT role, has_database_privilege(role::name, current_database(), 'CONNECT') AS connect,
       has_database_privilege(role::name, current_database(), 'CREATE') AS db_create,
       has_database_privilege(role::name, current_database(), 'TEMPORARY') AS db_temporary,
       has_database_privilege(role::name, current_database(), 'CONNECT WITH GRANT OPTION') AS grant_connect
FROM (VALUES ('raktsetu'), ('raktsetu_migrator')) r(role);
SELECT pg_has_role('raktsetu_migrator','raktsetu_schema_owner','SET') AS migrator_can_assume_schema_owner,
       pg_has_role('raktsetu_migrator','raktsetu','SET') AS migrator_can_assume_runtime,
       pg_has_role('raktsetu','raktsetu_schema_owner','SET') AS runtime_can_assume_schema_owner,
       has_schema_privilege('raktsetu_schema_owner','public','CREATE') AS schema_owner_can_create,
       has_schema_privilege('raktsetu_schema_owner','public','USAGE') AS schema_owner_has_usage,
       has_schema_privilege('raktsetu','public','USAGE') AS runtime_has_schema_usage,
       (SELECT count(*) FROM pg_stat_activity WHERE datname = current_database()
        AND backend_type = 'client backend' AND pid <> pg_backend_pid()) AS other_clients,
       (SELECT count(*) FROM pg_prepared_xacts WHERE database = current_database()) AS prepared_transactions;
SELECT datname AS existing_phase_e_target FROM pg_database
WHERE datname IN ('raktsetu_phasee_test','raktsetu_phasee_restore_verify','raktsetu_phasee_manual')
ORDER BY datname;
SELECT current_setting('raktsetu.phase_stage') IN ('postflight','manual') AS phase_objects
\gset
\if :phase_objects
\ir phase14-account-security-state-verify.sql
\ir phase14-account-lifecycle-verify.sql
SELECT (SELECT count(*) FROM public.account_security_state) AS security_states,
       (SELECT count(*) FROM public.account_deletion_requests) AS deletion_requests,
       (SELECT count(*) FROM public.account_lifecycle_events) AS lifecycle_events;
\endif
SELECT (SELECT count(*) FROM public.users) AS users,
       (SELECT count(*) FROM public.blood_requests) AS blood_requests,
       (SELECT count(*) FROM public.user_notifications) AS notifications,
       (SELECT count(*) FROM public.donor_reward_events) AS rewards,
       (SELECT count(*) FROM public.donor_profile_donation_dates) AS donation_history,
       (SELECT count(*) FROM public.blood_bank_request_assignments) AS bank_assignments,
       (SELECT count(*) FROM public.blood_request_releases) AS releases,
       (SELECT count(*) FROM public.donor_profiles) AS donor_profiles,
       (SELECT count(*) FROM public.hospital_profiles) AS hospital_profiles,
       (SELECT count(*) FROM public.blood_bank_profiles) AS blood_bank_profiles,
       (SELECT count(*) FROM public.blood_bank_inventory) AS inventory_batches,
       (SELECT count(*) FROM public.admin_audit_logs) AS admin_audit_records,
       (SELECT count(*) FROM public.notification_preferences) AS preferences,
       (SELECT count(*) FROM public.notification_delivery_receipts) AS receipts;
SELECT status, count(*) FROM public.donor_contact_requests GROUP BY status ORDER BY status;
COMMIT;
