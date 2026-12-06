\set ON_ERROR_STOP on
\if :{?phase_g_mode}
\else
\set phase_g_mode manual
\endif
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
SET LOCAL search_path = pg_catalog;
SELECT set_config('raktsetu.phase_g_mode', :'phase_g_mode', true);
DO $guard$
DECLARE
    mode text := current_setting('raktsetu.phase_g_mode');
    target_name text := CASE mode WHEN 'source' THEN 'raktsetu_phasef_test'
        WHEN 'target' THEN 'raktsetu_phaseg_test' WHEN 'manual' THEN 'raktsetu_phasef_manual' END;
BEGIN
    IF current_database() IS DISTINCT FROM target_name
       OR inet_server_addr() IS DISTINCT FROM '127.0.0.1'::inet
       OR inet_server_port() IS DISTINCT FROM 5435
       OR current_setting('server_version_num') <> '180006'
       OR session_user <> 'postgres'
       OR lower(translate(current_setting('data_directory'),chr(92),'/')) <>
            lower('C:/Users/hp world/AppData/Local/RaktSetu/PostgreSQL18Rehearsal5435/data')
       OR NOT EXISTS (SELECT FROM pg_database WHERE datname=current_database() AND datdba='postgres'::regrole)
       OR pg_has_role('raktsetu','raktsetu_schema_owner','MEMBER')
       OR NOT pg_has_role('raktsetu_migrator','raktsetu_schema_owner','SET')
       OR pg_has_role('raktsetu_migrator','raktsetu','MEMBER')
       OR NOT has_database_privilege('raktsetu',current_database(),'CONNECT')
       OR has_database_privilege('raktsetu',current_database(),'CREATE,TEMPORARY,CONNECT WITH GRANT OPTION')
       OR has_database_privilege('raktsetu_migrator',current_database(),'CONNECT') IS DISTINCT FROM (mode <> 'manual')
       OR has_database_privilege('raktsetu_migrator',current_database(),'CREATE,TEMPORARY,CONNECT WITH GRANT OPTION')
       OR (mode <> 'manual' AND EXISTS (SELECT FROM pg_stat_activity WHERE datname=current_database()
            AND backend_type='client backend' AND pid<>pg_backend_pid()))
       OR EXISTS (SELECT FROM pg_prepared_xacts WHERE database=current_database())
       OR NOT has_column_privilege('raktsetu_schema_owner','public.users','id','REFERENCES')
       OR NOT has_column_privilege('raktsetu_schema_owner','public.hospital_profiles','id','REFERENCES')
       OR NOT has_column_privilege('raktsetu_schema_owner','public.blood_requests','id','REFERENCES')
       OR EXISTS (SELECT FROM pg_database d CROSS JOIN LATERAL
           aclexplode(coalesce(d.datacl,acldefault('d',d.datdba))) acl
           WHERE d.datname=current_database() AND acl.grantee<>d.datdba
             AND (acl.privilege_type<>'CONNECT' OR acl.is_grantable OR acl.grantor<>d.datdba
                  OR NOT (acl.grantee='raktsetu'::regrole
                    OR (mode<>'manual' AND acl.grantee='raktsetu_migrator'::regrole)))) THEN
        RAISE EXCEPTION 'Unexpected Phase G catalog audit target or role boundary';
    END IF;
END
$guard$;
\ir phase13-notification-preferences-verify.sql
\ir phase14-account-security-state-verify.sql
\ir phase14-account-lifecycle-verify.sql
\ir phase15-public-blood-assistance-verify.sql
SELECT datname, pg_get_userbyid(datdba) AS owner, datacl FROM pg_database WHERE datname=current_database();
SELECT nspname, pg_get_userbyid(nspowner) AS owner, nspacl,
       has_schema_privilege('raktsetu','public','CREATE') AS runtime_can_create,
       has_schema_privilege('raktsetu_schema_owner','public','CREATE') AS schema_owner_can_create
FROM pg_namespace WHERE nspname='public';
SELECT c.relname, pg_get_userbyid(c.relowner) AS owner, c.relacl,
       count(*) FILTER (WHERE con.contype='f' AND con.convalidated AND con.conenforced) AS valid_foreign_keys,
       count(*) FILTER (WHERE con.contype='u' AND con.convalidated AND con.conenforced) AS valid_unique_constraints
FROM pg_class c
LEFT JOIN pg_constraint con ON con.conrelid=c.oid
WHERE c.oid IN ('public.donor_profiles'::regclass,'public.donor_reward_events'::regclass,
    'public.blood_request_releases'::regclass,'public.blood_request_release_lines'::regclass,
    'public.notification_delivery_receipts'::regclass,'public.account_lifecycle_events'::regclass,
    'public.public_blood_assistance_events'::regclass)
GROUP BY c.oid,c.relname,c.relowner,c.relacl
ORDER BY c.relname;
SELECT c.relname,t.tgname,t.tgenabled,pg_get_triggerdef(t.oid)
FROM pg_trigger t JOIN pg_class c ON c.oid=t.tgrelid
WHERE NOT t.tgisinternal
  AND c.oid IN ('public.donor_reward_events'::regclass,'public.blood_request_releases'::regclass,
      'public.blood_request_release_lines'::regclass,'public.public_blood_assistance_requests'::regclass)
ORDER BY c.relname,t.tgname;
COMMIT;
