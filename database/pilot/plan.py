"""Emit a single reviewed pilot transaction for psql. Never connect to a database."""
from pathlib import Path
import hashlib
import sys

HERE = Path(__file__).resolve().parent
BASE = HERE.parent / 'migrations'
FILES = {
    BASE/'V001__baseline.sql': '43337647a58b54996dd73a164c872cccf1133dc6a3b057de763ddd3fd5747cbf',
    BASE/'V002__runtime_permissions.sql': '626e658bffc21cd4cf9407546f4ba36cbd7da514d6c127928604d118b69c8d4f',
    HERE/'001_invitations.sql': 'b113aeef9d547e8776e092bfbd6a001dd292ab006f1896af93c06ac7469f482a',
    HERE/'002_security.sql': '29d64e8ff452088fea4e29789f6dd9b01b5f068a80132d436593bbd7b3eaedac',
    HERE/'003_integrity.sql': 'e2b9ced6f25136e4413a3516efaf31afaa9ea10384222d1f309c32fd99cf2d2f',
}


def generate(verify=False):
    if set(BASE.glob('*.sql')) | set(HERE.glob('[0-9]*.sql')) != set(FILES):
        raise ValueError('Review migration list')
    texts = []
    for path, expected in FILES.items():
        text = path.read_text(encoding='utf8')
        if hashlib.sha256(text.encode()).hexdigest() != expected:
            raise ValueError('Review migration ' + path.name)
        texts.append(text)
    schema, grants, invitation, security, integrity = texts
    grants = grants.replace('raktsetu_persistent_app', 'raktsetu_pilot_app')
    invitation = invitation.split('BEGIN;', 1)[1].rsplit('COMMIT;', 1)[0]
    digest = hashlib.sha256((schema+grants+invitation+security+integrity).encode()).hexdigest()
    chunks = [r'\set ON_ERROR_STOP on', 'BEGIN READ ONLY;' if verify else 'BEGIN;', """
SET LOCAL lock_timeout='10s';
SELECT pg_advisory_xact_lock(70631401);
DO $guard$
BEGIN
 IF current_database() <> 'raktsetu_pilot' OR current_user <> 'raktsetu_pilot_migrator'
    OR current_setting('server_version_num')::int/10000 <> 18
    OR NOT EXISTS (SELECT FROM pg_database WHERE datname=current_database()
        AND shobj_description(oid,'pg_database')='raktsetu:controlled-pilot:v1')
    OR NOT EXISTS (SELECT FROM pg_extension WHERE extname='pgcrypto' AND extnamespace='public'::regnamespace)
    OR EXISTS (SELECT FROM pg_roles WHERE rolname IN ('raktsetu_pilot_app','raktsetu_pilot_migrator')
       AND (rolsuper OR rolcreaterole OR rolcreatedb OR rolbypassrls OR rolinherit OR rolreplication))
    OR EXISTS (SELECT FROM pg_auth_members WHERE member IN
       ('raktsetu_pilot_app'::regrole,'raktsetu_pilot_migrator'::regrole)) THEN
    RAISE EXCEPTION 'Wrong pilot target or privileged role';
 END IF;
END $guard$;
"""]
    if not verify:
        chunks.extend(["""
DO $$ BEGIN
 IF EXISTS (SELECT FROM pg_class WHERE relnamespace IN ('public'::regnamespace,'pilot_meta'::regnamespace))
 THEN RAISE EXCEPTION 'Initial installation requires an empty target'; END IF;
END $$;
CREATE TABLE pilot_meta.installation (singleton boolean PRIMARY KEY CHECK(singleton), digest text NOT NULL);
""", schema, grants, invitation, security, integrity,
            f"INSERT INTO pilot_meta.installation VALUES(true,'{digest}');"])
    chunks.append(f"""
DO $$ DECLARE app text := 'raktsetu_pilot_app';
BEGIN
 IF NOT EXISTS (SELECT FROM pilot_meta.installation WHERE digest='{digest}')
    OR has_schema_privilege(app,'public','CREATE')
    OR NOT has_schema_privilege(app,'public','USAGE')
    OR has_schema_privilege(app,'pilot_meta','CREATE')
    OR has_database_privilege(app,current_database(),'CREATE,TEMP')
    OR has_table_privilege(app,'public.users','DELETE,TRUNCATE')
    OR has_table_privilege(app,'public.donor_profiles','DELETE')
    OR has_table_privilege(app,'public.account_security_state','UPDATE,DELETE')
    OR has_column_privilege(app,'public.account_security_state','user_id','UPDATE')
    OR NOT has_column_privilege(app,'public.account_security_state','authentication_version','UPDATE')
    OR NOT EXISTS (SELECT FROM pg_trigger WHERE tgrelid='public.account_deletion_requests'::regclass
                   AND tgname='pilot_deletion' AND tgenabled='O')
    OR NOT EXISTS (SELECT FROM pg_index WHERE indexrelid=to_regclass('public.uq_active_account_deletion')
                   AND indrelid='public.account_deletion_requests'::regclass AND indisvalid AND indisunique)
    OR NOT EXISTS (SELECT FROM pg_index WHERE indexrelid=to_regclass('public.ix_donor_profiles_verification_status_created')
                   AND indrelid='public.donor_profiles'::regclass AND indisvalid)
    OR (SELECT count(*) FROM pg_constraint WHERE convalidated AND conenforced AND (conrelid, conname) IN (
        ('public.donor_profiles'::regclass,'ck_donor_profiles_verification_status'),
        ('public.donor_profiles'::regclass,'ck_donor_profiles_review_revision'),
        ('public.donor_profiles'::regclass,'ck_donor_profiles_rejection_reason'),
        ('public.notification_preferences'::regclass,'ck_notification_channel'),
        ('public.account_security_state'::regclass,'ck_account_security_version'))) <> 5
    OR has_table_privilege(app,'public.notification_preferences','UPDATE,DELETE')
    OR has_column_privilege(app,'public.notification_preferences','category','UPDATE')
    OR NOT has_column_privilege(app,'public.notification_preferences','enabled','UPDATE')
    OR has_table_privilege(app,'public.notification_delivery_receipts','SELECT,UPDATE,DELETE')
    OR NOT has_table_privilege(app,'public.notification_delivery_receipts','INSERT')
    OR has_table_privilege(app,'public.ai_prediction_logs','INSERT,UPDATE,DELETE')
    OR has_table_privilege(app,'public.ai_models','INSERT,UPDATE,DELETE')
    OR has_table_privilege(app,'public.ai_training_runs','INSERT,UPDATE,DELETE')
    OR has_table_privilege(app,'pilot_meta.privacy_receipt','SELECT,UPDATE,DELETE')
    OR has_column_privilege(app,'public.pilot_invitation','expires_at','UPDATE')
    OR NOT has_column_privilege(app,'pilot_meta.privacy_receipt','user_id','INSERT')
    OR NOT has_column_privilege(app,'public.pilot_invitation','consumed_at','UPDATE')
    OR NOT has_table_privilege(app,'public.users','SELECT')
    OR NOT EXISTS (SELECT FROM pg_trigger WHERE tgrelid='public.users'::regclass
                   AND tgname='pilot_identity' AND tgenabled='O')
 THEN RAISE EXCEPTION 'Pilot schema or permissions failed verification'; END IF;
END $$;
COMMIT;
""")
    return '\n'.join(chunks)


if __name__ == '__main__':
    import argparse
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--verify', action='store_true')
    sys.stdout.buffer.write(generate(parser.parse_args().verify).encode())
