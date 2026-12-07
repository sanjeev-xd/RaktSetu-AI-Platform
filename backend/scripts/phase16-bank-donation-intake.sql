\set ON_ERROR_STOP on
BEGIN;

DO $$
BEGIN
    IF inet_server_port() = 5432 THEN
        RAISE EXCEPTION 'Phase 16 requires an isolated target outside port 5432';
    END IF;
END
$$;

CREATE TABLE public.blood_bank_donation_intake (
    intake_id uuid PRIMARY KEY,
    blood_bank_profile_id uuid NOT NULL REFERENCES public.blood_bank_profiles(id),
    collected_on date NOT NULL CHECK (collected_on <= CURRENT_DATE),
    units integer NOT NULL CHECK (units BETWEEN 1 AND 1000),
    recorded_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX ix_bank_donation_intake_bank_date
    ON public.blood_bank_donation_intake (blood_bank_profile_id, collected_on);

GRANT SELECT, INSERT ON public.blood_bank_donation_intake TO :"app_role";
COMMIT;
