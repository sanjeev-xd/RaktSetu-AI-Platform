-- Additive upgrade after the base pilot installation. Run as the migrator
-- or a database operator authorized to SET ROLE to the existing migrator.
BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL ROLE raktsetu_pilot_migrator;
DO $guard$
BEGIN
  IF current_database() <> 'raktsetu_pilot'
     OR NOT EXISTS (SELECT FROM pg_database WHERE datname=current_database()
         AND shobj_description(oid,'pg_database')='raktsetu:controlled-pilot:v1')
     OR NOT EXISTS (SELECT FROM pilot_meta.installation WHERE singleton)
     OR has_schema_privilege('raktsetu_pilot_app','pilot_meta','CREATE') THEN
    RAISE EXCEPTION 'Invalid pilot database or role';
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
