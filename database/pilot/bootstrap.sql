\set ON_ERROR_STOP on
-- Operator-only, one-time. Supply a cost-12 bcrypt digest from a trusted local process.
\getenv email PILOT_ADMIN_EMAIL
\getenv phone PILOT_ADMIN_PHONE
\getenv digest PILOT_ADMIN_BCRYPT
BEGIN;
SET LOCAL lock_timeout='10s';
SELECT pg_advisory_xact_lock(70631401);
DO $guard$
BEGIN
 IF current_database() <> 'raktsetu_pilot' OR current_user <> 'raktsetu_pilot_migrator'
    OR NOT EXISTS (SELECT FROM pg_database WHERE datname=current_database()
                   AND shobj_description(oid,'pg_database')='raktsetu:controlled-pilot:v1')
    OR NOT EXISTS (SELECT FROM pilot_meta.installation WHERE singleton) THEN
   RAISE EXCEPTION 'Invalid bootstrap target';
 END IF;
END $guard$;
LOCK TABLE public.users IN SHARE ROW EXCLUSIVE MODE;
CREATE TABLE pilot_meta.bootstrap_once (
  singleton boolean PRIMARY KEY CHECK(singleton),
  completed_at timestamptz NOT NULL DEFAULT now()
);
DO $$ BEGIN
 IF EXISTS (SELECT FROM public.users) THEN RAISE EXCEPTION 'Bootstrap requires empty users'; END IF;
END $$;
SELECT (length(:'email') <= 254 AND lower(:'email') ~ '^[^[:space:]@]+@[^[:space:]@]+[.][a-z]{2,}$'
        AND lower(:'email') !~ '[.]invalid$' AND :'phone' ~ '^[+][1-9][0-9]{7,14}$'
        AND :'digest' ~ '^\$2[aby]\$12\$[./A-Za-z0-9]{53}$') AS valid \gset
\if :valid
INSERT INTO public.users(id,name,email,phone,password_hash,role,enabled,verified,created_at,updated_at)
VALUES (gen_random_uuid(),'Pilot Administrator',lower(:'email'),:'phone',:'digest','ADMIN',true,true,now(),now());
INSERT INTO pilot_meta.bootstrap_once(singleton) VALUES(true);
\else
DO $$ BEGIN RAISE EXCEPTION 'Invalid pilot administrator details'; END $$;
\endif
COMMIT;
\unset email
\unset phone
\unset digest
