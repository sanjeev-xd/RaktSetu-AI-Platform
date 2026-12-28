-- Appended before commit by migrate.py. PostgreSQL 18 catalogs.
DO $verify$
DECLARE
    app constant text := 'raktsetu_persistent_app';
    t record;
BEGIN
    IF (SELECT count(*) FROM raktsetu_meta.migrations) <> 2
       OR (SELECT count(*) FROM pg_tables WHERE schemaname='public') <> 31
       OR EXISTS (SELECT FROM pg_tables WHERE schemaname='public' AND tableowner <> current_user)
       OR EXISTS (SELECT FROM pg_constraint WHERE connamespace='public'::regnamespace
                  AND (NOT convalidated OR NOT conenforced))
       OR (SELECT count(*) FROM pg_constraint WHERE connamespace='public'::regnamespace AND contype='p') <> 30
       OR (SELECT count(*) FROM pg_constraint WHERE connamespace='public'::regnamespace AND contype='f') <> 31
       OR (SELECT count(*) FROM pg_constraint WHERE connamespace='public'::regnamespace AND contype='u') <> 25
       OR (SELECT count(*) FROM pg_constraint WHERE connamespace='public'::regnamespace AND contype='c') <> 43
       OR (SELECT count(*) FROM pg_index i JOIN pg_class c ON c.oid=i.indrelid
           WHERE c.relnamespace='public'::regnamespace AND i.indisvalid AND i.indisready) <> 78
       OR (SELECT count(*) FROM pg_trigger WHERE NOT tgisinternal AND tgenabled IN ('O','A')
           AND ((tgrelid='public.donor_reward_events'::regclass
                 AND tgname IN ('donor_reward_append_only','donor_reward_source_guard')
                 AND tgfoid='public.guard_donor_reward_event()'::regprocedure)
             OR (tgrelid='public.public_blood_assistance_requests'::regclass
                 AND tgname='assistance_decision_guard'
                 AND tgfoid='public.guard_blood_assistance_decision()'::regprocedure))) <> 3
    THEN RAISE EXCEPTION 'Schema or history mismatch'; END IF;

    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname=app AND rolcanlogin
                   AND NOT (rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls))
       OR EXISTS (SELECT FROM pg_auth_members WHERE member=app::regrole)
       OR has_database_privilege(app,current_database(),'CREATE,TEMPORARY')
       OR NOT has_database_privilege(app,current_database(),'CONNECT')
       OR has_schema_privilege(app,'public','CREATE')
       OR has_schema_privilege(app,'raktsetu_meta','USAGE,CREATE')
       OR has_function_privilege(app,'public.guard_donor_reward_event()','EXECUTE')
       OR has_function_privilege(app,'public.guard_blood_assistance_decision()','EXECUTE')
    THEN RAISE EXCEPTION 'Runtime role privileges mismatch'; END IF;

    FOR t IN SELECT oid,relname FROM pg_class WHERE relnamespace='public'::regnamespace AND relkind='r'
    LOOP
        IF has_table_privilege(app,t.oid,'TRUNCATE,TRIGGER,REFERENCES')
           OR has_table_privilege(app,t.oid,'SELECT') IS DISTINCT FROM
              (t.relname NOT IN ('account_lifecycle_events','public_blood_assistance_events'))
           OR has_table_privilege(app,t.oid,'INSERT') IS DISTINCT FROM
              (t.relname <> 'public_blood_assistance_requests')
           OR has_table_privilege(app,t.oid,'DELETE') IS DISTINCT FROM
              (t.relname NOT IN ('donor_reward_events','blood_request_releases','blood_request_release_lines',
               'blood_bank_request_assignment_events','blood_bank_donation_intake','admin_audit_logs',
               'blood_bank_request_assignments','account_deletion_requests','account_lifecycle_events',
               'public_blood_assistance_participation','public_blood_assistance_requests','public_blood_assistance_events'))
        THEN RAISE EXCEPTION 'Table grant mismatch on %', t.relname; END IF;

        IF EXISTS (SELECT FROM pg_attribute WHERE attrelid=t.oid AND attnum>0 AND NOT attisdropped AND
          (has_column_privilege(app,t.oid,attnum,'UPDATE') IS DISTINCT FROM
           CASE t.relname
             WHEN 'blood_bank_request_assignments' THEN attname IN ('status','updated_at','responded_at','closed_at','fulfilled_at','version')
             WHEN 'account_deletion_requests' THEN attname IN ('state','updated_at','recovery_deadline','reviewed_by','review_reason','revision')
             WHEN 'public_blood_assistance_participation' THEN attname='participating'
             WHEN 'public_blood_assistance_requests' THEN attname IN ('state','revision','official_request_id','decided_by','decided_at','rejection_reason')
             ELSE has_table_privilege(app,t.oid,'DELETE') END
           OR has_column_privilege(app,t.oid,attnum,'INSERT') IS DISTINCT FROM
             (t.relname <> 'public_blood_assistance_requests' OR attname IN ('id','hospital_id','city','blood_group','component',
                'units','reported_urgency','encrypted_contact','submission_digest','payload_fingerprint','tracking_digest',
                'tracking_key_version','tracking_expires_at','submitted_at'))
           OR has_column_privilege(app,t.oid,attnum,'SELECT') IS DISTINCT FROM has_table_privilege(app,t.oid,'SELECT')))
        THEN RAISE EXCEPTION 'Column grant mismatch on %',t.relname; END IF;
    END LOOP;
END $verify$;
