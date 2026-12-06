-- Read-only inspection for the isolated source or the newly approved clone.
BEGIN READ ONLY;
SET LOCAL search_path = pg_catalog;
DO $guard$
BEGIN
    IF current_database() NOT IN ('raktsetu_pg_test', 'raktsetu_phasec_test')
       OR inet_server_addr() IS DISTINCT FROM '127.0.0.1'::inet
       OR inet_server_port() IS DISTINCT FROM 5435
       OR current_setting('server_version_num')::integer <> 180006 THEN
        RAISE EXCEPTION 'Unexpected Phase C ACL inspection target';
    END IF;
END
$guard$;

SELECT current_database(), pg_get_userbyid(datdba) AS database_owner, datacl
FROM pg_database WHERE datname = current_database();
SELECT role_name, privilege, has_database_privilege(role_name, current_database(), privilege) AS effective
FROM (VALUES ('raktsetu'), ('raktsetu_migrator'), ('raktsetu_schema_owner')) r(role_name)
CROSS JOIN (VALUES ('CONNECT'), ('CREATE'), ('TEMP')) p(privilege);
SELECT pg_has_role('raktsetu_migrator', 'raktsetu_schema_owner', 'SET') AS migrator_can_set_owner,
       pg_has_role('raktsetu_migrator', 'raktsetu', 'SET') AS migrator_can_set_application,
       pg_has_role('raktsetu', 'raktsetu_schema_owner', 'MEMBER') AS application_is_schema_owner_member;
SELECT pg_get_userbyid(nspowner) AS public_schema_owner, nspacl,
       has_schema_privilege('raktsetu', 'public', 'USAGE') AS app_usage,
       has_schema_privilege('raktsetu', 'public', 'CREATE') AS app_create,
       has_schema_privilege('raktsetu_schema_owner', 'public', 'USAGE') AS migration_usage,
       has_schema_privilege('raktsetu_schema_owner', 'public', 'CREATE') AS migration_create
FROM pg_namespace WHERE nspname = 'public';
SELECT relation, pg_get_userbyid(c.relowner) AS table_owner,
       has_column_privilege('raktsetu_schema_owner', relation, 'id', 'REFERENCES') AS references_id
FROM (VALUES ('public.donor_profiles'), ('public.donor_contact_requests'), ('public.users')) x(relation)
JOIN pg_class c ON c.oid = to_regclass(relation);
SELECT relation, column_name, has_column_privilege('raktsetu', relation, column_name, 'SELECT') AS trigger_read
FROM (VALUES
    ('public.donor_contact_requests', 'id'), ('public.donor_contact_requests', 'status'),
    ('public.donor_contact_requests', 'completed_at'), ('public.donor_contact_requests', 'blood_request_id'),
    ('public.donor_contact_requests', 'donor_profile_id'), ('public.blood_requests', 'id'),
    ('public.blood_requests', 'status'), ('public.blood_requests', 'hospital_profile_id'),
    ('public.hospital_profiles', 'id'), ('public.hospital_profiles', 'user_id'),
    ('public.hospital_profiles', 'verified'), ('public.donor_profiles', 'id'),
    ('public.donor_profiles', 'verification_status'),
    ('public.donor_profile_donation_dates', 'donor_profile_id'),
    ('public.donor_profile_donation_dates', 'donation_date')
) x(relation, column_name) ORDER BY relation, column_name;
SELECT has_any_column_privilege('raktsetu', 'public.donor_profiles', 'UPDATE') AS app_can_lock_donor_row;
SELECT conname, convalidated, conenforced, pg_get_constraintdef(oid) AS definition
FROM pg_constraint WHERE conrelid = to_regclass('public.donor_reward_events') ORDER BY conname;
SELECT indexrelid::regclass AS index_name, indisunique, indisvalid, indisready, indislive,
       pg_get_expr(indpred, indrelid) AS predicate
FROM pg_index WHERE indrelid = to_regclass('public.donor_reward_events') ORDER BY index_name;
SELECT tgname, tgenabled, pg_get_triggerdef(oid) AS definition
FROM pg_trigger WHERE tgrelid = to_regclass('public.donor_reward_events') AND NOT tgisinternal
ORDER BY tgname;
SELECT pg_get_userbyid(proowner) AS function_owner, prosecdef, provolatile, proconfig, proacl
FROM pg_proc WHERE oid = to_regprocedure('public.guard_donor_reward_event()');
SELECT relacl FROM pg_class WHERE oid = to_regclass('public.donor_reward_events');
SELECT attname, attacl FROM pg_attribute
WHERE attrelid = to_regclass('public.donor_reward_events') AND attnum > 0 AND NOT attisdropped
ORDER BY attnum;
COMMIT;
