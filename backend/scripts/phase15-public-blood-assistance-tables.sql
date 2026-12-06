-- Included by the guarded migration. The H2 integration fixture also uses this DDL.
CREATE TABLE public.public_blood_assistance_participation (
    hospital_id uuid PRIMARY KEY REFERENCES public.hospital_profiles(id) ON DELETE RESTRICT,
    participating boolean NOT NULL DEFAULT false
);

CREATE TABLE public.public_blood_assistance_requests (
    id uuid PRIMARY KEY,
    hospital_id uuid NOT NULL REFERENCES public.hospital_profiles(id) ON DELETE RESTRICT,
    city varchar(100) NOT NULL,
    blood_group varchar(12) NOT NULL,
    component varchar(16) NOT NULL,
    units integer NOT NULL,
    reported_urgency varchar(12) NOT NULL,
    encrypted_contact varchar(700) NOT NULL,
    submission_digest varchar(43) NOT NULL UNIQUE,
    payload_fingerprint varchar(43) NOT NULL,
    tracking_digest varchar(43) NOT NULL UNIQUE,
    tracking_key_version integer NOT NULL,
    tracking_expires_at timestamp with time zone NOT NULL,
    submitted_at timestamp with time zone NOT NULL,
    state varchar(24) NOT NULL DEFAULT 'PENDING_VERIFICATION',
    revision bigint NOT NULL DEFAULT 1,
    official_request_id uuid UNIQUE REFERENCES public.blood_requests(id) ON DELETE RESTRICT,
    decided_by uuid REFERENCES public.users(id) ON DELETE RESTRICT,
    decided_at timestamp with time zone,
    rejection_reason varchar(300),
    CONSTRAINT ck_assistance_fields CHECK (
        blood_group IN ('O_NEGATIVE','O_POSITIVE','A_NEGATIVE','A_POSITIVE','B_NEGATIVE','B_POSITIVE','AB_NEGATIVE','AB_POSITIVE')
        AND component IN ('RBC','PLASMA','PLATELETS') AND units BETWEEN 1 AND 20
        AND reported_urgency IN ('ROUTINE','URGENT','EMERGENCY') AND length(trim(city)) > 0),
    CONSTRAINT ck_assistance_credentials CHECK (
        length(encrypted_contact) >= 38 AND regexp_like(encrypted_contact, '^[A-Za-z0-9_-]+$')
        AND regexp_like(submission_digest, '^[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]$')
        AND regexp_like(payload_fingerprint, '^[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]$')
        AND regexp_like(tracking_digest, '^[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]$')
        AND tracking_key_version > 0 AND tracking_expires_at > submitted_at),
    CONSTRAINT ck_assistance_decision CHECK (
        (state = 'PENDING_VERIFICATION' AND revision = 1 AND official_request_id IS NULL
            AND decided_by IS NULL AND decided_at IS NULL AND rejection_reason IS NULL)
        OR (state = 'APPROVED' AND revision = 2 AND official_request_id IS NOT NULL
            AND decided_by IS NOT NULL AND decided_at IS NOT NULL AND decided_at >= submitted_at AND rejection_reason IS NULL)
        OR (state = 'REJECTED' AND revision = 2 AND official_request_id IS NULL
            AND decided_by IS NOT NULL AND decided_at IS NOT NULL AND decided_at >= submitted_at
            AND rejection_reason IS NOT NULL AND length(trim(rejection_reason)) > 0))
);
CREATE INDEX ix_assistance_hospital_state_date
    ON public.public_blood_assistance_requests (hospital_id, state, submitted_at DESC, id DESC);
CREATE INDEX ix_assistance_hospital_date
    ON public.public_blood_assistance_requests (hospital_id, submitted_at DESC, id DESC);

CREATE TABLE public.public_blood_assistance_events (
    request_id uuid NOT NULL REFERENCES public.public_blood_assistance_requests(id) ON DELETE RESTRICT,
    revision bigint NOT NULL,
    state varchar(24) NOT NULL,
    actor_id uuid REFERENCES public.users(id) ON DELETE RESTRICT,
    occurred_at timestamp with time zone NOT NULL,
    PRIMARY KEY (request_id, revision),
    CONSTRAINT ck_assistance_event CHECK (
        (revision = 1 AND state = 'PENDING_VERIFICATION' AND actor_id IS NULL)
        OR (revision = 2 AND state IN ('APPROVED','REJECTED') AND actor_id IS NOT NULL))
);
