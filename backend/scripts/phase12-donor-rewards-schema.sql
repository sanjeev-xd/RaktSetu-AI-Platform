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
