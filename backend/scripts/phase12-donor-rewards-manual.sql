-- Draft. Apply only after operator approval, verified backup and session checks.
BEGIN;
SET LOCAL search_path = pg_catalog;
SET LOCAL lock_timeout = '5s';
SET LOCAL ROLE raktsetu_schema_owner;
DO $guard$
BEGIN
    IF current_database() <> 'raktsetu_phasec_manual'
       OR inet_server_addr() IS DISTINCT FROM '127.0.0.1'::inet
       OR inet_server_port() IS DISTINCT FROM 5435
       OR current_setting('server_version_num')::integer <> 180006
       OR session_user <> 'raktsetu_migrator' OR current_user <> 'raktsetu_schema_owner' THEN
        RAISE EXCEPTION 'Wrong Phase C rehearsal target or migration identity';
    END IF;
    IF EXISTS (SELECT FROM pg_stat_activity WHERE datname = current_database()
               AND backend_type = 'client backend' AND pid <> pg_backend_pid())
       OR EXISTS (SELECT FROM pg_prepared_xacts WHERE database = current_database()) THEN
        RAISE EXCEPTION 'Phase C rehearsal target is occupied';
    END IF;
    IF NOT has_schema_privilege(current_user, 'public', 'CREATE')
       OR NOT has_schema_privilege(current_user, 'public', 'USAGE')
       OR NOT has_schema_privilege('raktsetu', 'public', 'USAGE')
       OR has_schema_privilege('raktsetu', 'public', 'CREATE')
       OR NOT has_column_privilege(current_user, 'public.donor_profiles', 'id', 'REFERENCES')
       OR NOT has_column_privilege(current_user, 'public.donor_contact_requests', 'id', 'REFERENCES')
       OR NOT has_column_privilege(current_user, 'public.users', 'id', 'REFERENCES') THEN
        RAISE EXCEPTION 'Missing reviewed schema or foreign-key grants';
    END IF;
    IF NOT EXISTS (SELECT FROM pg_constraint WHERE conrelid = 'public.donor_profiles'::regclass
                   AND conname = 'ck_donor_profiles_review_revision' AND convalidated AND conenforced) THEN
        RAISE EXCEPTION 'Phase 11 is required';
    END IF;
    IF EXISTS (
        SELECT FROM (VALUES
            ('public.donor_contact_requests', 'id'), ('public.donor_contact_requests', 'status'),
            ('public.donor_contact_requests', 'completed_at'), ('public.donor_contact_requests', 'blood_request_id'),
            ('public.donor_contact_requests', 'donor_profile_id'), ('public.blood_requests', 'id'),
            ('public.blood_requests', 'status'), ('public.blood_requests', 'hospital_profile_id'),
            ('public.hospital_profiles', 'id'), ('public.hospital_profiles', 'user_id'),
            ('public.hospital_profiles', 'verified'), ('public.donor_profiles', 'id'),
            ('public.donor_profiles', 'verification_status'),
            ('public.donor_profile_donation_dates', 'donor_profile_id'),
            ('public.donor_profile_donation_dates', 'donation_date')
        ) required(relation, column_name)
        WHERE NOT has_column_privilege('raktsetu', relation, column_name, 'SELECT')
    ) OR NOT has_any_column_privilege('raktsetu', 'public.donor_profiles', 'UPDATE') THEN
        RAISE EXCEPTION 'Application lacks source read or donor row-lock permissions';
    END IF;
    IF EXISTS (
        SELECT FROM pg_database WHERE datname = current_database()
            AND datdba IN ('raktsetu'::regrole::oid, 'raktsetu_migrator'::regrole::oid, current_user::regrole::oid)
    ) OR EXISTS (
        SELECT FROM unnest(ARRAY['raktsetu', 'raktsetu_migrator']) AS runtime(role_name)
        WHERE NOT has_database_privilege(role_name, current_database(), 'CONNECT')
           OR has_database_privilege(role_name, current_database(), 'CREATE')
           OR has_database_privilege(role_name, current_database(), 'TEMP')
    ) THEN
        RAISE EXCEPTION 'Unexpected Phase C database ownership or runtime database ACL';
    END IF;
END
$guard$;

\ir phase12-donor-rewards-schema.sql
GRANT SELECT, INSERT ON TABLE public.donor_reward_events TO raktsetu;

DO $postflight$
DECLARE
    ledger regclass := 'public.donor_reward_events'::regclass;
    guard regprocedure := 'public.guard_donor_reward_event()'::regprocedure;
BEGIN
    IF (SELECT relowner FROM pg_class WHERE oid = 'public.donor_reward_events'::regclass)
       IS DISTINCT FROM current_user::regrole::oid
       OR (SELECT count(*) FROM pg_constraint WHERE conrelid = 'public.donor_reward_events'::regclass
           AND contype = 'f' AND convalidated AND conenforced) <> 3
       OR EXISTS (
           SELECT FROM unnest(ARRAY['ck_donor_reward_kind','ck_donor_reward_points',
               'ck_donor_reward_expiry','ck_donor_reward_certificate']) AS e(name)
           WHERE NOT EXISTS (SELECT FROM pg_constraint WHERE conrelid = ledger AND conname = e.name
                             AND contype = 'c' AND convalidated AND conenforced)
       )
       OR EXISTS (
           SELECT FROM (VALUES
               ('donor_reward_events_pkey', true, false), ('uq_donor_reward_source', true, false),
               ('uq_donor_reward_badge', true, true), ('uq_donor_reward_contact_kind', true, true),
               ('ix_donor_reward_history', false, false), ('ix_donor_reward_admin', false, false),
               ('ix_donor_reward_benefit_expiry', false, true), ('ix_donor_reward_benefit_donor', false, true)
           ) e(name, is_unique, is_partial)
           WHERE NOT EXISTS (
               SELECT FROM pg_index i JOIN pg_class c ON c.oid = i.indexrelid
               WHERE i.indrelid = ledger AND c.relname = e.name AND i.indisunique = e.is_unique
                 AND (i.indpred IS NOT NULL) = e.is_partial AND i.indisvalid AND i.indisready AND i.indislive
           )
       )
       OR EXISTS (
           SELECT FROM (VALUES ('donor_reward_source_guard', 7), ('donor_reward_append_only', 58)) e(name, events)
           WHERE NOT EXISTS (SELECT FROM pg_trigger WHERE tgrelid = ledger AND tgname = e.name
                              AND tgfoid = guard AND tgtype = e.events AND tgenabled = 'O'
                              AND NOT tgisinternal AND tgqual IS NULL AND tgnargs = 0)
       )
       OR NOT EXISTS (
           SELECT FROM pg_proc p WHERE p.oid = guard AND p.proowner = current_user::regrole::oid
               AND p.prorettype = 'trigger'::regtype AND NOT p.prosecdef AND p.provolatile = 'v'
               AND p.proconfig = ARRAY['search_path=pg_catalog']
               AND NOT EXISTS (SELECT FROM aclexplode(coalesce(p.proacl, acldefault('f', p.proowner))) acl
                               WHERE acl.grantee = 0 AND acl.privilege_type = 'EXECUTE')
       )
       OR has_function_privilege('raktsetu', guard, 'EXECUTE')
       OR NOT has_table_privilege('raktsetu', 'public.donor_reward_events', 'SELECT')
       OR NOT has_table_privilege('raktsetu', 'public.donor_reward_events', 'INSERT')
       OR has_table_privilege('raktsetu', ledger, 'SELECT WITH GRANT OPTION')
       OR has_table_privilege('raktsetu', ledger, 'INSERT WITH GRANT OPTION')
       OR EXISTS (SELECT FROM pg_attribute WHERE attrelid = ledger AND attnum > 0
                  AND NOT attisdropped AND attacl IS NOT NULL)
       OR EXISTS (SELECT FROM pg_class c CROSS JOIN LATERAL aclexplode(c.relacl) acl
                  WHERE c.oid = ledger AND acl.grantee = 0)
       OR EXISTS (SELECT FROM unnest(ARRAY['UPDATE','DELETE','TRUNCATE','REFERENCES','TRIGGER','MAINTAIN']) p(priv)
                  WHERE has_table_privilege('raktsetu', 'public.donor_reward_events', p.priv)) THEN
        RAISE EXCEPTION 'Unexpected rewards schema, trigger or ACL';
    END IF;
END
$postflight$;
COMMIT;
