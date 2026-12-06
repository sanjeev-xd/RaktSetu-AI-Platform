\set ON_ERROR_STOP on
\if :{?phase_stage}
\else
\set phase_stage missing
\endif
BEGIN READ ONLY;
SET LOCAL search_path = pg_catalog;
SELECT set_config('raktsetu.phase_stage', :'phase_stage', true);
DO $guard$
DECLARE
    stage text := current_setting('raktsetu.phase_stage');
    expected_database text;
    prefs_present boolean := to_regclass('public.notification_preferences') IS NOT NULL;
    receipts_present boolean := to_regclass('public.notification_delivery_receipts') IS NOT NULL;
BEGIN
    expected_database := CASE stage
            WHEN 'source' THEN 'raktsetu_phasec_test'
            WHEN 'source_resume' THEN 'raktsetu_phasec_test'
            WHEN 'clone_pre_acl' THEN 'raktsetu_phased_test'
            WHEN 'preflight' THEN 'raktsetu_phased_test'
            WHEN 'postflight' THEN 'raktsetu_phased_test'
            WHEN 'restore' THEN 'raktsetu_phased_restore_verify'
            WHEN 'manual' THEN 'raktsetu_phased_manual'
        END;
    IF current_database() IS DISTINCT FROM expected_database
        OR inet_server_addr() IS DISTINCT FROM '127.0.0.1'::inet
        OR inet_server_port() IS DISTINCT FROM 5435
        OR current_setting('server_version_num')::int <> 180006 THEN
        RAISE EXCEPTION 'Unexpected Phase D inspection endpoint';
    END IF;
    IF NOT EXISTS (SELECT FROM pg_database WHERE datname = current_database() AND datdba = 'postgres'::regrole::oid)
       OR pg_has_role('raktsetu','raktsetu_schema_owner','MEMBER')
       OR pg_has_role('raktsetu','raktsetu_schema_owner','SET')
       OR NOT pg_has_role('raktsetu_migrator','raktsetu_schema_owner','SET')
       OR NOT has_column_privilege('raktsetu_schema_owner','public.users','id','REFERENCES')
       OR NOT has_schema_privilege('raktsetu_schema_owner','public','CREATE')
       OR NOT has_schema_privilege('raktsetu_schema_owner','public','USAGE') THEN
        RAISE EXCEPTION 'Unexpected owner, role membership or schema privileges';
    END IF;
    IF EXISTS (SELECT FROM pg_stat_activity WHERE datname = current_database()
               AND backend_type = 'client backend' AND pid <> pg_backend_pid())
       OR EXISTS (SELECT FROM pg_prepared_xacts WHERE database = current_database()) THEN
        RAISE EXCEPTION 'Inspection requires an idle database';
    END IF;
    IF stage = 'source' AND EXISTS (SELECT FROM pg_database WHERE datname IN
            ('raktsetu_phased_test','raktsetu_phased_manual','raktsetu_phased_restore_verify')) THEN
        RAISE EXCEPTION 'A proposed Phase D database already exists';
    END IF;
    IF stage = 'source_resume' AND (
        NOT EXISTS (SELECT FROM pg_database WHERE datname = 'raktsetu_phased_test'
                    AND datdba = 'postgres'::regrole::oid AND datallowconn AND datacl IS NULL)
        OR EXISTS (SELECT FROM pg_database WHERE datname IN
                   ('raktsetu_phased_manual','raktsetu_phased_restore_verify'))
        OR EXISTS (SELECT FROM pg_stat_activity WHERE datname = 'raktsetu_phased_test'
                   AND backend_type = 'client backend')
        OR EXISTS (SELECT FROM pg_prepared_xacts WHERE database = 'raktsetu_phased_test')
    ) THEN
        RAISE EXCEPTION 'Resume requires an idle postgres-owned automated clone with untouched ACL and unused manual and restore names';
    END IF;
    IF stage = 'clone_pre_acl' AND NOT EXISTS (
        SELECT FROM pg_database WHERE datname = current_database() AND datallowconn AND datacl IS NULL
    ) THEN
        RAISE EXCEPTION 'Automated clone must allow connections and have its default database ACL before ACL setup';
    END IF;
    IF stage NOT IN ('source','source_resume','clone_pre_acl') AND EXISTS (
        SELECT FROM (VALUES ('raktsetu'), ('raktsetu_migrator')) r(role_name)
        WHERE has_database_privilege(r.role_name::name, current_database(), 'CONNECT')
            IS DISTINCT FROM (stage IN ('preflight','postflight') OR (stage = 'manual' AND r.role_name = 'raktsetu'))
           OR has_database_privilege(r.role_name::name, current_database(), 'CREATE')
           OR has_database_privilege(r.role_name::name, current_database(), 'CONNECT WITH GRANT OPTION')
           OR has_database_privilege(r.role_name::name, current_database(), 'TEMPORARY')
    ) THEN
        RAISE EXCEPTION 'Unexpected stage-specific effective database privileges';
    END IF;
    IF prefs_present IS DISTINCT FROM (stage IN ('postflight','manual'))
       OR receipts_present IS DISTINCT FROM (stage IN ('postflight','manual')) THEN
        RAISE EXCEPTION 'Unexpected Phase D schema for inspection stage %', stage;
    END IF;
END
$guard$;
SELECT current_setting('raktsetu.phase_stage') IN ('postflight','manual') AS verify_schema
\gset
\if :verify_schema
SET LOCAL search_path = pg_catalog;
\ir phase13-notification-preferences-verify.sql
\endif
SELECT current_database(), inet_server_addr(), inet_server_port(), current_setting('server_version_num'),
       pg_get_userbyid(datdba) AS database_owner, datacl
FROM pg_database WHERE datname = current_database();
SELECT role_name, privilege, has_database_privilege(role_name::name, current_database(), privilege) AS effective
FROM (VALUES ('raktsetu'), ('raktsetu_migrator')) r(role_name)
CROSS JOIN (VALUES ('CONNECT'), ('CREATE'), ('TEMPORARY')) p(privilege);
SELECT datname FROM pg_database WHERE datname IN ('raktsetu_phased_test','raktsetu_phased_manual','raktsetu_phased_restore_verify');
SELECT count(*) AS other_clients FROM pg_stat_activity
WHERE datname = current_database() AND backend_type = 'client backend' AND pid <> pg_backend_pid();
SELECT count(*) AS prepared FROM pg_prepared_xacts WHERE database = current_database();
SELECT pg_has_role('raktsetu_migrator','raktsetu_schema_owner','SET') AS migrator_can_set_owner,
       has_column_privilege('raktsetu_schema_owner','public.users','id','REFERENCES') AS can_reference_users,
       has_schema_privilege('raktsetu_schema_owner','public','CREATE') AS schema_create,
       has_schema_privilege('raktsetu','public','USAGE') AS app_schema_usage,
       has_any_column_privilege('raktsetu','public.users','UPDATE') AS app_can_lock_users;
SELECT c.relname, pg_get_userbyid(c.relowner) AS owner, c.relacl
FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname = 'public' AND c.relname IN ('users','user_notifications','donor_reward_events',
    'notification_preferences','notification_delivery_receipts');
SELECT conname, convalidated, conenforced, pg_get_constraintdef(oid)
FROM pg_constraint WHERE conrelid IN (to_regclass('public.notification_preferences'),
    to_regclass('public.notification_delivery_receipts'));
SELECT attname, attacl FROM pg_attribute WHERE attrelid = to_regclass('public.notification_preferences')
    AND attnum > 0 AND NOT attisdropped;
SELECT count(*) AS existing_notices FROM public.user_notifications;
SELECT count(*) AS existing_rewards FROM public.donor_reward_events;
SELECT count(*) AS users FROM public.users;
SELECT status, count(*) FROM public.donor_contact_requests GROUP BY status ORDER BY status;
SELECT count(*) AS donation_history FROM public.donor_profile_donation_dates;
SELECT 'SELECT count(*) AS preferences FROM public.notification_preferences'
WHERE to_regclass('public.notification_preferences') IS NOT NULL
\gexec
SELECT 'SELECT count(*) AS receipts FROM public.notification_delivery_receipts'
WHERE to_regclass('public.notification_delivery_receipts') IS NOT NULL
\gexec
COMMIT;
