-- Included by phase14-account-security-state.sql inside its guarded transaction.
CREATE TABLE public.account_deletion_requests (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES public.users(id) ON DELETE RESTRICT,
    role varchar(20) NOT NULL CONSTRAINT ck_deletion_role CHECK (role IN ('DONOR', 'HOSPITAL', 'BLOOD_BANK')),
    state varchar(20) NOT NULL CONSTRAINT ck_deletion_state CHECK (state IN ('PENDING_REVIEW', 'RECOVERY_PERIOD', 'REJECTED', 'CANCELLED', 'RECOVERED')),
    requested_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL CONSTRAINT ck_deletion_order CHECK (updated_at >= requested_at),
    recovery_deadline timestamptz,
    reviewed_by uuid REFERENCES public.users(id) ON DELETE RESTRICT,
    review_reason varchar(500),
    revision bigint NOT NULL CONSTRAINT ck_deletion_revision CHECK (revision > 0),
    CONSTRAINT ck_deletion_deadline_presence CHECK ((state IN ('RECOVERY_PERIOD', 'RECOVERED')) = (recovery_deadline IS NOT NULL)),
    CONSTRAINT ck_deletion_deadline_minimum CHECK (recovery_deadline IS NULL OR recovery_deadline >= requested_at + interval '720 hours'),
    CONSTRAINT ck_deletion_recovery_before_deadline CHECK (state <> 'RECOVERED' OR updated_at < recovery_deadline),
    CONSTRAINT ck_deletion_rejection_reason CHECK ((state = 'REJECTED') = (review_reason IS NOT NULL)),
    CONSTRAINT ck_deletion_reason_content CHECK (review_reason IS NULL OR btrim(review_reason) <> ''),
    CONSTRAINT ck_deletion_reviewer CHECK ((reviewed_by IS NOT NULL) = (role <> 'DONOR' AND state IN ('RECOVERY_PERIOD', 'RECOVERED', 'REJECTED'))),
    CONSTRAINT ck_deletion_donor_state CHECK (role <> 'DONOR' OR state IN ('RECOVERY_PERIOD', 'RECOVERED'))
);
CREATE UNIQUE INDEX account_deletion_active_user
    ON public.account_deletion_requests (user_id) WHERE state IN ('PENDING_REVIEW', 'RECOVERY_PERIOD');
CREATE INDEX account_deletion_history
    ON public.account_deletion_requests (user_id, requested_at DESC, id DESC);
CREATE INDEX account_deletion_review_queue
    ON public.account_deletion_requests (state, requested_at DESC, id DESC);

CREATE FUNCTION public.enforce_account_deletion_transition() RETURNS trigger
LANGUAGE plpgsql SET search_path = pg_catalog AS $transition$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.revision IS DISTINCT FROM 1 OR NEW.updated_at IS DISTINCT FROM NEW.requested_at
            OR (NEW.role = 'DONOR' AND (NEW.state <> 'RECOVERY_PERIOD'
                OR NEW.recovery_deadline IS DISTINCT FROM NEW.requested_at + interval '720 hours'))
            OR (NEW.role <> 'DONOR' AND NEW.state <> 'PENDING_REVIEW') THEN
            RAISE EXCEPTION 'Invalid initial account deletion state' USING ERRCODE = '23514';
        END IF;
    ELSE
        IF NEW.id IS DISTINCT FROM OLD.id OR NEW.user_id IS DISTINCT FROM OLD.user_id
            OR NEW.role IS DISTINCT FROM OLD.role OR NEW.requested_at IS DISTINCT FROM OLD.requested_at
            OR NEW.revision::numeric IS DISTINCT FROM OLD.revision::numeric + 1
            OR NEW.updated_at < OLD.updated_at
            OR NOT ((OLD.state = 'PENDING_REVIEW' AND NEW.state IN ('RECOVERY_PERIOD','REJECTED','CANCELLED'))
                   OR (OLD.state = 'RECOVERY_PERIOD' AND NEW.state = 'RECOVERED'))
            OR (OLD.state = 'PENDING_REVIEW' AND NEW.state = 'RECOVERY_PERIOD'
                AND NEW.recovery_deadline IS DISTINCT FROM NEW.updated_at + interval '720 hours')
            OR (OLD.state = 'RECOVERY_PERIOD' AND (NEW.recovery_deadline IS DISTINCT FROM OLD.recovery_deadline
                OR NEW.reviewed_by IS DISTINCT FROM OLD.reviewed_by)) THEN
            RAISE EXCEPTION 'Invalid account deletion transition' USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$transition$;
REVOKE ALL ON FUNCTION public.enforce_account_deletion_transition() FROM PUBLIC;
CREATE TRIGGER account_deletion_transition_guard
    BEFORE INSERT OR UPDATE ON public.account_deletion_requests
    FOR EACH ROW EXECUTE FUNCTION public.enforce_account_deletion_transition();

CREATE TABLE public.account_lifecycle_events (
    id uuid PRIMARY KEY,
    request_id uuid NOT NULL REFERENCES public.account_deletion_requests(id) ON DELETE RESTRICT,
    actor_id uuid NOT NULL REFERENCES public.users(id) ON DELETE RESTRICT,
    revision bigint NOT NULL CONSTRAINT ck_lifecycle_event_revision CHECK (revision > 0),
    state varchar(20) NOT NULL CONSTRAINT ck_lifecycle_event_state CHECK (state IN ('PENDING_REVIEW', 'RECOVERY_PERIOD', 'REJECTED', 'CANCELLED', 'RECOVERED')),
    occurred_at timestamptz NOT NULL,
    recovery_deadline timestamptz,
    UNIQUE (request_id, revision),
    CONSTRAINT ck_lifecycle_event_deadline CHECK ((state IN ('RECOVERY_PERIOD', 'RECOVERED')) = (recovery_deadline IS NOT NULL))
);
REVOKE ALL ON public.account_deletion_requests, public.account_lifecycle_events FROM PUBLIC;
GRANT SELECT, INSERT ON public.account_deletion_requests TO raktsetu;
GRANT UPDATE (state, updated_at, recovery_deadline, reviewed_by, review_reason, revision)
    ON public.account_deletion_requests TO raktsetu;
GRANT INSERT ON public.account_lifecycle_events TO raktsetu;
