\set ON_ERROR_STOP on
-- Only a precomputed bcrypt hash is accepted. No plaintext password in SQL.
\getenv admin_hash RAKTSETU_DEMO_ADMIN_BCRYPT
BEGIN;
SET LOCAL lock_timeout = '10s';
SELECT pg_advisory_xact_lock(70631001);
DO $check$
BEGIN
    IF current_database() <> 'raktsetu_demo' OR current_user <> 'raktsetu_migrator'
       OR NOT EXISTS (SELECT FROM raktsetu_meta.environment WHERE purpose='synthetic-demo')
       OR (SELECT count(*) FROM raktsetu_meta.migrations) <> 2 THEN
        RAISE EXCEPTION 'Invalid bootstrap target';
    END IF;
END $check$;
LOCK TABLE public.users IN SHARE ROW EXCLUSIVE MODE;
DO $check$
BEGIN
    IF EXISTS (SELECT FROM public.users) OR EXISTS (SELECT FROM raktsetu_meta.initial_setup)
    THEN RAISE EXCEPTION 'Refusing to replace existing accounts or prior setup'; END IF;
END $check$;
SELECT :'admin_hash' ~ '^\$2[aby]\$12\$[./A-Za-z0-9]{53}$' AS valid_hash \gset
\if :valid_hash
INSERT INTO public.users(id,name,email,phone,password_hash,role,verified,enabled,created_at,updated_at)
VALUES (gen_random_uuid(),'Demo Administrator','admin@example.invalid','0000000000',
        :'admin_hash','ADMIN',true,true,now(),now());
INSERT INTO raktsetu_meta.initial_setup(singleton) VALUES(true);
\else
DO $$ BEGIN RAISE EXCEPTION 'Supply a valid cost-12 bcrypt digest'; END $$;
\endif
COMMIT;
\unset admin_hash
