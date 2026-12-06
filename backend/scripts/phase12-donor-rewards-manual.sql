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

CREATE TABLE public.donor_reward_events (
    id uuid PRIMARY KEY,
    donor_profile_id uuid NOT NULL REFERENCES public.donor_profiles(id),
    contact_id uuid NOT NULL REFERENCES public.donor_contact_requests(id),
    actor_user_id uuid NOT NULL REFERENCES public.users(id),
    kind varchar(16) NOT NULL,
    reward_key varchar(40) NOT NULL,
    points integer NOT NULL,
    donation_date date NOT NULL,
    issued_at timestamptz NOT NULL,
    expires_at timestamptz,
    certificate_name varchar(200),
    certificate_issuer varchar(200),
    CONSTRAINT uq_donor_reward_source UNIQUE (contact_id, kind, reward_key),
    CONSTRAINT ck_donor_reward_kind CHECK (kind IN ('CERTIFICATE','POINTS','BADGE','BENEFIT')),
    CONSTRAINT ck_donor_reward_points CHECK ((kind = 'POINTS' AND points > 0) OR (kind <> 'POINTS' AND points = 0)),
    CONSTRAINT ck_donor_reward_expiry CHECK ((kind = 'BENEFIT' AND expires_at IS NOT NULL
        AND expires_at = (((issued_at AT TIME ZONE 'UTC') + INTERVAL '6 months') AT TIME ZONE 'UTC'))
                                              OR (kind <> 'BENEFIT' AND expires_at IS NULL)),
    CONSTRAINT ck_donor_reward_certificate CHECK (
        (kind = 'CERTIFICATE' AND certificate_name IS NOT NULL AND certificate_issuer IS NOT NULL)
        OR (kind <> 'CERTIFICATE' AND certificate_name IS NULL AND certificate_issuer IS NULL))
);
CREATE UNIQUE INDEX uq_donor_reward_badge ON public.donor_reward_events(donor_profile_id, reward_key)
    WHERE kind = 'BADGE';
CREATE UNIQUE INDEX uq_donor_reward_contact_kind ON public.donor_reward_events(contact_id, kind)
    WHERE kind <> 'BADGE';
CREATE INDEX ix_donor_reward_history ON public.donor_reward_events(donor_profile_id, issued_at DESC, id DESC);
CREATE INDEX ix_donor_reward_admin ON public.donor_reward_events(kind, donation_date, issued_at DESC);
CREATE INDEX ix_donor_reward_benefit_expiry ON public.donor_reward_events(expires_at) WHERE kind = 'BENEFIT';
CREATE INDEX ix_donor_reward_benefit_donor ON public.donor_reward_events(donor_profile_id, expires_at)
    WHERE kind = 'BENEFIT';

CREATE FUNCTION public.guard_donor_reward_event() RETURNS trigger
LANGUAGE plpgsql VOLATILE SECURITY INVOKER SET search_path = pg_catalog AS $guard$
BEGIN
    IF TG_OP <> 'INSERT' THEN
        RAISE EXCEPTION 'Donor reward events are append-only';
    END IF;
    IF NEW.kind = 'BENEFIT' THEN
        -- The query after this lock needs a fresh snapshot of committed ledger rows.
        IF current_setting('transaction_isolation') <> 'read committed' THEN
            RAISE EXCEPTION 'Benefit issuance requires READ COMMITTED' USING ERRCODE = '25000';
        END IF;
        PERFORM 1 FROM public.donor_profiles WHERE id = NEW.donor_profile_id FOR NO KEY UPDATE;
    END IF;
    IF NOT EXISTS (
        SELECT FROM public.donor_contact_requests c
        JOIN public.blood_requests r ON r.id = c.blood_request_id
        JOIN public.hospital_profiles h ON h.id = r.hospital_profile_id
        JOIN public.donor_profiles d ON d.id = c.donor_profile_id
        WHERE c.id = NEW.contact_id AND c.status = 'COMPLETED' AND c.completed_at = NEW.issued_at
          AND NEW.donation_date = (c.completed_at AT TIME ZONE 'Asia/Kolkata')::date
          AND EXISTS (SELECT FROM public.donor_profile_donation_dates history
                      WHERE history.donor_profile_id = c.donor_profile_id AND history.donation_date = NEW.donation_date)
          AND r.status <> 'CANCELLED'
          AND d.id = NEW.donor_profile_id AND d.verification_status = 'APPROVED'
          AND h.user_id = NEW.actor_user_id AND h.verified
    ) THEN
        RAISE EXCEPTION 'Reward requires an approved donor and an authorized completion with its recorded donation date';
    END IF;
    IF NEW.kind = 'BENEFIT' AND EXISTS (
        SELECT FROM public.donor_reward_events prior
        WHERE prior.donor_profile_id = NEW.donor_profile_id AND prior.kind = 'BENEFIT'
          AND prior.contact_id <> NEW.contact_id
          AND prior.issued_at < NEW.expires_at AND NEW.issued_at < prior.expires_at
    ) THEN
        RAISE EXCEPTION 'Conditional assistance periods cannot overlap' USING ERRCODE = '23P01';
    END IF;
    RETURN NEW;
END
$guard$;
CREATE TRIGGER donor_reward_source_guard BEFORE INSERT ON public.donor_reward_events
    FOR EACH ROW EXECUTE FUNCTION public.guard_donor_reward_event();
CREATE TRIGGER donor_reward_append_only BEFORE UPDATE OR DELETE OR TRUNCATE ON public.donor_reward_events
    FOR EACH STATEMENT EXECUTE FUNCTION public.guard_donor_reward_event();
REVOKE ALL ON FUNCTION public.guard_donor_reward_event() FROM PUBLIC;
REVOKE ALL ON TABLE public.donor_reward_events FROM PUBLIC;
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
