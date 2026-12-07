\set ON_ERROR_STOP on
\if :{?phase_stage}
\else
\set phase_stage missing
\endif
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
SET LOCAL search_path=pg_catalog;
SELECT set_config('raktsetu.phase_stage', :'phase_stage', true);
DO $inspect$
DECLARE
    stage text := current_setting('raktsetu.phase_stage');
    db text;
    migrated boolean;
BEGIN
    db := CASE stage WHEN 'source' THEN 'raktsetu_phasee_test' WHEN 'preflight' THEN 'raktsetu_phasef_test'
          WHEN 'restore' THEN 'raktsetu_phasef_restore_verify' WHEN 'postflight' THEN 'raktsetu_phasef_test'
          WHEN 'manual' THEN 'raktsetu_phasef_manual' END;
    migrated := stage IN ('postflight','manual');
    IF current_database() IS DISTINCT FROM db OR inet_server_addr() IS DISTINCT FROM '127.0.0.1'::inet
       OR inet_server_port() IS DISTINCT FROM 5435 OR current_setting('server_version_num') <> '180006'
       OR lower(translate(current_setting('data_directory'),chr(92),'/')) IS DISTINCT FROM
          lower('C:/Users/hp world/AppData/Local/RaktSetu/PostgreSQL18Rehearsal5435/data')
       OR NOT EXISTS (SELECT FROM pg_database WHERE datname=db AND datdba='postgres'::regrole)
       OR EXISTS (SELECT FROM pg_database d CROSS JOIN LATERAL
                  aclexplode(coalesce(d.datacl,acldefault('d',d.datdba))) a
                  WHERE d.datname=db AND a.grantee<>d.datdba
                    AND (a.privilege_type<>'CONNECT' OR a.is_grantable OR a.grantor<>d.datdba
                         OR NOT ((stage IN ('source','preflight','postflight')
                             AND a.grantee IN ('raktsetu'::regrole,'raktsetu_migrator'::regrole))
                             OR (stage='manual' AND a.grantee='raktsetu'::regrole))))
       OR EXISTS (SELECT FROM pg_stat_activity WHERE datname=db AND backend_type='client backend' AND pid<>pg_backend_pid())
       OR EXISTS (SELECT FROM pg_prepared_xacts WHERE database=db)
       OR (stage='source' AND EXISTS (SELECT FROM pg_database WHERE datname IN
                  ('raktsetu_phasef_test','raktsetu_phasef_restore_verify','raktsetu_phasef_manual')))
       OR (to_regclass('public.public_blood_assistance_requests') IS NOT NULL) IS DISTINCT FROM migrated
       OR (to_regclass('public.public_blood_assistance_events') IS NOT NULL) IS DISTINCT FROM migrated
       OR (to_regclass('public.public_blood_assistance_participation') IS NOT NULL) IS DISTINCT FROM migrated THEN
        RAISE EXCEPTION 'Unexpected Phase F inspection target or state';
    END IF;
    IF NOT EXISTS (SELECT FROM pg_class WHERE oid='public.users'::regclass AND relowner='raktsetu'::regrole)
       OR NOT has_column_privilege('raktsetu','public.users','id','SELECT')
       OR NOT has_any_column_privilege('raktsetu','public.users','UPDATE')
       OR NOT has_schema_privilege('raktsetu_schema_owner','public','CREATE')
       OR NOT has_schema_privilege('raktsetu_schema_owner','public','USAGE')
       OR NOT has_schema_privilege('raktsetu','public','USAGE')
       OR (to_regprocedure('public.guard_blood_assistance_decision()') IS NOT NULL) IS DISTINCT FROM migrated THEN
        RAISE EXCEPTION 'Unexpected users ownership, account-lock privileges, schema privileges, or Phase F function';
    END IF;
    IF (SELECT count(*) FROM pg_constraint WHERE conrelid='public.blood_requests'::regclass
        AND contype='c' AND convalidated AND conenforced
        AND conname IN ('ck_blood_requests_status','ck_blood_requests_fulfilled_at')) <> 2
       OR NOT EXISTS (SELECT FROM pg_index
          WHERE indexrelid=to_regclass('public.uq_blood_bank_request_assignments_one_fulfilled_per_request')
            AND indrelid='public.blood_bank_request_assignments'::regclass
            AND indisunique AND indisvalid AND indisready AND indislive AND indpred IS NOT NULL)
       OR to_regclass('public.blood_request_release_lines') IS NULL THEN
        RAISE EXCEPTION 'Expected request assignment or fulfilment protections are missing';
    END IF;
    IF NOT pg_has_role('raktsetu_migrator','raktsetu_schema_owner','SET')
       OR pg_has_role('raktsetu_migrator','raktsetu','MEMBER') OR pg_has_role('raktsetu_migrator','raktsetu','SET')
       OR pg_has_role('raktsetu','raktsetu_schema_owner','MEMBER') OR pg_has_role('raktsetu','raktsetu_schema_owner','SET')
       OR EXISTS (SELECT FROM (VALUES ('raktsetu'),('raktsetu_migrator')) r(name)
                  WHERE has_database_privilege(name::name,db,'CONNECT') IS DISTINCT FROM
                      (stage IN ('source','preflight','postflight') OR (stage='manual' AND name='raktsetu'))
                     OR has_database_privilege(name::name,db,'CREATE,TEMPORARY,CONNECT WITH GRANT OPTION')) THEN
        RAISE EXCEPTION 'Unexpected Phase F role separation or database ACL';
    END IF;
    IF (SELECT count(*) FROM pg_constraint
        WHERE conrelid='public.donor_profiles'::regclass AND contype='c' AND convalidated AND conenforced
          AND conname IN ('ck_donor_profiles_rejection_reason','ck_donor_profiles_review_revision',
                          'ck_donor_profiles_verification_status')) <> 3
       OR NOT EXISTS (SELECT FROM pg_index WHERE indexrelid=to_regclass('public.ix_donor_profiles_verification_status_created')
                      AND indrelid='public.donor_profiles'::regclass AND indisvalid AND indisready AND indislive)
       OR (SELECT count(*) FROM pg_trigger WHERE tgrelid='public.donor_reward_events'::regclass
           AND NOT tgisinternal AND tgenabled='O'
           AND (tgname,tgtype) IN (('donor_reward_source_guard',7),('donor_reward_append_only',58))) <> 2
       OR (SELECT count(*) FROM pg_index WHERE indrelid='public.donor_reward_events'::regclass
           AND indexrelid IN (to_regclass('public.uq_donor_reward_badge'),to_regclass('public.uq_donor_reward_contact_kind'))
           AND indisunique AND indisvalid AND indisready AND indislive AND indpred IS NOT NULL) <> 2 THEN
        RAISE EXCEPTION 'Expected Phase B and C protections are missing';
    END IF;
END;
$inspect$;
\ir phase13-notification-preferences-verify.sql
\ir phase14-account-security-state-verify.sql
\ir phase14-account-lifecycle-verify.sql
SELECT d.datname,inet_server_addr(),inet_server_port(),current_setting('server_version_num'),
       current_setting('data_directory'),pg_get_userbyid(d.datdba) AS owner,d.datacl
FROM pg_database d WHERE d.datname=current_database();
SELECT count(*) FILTER (WHERE datname=current_database() AND pid<>pg_backend_pid()
                           AND backend_type='client backend') AS other_clients,
       (SELECT count(*) FROM pg_prepared_xacts WHERE database=current_database()) AS prepared_transactions
FROM pg_stat_activity;
SELECT proposed, NOT EXISTS (SELECT FROM pg_database WHERE datname=proposed) AS available
FROM (VALUES ('raktsetu_phasef_test'),('raktsetu_phasef_restore_verify'),('raktsetu_phasef_manual')) names(proposed);
SELECT table_name, has_column_privilege('raktsetu_schema_owner',table_name,'id','REFERENCES') AS owner_can_reference
FROM (VALUES ('public.users'),('public.hospital_profiles'),('public.blood_requests')) t(table_name);
SELECT has_schema_privilege('raktsetu_schema_owner','public','CREATE') AS schema_owner_create,
       has_schema_privilege('raktsetu_schema_owner','public','USAGE') AS schema_owner_usage,
       has_schema_privilege('raktsetu','public','USAGE') AS runtime_usage,
       has_column_privilege('raktsetu','public.hospital_profiles','id','SELECT')
           AND has_column_privilege('raktsetu','public.hospital_profiles','user_id','SELECT')
           AND has_column_privilege('raktsetu','public.blood_requests','id','SELECT')
           AND has_column_privilege('raktsetu','public.blood_requests','hospital_profile_id','SELECT')
           AS runtime_trigger_reads;
SELECT (SELECT count(*) FROM public.users) AS users,
       (SELECT count(*) FROM public.blood_requests) AS blood_requests,
       (SELECT count(*) FROM public.donor_contact_requests WHERE status='COMPLETED') AS completed_contacts,
       (SELECT count(*) FROM public.donor_contact_requests WHERE status='PENDING') AS pending_contacts,
       (SELECT count(*) FROM public.blood_bank_request_assignments) AS assignments,
       (SELECT count(*) FROM public.blood_request_releases) AS releases,
       (SELECT count(*) FROM public.blood_bank_inventory) AS inventory,
       (SELECT count(*) FROM public.user_notifications) AS notifications,
       (SELECT count(*) FROM public.notification_preferences) AS preferences,
       (SELECT count(*) FROM public.notification_delivery_receipts) AS receipts,
       (SELECT count(*) FROM public.donor_reward_events) AS rewards,
       (SELECT count(*) FROM public.donor_profile_donation_dates) AS donation_history,
       (SELECT count(*) FROM public.donor_profiles) AS donor_profiles,
       (SELECT count(*) FROM public.hospital_profiles) AS hospital_profiles,
       (SELECT count(*) FROM public.blood_bank_profiles) AS blood_bank_profiles,
       (SELECT count(*) FROM public.admin_audit_logs) AS admin_audit,
       (SELECT count(*) FROM public.account_security_state) AS security_states,
       (SELECT count(*) FROM public.account_deletion_requests) AS lifecycle_requests,
       (SELECT count(*) FROM public.account_lifecycle_events) AS lifecycle_events;
-- Fixture markers are aggregate signals and may also match earlier rehearsal fixtures.
SELECT (SELECT count(*) FROM public.users WHERE lower(email) LIKE '%@example.invalid') AS reserved_domain_users,
       (SELECT count(*) FROM public.hospital_profiles WHERE city LIKE 'Phase E test %') AS phase_e_hospital_city_marker;
SELECT current_setting('raktsetu.phase_stage') IN ('postflight','manual') AS verify_assistance
\gset
\if :verify_assistance
\ir phase15-public-blood-assistance-verify.sql
SELECT (SELECT count(*) FROM public.public_blood_assistance_requests) AS assistance_requests,
       (SELECT count(*) FROM public.public_blood_assistance_events) AS assistance_events,
       (SELECT count(*) FROM public.public_blood_assistance_participation) AS participation_rows,
       (SELECT count(*) FROM public.public_blood_assistance_participation WHERE participating) AS enrolled_hospitals;
\endif
COMMIT;
