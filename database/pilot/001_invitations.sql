-- Pilot only. Run as the dedicated migrator after Phase 14 provisions the target.
BEGIN;
DO $guard$
BEGIN
  IF current_database() <> 'raktsetu_pilot' OR current_user <> 'raktsetu_pilot_migrator'
     OR shobj_description((SELECT oid FROM pg_database WHERE datname=current_database()),
                          'pg_database') IS DISTINCT FROM 'raktsetu:controlled-pilot:v1' THEN
    RAISE EXCEPTION 'Expected isolated pilot database';
  END IF;
END $guard$;

CREATE TABLE public.pilot_invitation (
    id uuid PRIMARY KEY,
    binding_digest varchar(64) NOT NULL UNIQUE,
    invited_role varchar(20) NOT NULL CHECK (invited_role IN ('DONOR','HOSPITAL','BLOOD_BANK')),
    issued_by uuid NOT NULL REFERENCES public.users(id),
    issued_at timestamp with time zone NOT NULL,
    expires_at timestamp with time zone NOT NULL CHECK (expires_at > issued_at),
    consumed_at timestamp with time zone,
    accepted_by uuid UNIQUE REFERENCES public.users(id),
    revoked_at timestamp with time zone,
    revoked_by uuid REFERENCES public.users(id),
    CHECK (consumed_at IS NULL OR revoked_at IS NULL),
    CHECK ((revoked_at IS NULL) = (revoked_by IS NULL))
);
REVOKE ALL ON public.pilot_invitation FROM PUBLIC, raktsetu_pilot_app;
GRANT SELECT, INSERT, UPDATE(consumed_at, accepted_by, revoked_at, revoked_by)
    ON public.pilot_invitation TO raktsetu_pilot_app;
COMMIT;
