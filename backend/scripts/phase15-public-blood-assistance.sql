\set ON_ERROR_STOP on
BEGIN;
SET LOCAL search_path = pg_catalog;
SET LOCAL lock_timeout = '5s';
SET LOCAL ROLE raktsetu_schema_owner;
DO $guard$
BEGIN
    IF current_database() <> 'raktsetu_phasef_test'
       OR inet_server_addr() IS DISTINCT FROM '127.0.0.1'::inet
       OR inet_server_port() IS DISTINCT FROM 5435
       OR current_setting('server_version_num') <> '180006'
       OR session_user <> 'raktsetu_migrator' OR current_user <> 'raktsetu_schema_owner'
       OR NOT EXISTS (SELECT FROM pg_database WHERE datname=current_database() AND datdba='postgres'::regrole)
       OR NOT EXISTS (SELECT FROM pg_class WHERE oid='public.users'::regclass AND relowner='raktsetu'::regrole)
       OR NOT pg_has_role('raktsetu_migrator','raktsetu_schema_owner','SET')
       OR pg_has_role('raktsetu_migrator','raktsetu','MEMBER') OR pg_has_role('raktsetu_migrator','raktsetu','SET')
       OR pg_has_role('raktsetu','raktsetu_schema_owner','MEMBER') OR pg_has_role('raktsetu','raktsetu_schema_owner','SET')
       OR NOT has_schema_privilege(current_user,'public','CREATE')
       OR NOT has_schema_privilege(current_user,'public','USAGE')
       OR NOT has_schema_privilege('raktsetu','public','USAGE')
       OR NOT has_column_privilege(current_user,'public.users','id','REFERENCES')
       OR NOT has_column_privilege(current_user,'public.hospital_profiles','id','REFERENCES')
       OR NOT has_column_privilege(current_user,'public.blood_requests','id','REFERENCES')
       OR NOT has_column_privilege('raktsetu','public.hospital_profiles','id','SELECT')
       OR NOT has_column_privilege('raktsetu','public.hospital_profiles','user_id','SELECT')
       OR NOT has_column_privilege('raktsetu','public.blood_requests','id','SELECT')
       OR NOT has_column_privilege('raktsetu','public.blood_requests','hospital_profile_id','SELECT')
       OR EXISTS (SELECT FROM (VALUES ('raktsetu'),('raktsetu_migrator')) r(name)
                  WHERE NOT has_database_privilege(name::name,current_database(),'CONNECT')
                     OR has_database_privilege(name::name,current_database(),'CREATE,TEMPORARY,CONNECT WITH GRANT OPTION'))
       OR EXISTS (SELECT FROM pg_database d CROSS JOIN LATERAL
                  aclexplode(coalesce(d.datacl,acldefault('d',d.datdba))) acl
                  WHERE d.datname=current_database() AND acl.grantee<>d.datdba
                    AND (acl.grantee NOT IN ('raktsetu'::regrole,'raktsetu_migrator'::regrole)
                         OR acl.privilege_type<>'CONNECT' OR acl.is_grantable OR acl.grantor<>d.datdba))
       OR EXISTS (SELECT FROM pg_stat_activity WHERE datname=current_database()
                  AND pid<>pg_backend_pid() AND (backend_type IS NULL OR backend_type='client backend'))
       OR EXISTS (SELECT FROM pg_prepared_xacts WHERE database=current_database())
       OR to_regclass('public.account_deletion_requests') IS NULL
       OR to_regclass('public.notification_preferences') IS NULL
       OR to_regclass('public.donor_reward_events') IS NULL
       OR to_regclass('public.public_blood_assistance_requests') IS NOT NULL
       OR to_regclass('public.public_blood_assistance_events') IS NOT NULL
       OR to_regprocedure('public.guard_blood_assistance_decision()') IS NOT NULL
       OR to_regclass('public.public_blood_assistance_participation') IS NOT NULL THEN
        RAISE EXCEPTION 'Unexpected Phase F target, privileges, activity or prior schema';
    END IF;
END;
$guard$;
\ir phase15-public-blood-assistance-tables.sql

\ir phase15-public-blood-assistance-guard.sql
REVOKE ALL ON public.public_blood_assistance_participation, public.public_blood_assistance_requests,
    public.public_blood_assistance_events FROM PUBLIC;
GRANT SELECT, INSERT ON public.public_blood_assistance_participation TO raktsetu;
GRANT UPDATE (participating) ON public.public_blood_assistance_participation TO raktsetu;
GRANT SELECT ON public.public_blood_assistance_requests TO raktsetu;
GRANT INSERT (id, hospital_id, city, blood_group, component, units, reported_urgency, encrypted_contact,
    submission_digest, payload_fingerprint, tracking_digest, tracking_key_version, tracking_expires_at,
    submitted_at) ON public.public_blood_assistance_requests TO raktsetu;
GRANT UPDATE (state, revision, official_request_id, decided_by, decided_at, rejection_reason)
    ON public.public_blood_assistance_requests TO raktsetu;
GRANT INSERT ON public.public_blood_assistance_events TO raktsetu;
\ir phase15-public-blood-assistance-verify.sql
COMMIT;
