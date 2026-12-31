-- Additive upgrade after the base pilot installation. Prefer the migrator.
-- A closed migrator login does not need to be reopened on Neon.
BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL search_path = pg_catalog;
DO $guard$
BEGIN
  IF current_database() <> 'raktsetu_pilot'
     OR current_user = 'raktsetu_pilot_app'
     OR NOT EXISTS (SELECT FROM pg_database WHERE datname=current_database()
         AND shobj_description(oid,'pg_database')='raktsetu:controlled-pilot:v1')
     OR has_schema_privilege('raktsetu_pilot_app','pilot_meta','CREATE') THEN
    RAISE EXCEPTION 'Invalid pilot database or role';
  END IF;
  IF pg_has_role(current_user,'raktsetu_pilot_migrator','SET') THEN
    SET LOCAL ROLE raktsetu_pilot_migrator;
    IF NOT EXISTS (SELECT FROM pilot_meta.installation WHERE singleton) THEN
      RAISE EXCEPTION 'Missing pilot installation';
    END IF;
  ELSE
    -- The original owner can create in its own schema but may not read the
    -- migrator's installation record. Verify installation via catalog metadata.
    IF current_user <> 'neondb_owner'
       OR NOT EXISTS (SELECT FROM pg_database WHERE datname=current_database()
                      AND datdba=current_user::regrole)
       OR NOT EXISTS (SELECT FROM pg_namespace WHERE nspname='pilot_meta'
                      AND nspowner=current_user::regrole)
       OR (SELECT count(*) FROM pg_class WHERE relkind='r'
           AND relowner='raktsetu_pilot_migrator'::regrole AND oid IN (
               'pilot_meta.installation'::regclass, 'pilot_meta.privacy_receipt'::regclass,
               'public.account_security_state'::regclass, 'public.users'::regclass)) <> 4
       OR NOT EXISTS (SELECT FROM pg_trigger WHERE tgrelid='public.users'::regclass
                      AND tgname='pilot_identity' AND tgenabled='O') THEN
      RAISE EXCEPTION 'Pilot ownership or installation check failed';
    END IF;
  END IF;
END $guard$;

-- Each slot accounts for one send over the rolling 24-hour window.
-- Slot 1 also serializes short database operations across server restarts.
CREATE TABLE pilot_meta.signup_codes (
    slot integer PRIMARY KEY CHECK (slot BETWEEN 1 AND 250),
    sent_ms bigint,
    address_tag varchar(64),
    challenge_id uuid,
    code_tag varchar(64),
    attempts integer NOT NULL DEFAULT 0 CHECK (attempts BETWEEN 0 AND 5)
);
INSERT INTO pilot_meta.signup_codes(slot) SELECT generate_series(1,250);
REVOKE ALL ON pilot_meta.signup_codes FROM PUBLIC, raktsetu_pilot_app;
GRANT SELECT, UPDATE(sent_ms,address_tag,challenge_id,code_tag,attempts)
    ON pilot_meta.signup_codes TO raktsetu_pilot_app;
COMMIT;
