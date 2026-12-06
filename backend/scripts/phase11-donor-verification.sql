-- DRAFT ONLY — Phase 11 rehearsal: dedicated donor identity/profile verification state.
-- One-time additive migration. Run only after the Phase 8 admin audit and Phase 6 donor tables exist.
-- This migration does not alter users.verified, donor availability, medical eligibility, or donation history.
-- Execute as raktsetu_migrator with SET ROLE membership in raktsetu_schema_owner.
-- raktsetu_schema_owner must own public.donor_profiles and have temporary CREATE
-- on public for the queue index. Preserve USAGE; revoke temporary CREATE only
-- after the reviewed post-migration verification is complete.
BEGIN;

SET LOCAL search_path = pg_catalog;
SET LOCAL lock_timeout = '5s';
SET LOCAL ROLE raktsetu_schema_owner;

DO $preflight$
BEGIN
    IF current_database() <> 'raktsetu_pg_test' OR inet_server_port() IS DISTINCT FROM 5435 THEN
        RAISE EXCEPTION 'Phase 11 rehearsal requires raktsetu_pg_test on TCP port 5435';
    END IF;
    IF current_user <> 'raktsetu_schema_owner' OR session_user <> 'raktsetu_migrator' THEN
        RAISE EXCEPTION 'Phase 11 must run as raktsetu_migrator after SET ROLE raktsetu_schema_owner';
    END IF;
    IF NOT pg_catalog.has_schema_privilege(current_user, 'public', 'CREATE') THEN
        RAISE EXCEPTION 'Phase 11 requires temporary CREATE on public for raktsetu_schema_owner';
    END IF;
    IF to_regclass('public.donor_profiles') IS NULL THEN
        RAISE EXCEPTION 'Phase 11 requires public.donor_profiles';
    END IF;
    IF to_regclass('public.user_notifications') IS NULL OR to_regclass('public.admin_audit_logs') IS NULL THEN
        RAISE EXCEPTION 'Phase 11 requires Phase 7 notifications and Phase 8 admin audit tables';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_class c
        WHERE c.oid = 'public.donor_profiles'::regclass AND c.relowner = current_user::regrole
    ) THEN
        RAISE EXCEPTION 'raktsetu_schema_owner must own public.donor_profiles; do not change ownership automatically';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'donor_profiles' AND column_name = 'verified'
    ) THEN
        RAISE EXCEPTION 'Phase 11 expected the legacy donor_profiles.verified column';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'donor_profiles' AND column_name = 'created_at'
    ) THEN
        RAISE EXCEPTION 'Phase 11 expected donor_profiles.created_at for the review queue index';
    END IF;
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public' AND table_name = 'donor_profiles'
          AND column_name IN ('verification_status', 'rejection_reason', 'review_revision')
    ) THEN
        RAISE EXCEPTION 'Phase 11 appears partially or fully applied; inspect schema before proceeding';
    END IF;
END
$preflight$;

ALTER TABLE public.donor_profiles
    ADD COLUMN verification_status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    ADD COLUMN rejection_reason VARCHAR(500),
    ADD COLUMN review_revision BIGINT NOT NULL DEFAULT 1;

ALTER TABLE public.donor_profiles
    ADD CONSTRAINT ck_donor_profiles_review_revision CHECK (review_revision > 0),
    ADD CONSTRAINT ck_donor_profiles_verification_status
        CHECK (verification_status IN ('PENDING', 'APPROVED', 'REJECTED')),
    ADD CONSTRAINT ck_donor_profiles_rejection_reason
        CHECK ((verification_status = 'REJECTED' AND rejection_reason IS NOT NULL AND rejection_reason ~ '[^[:space:]]')
            OR (verification_status <> 'REJECTED' AND rejection_reason IS NULL));

CREATE INDEX ix_donor_profiles_verification_status_created
    ON public.donor_profiles (verification_status, created_at DESC);

DO $postflight$
BEGIN
    IF EXISTS (SELECT 1 FROM public.donor_profiles WHERE verification_status <> 'PENDING' OR review_revision <> 1) THEN
        RAISE EXCEPTION 'Unexpected donor verification state or review revision after initial migration';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.donor_profiles'::regclass
          AND conname = 'ck_donor_profiles_verification_status' AND contype = 'c'
          AND convalidated AND conenforced
    ) OR NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.donor_profiles'::regclass
          AND conname = 'ck_donor_profiles_rejection_reason' AND contype = 'c'
          AND convalidated AND conenforced
    ) OR NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.donor_profiles'::regclass
          AND conname = 'ck_donor_profiles_review_revision' AND contype = 'c'
          AND convalidated AND conenforced
    ) THEN
        RAISE EXCEPTION 'Phase 11 donor verification constraints did not validate/enforce';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_index i JOIN pg_class idx ON idx.oid = i.indexrelid
        WHERE i.indrelid = 'public.donor_profiles'::regclass
          AND idx.relname = 'ix_donor_profiles_verification_status_created'
          AND i.indisvalid AND i.indisready AND i.indislive
          AND NOT i.indisunique AND i.indpred IS NULL
          AND pg_get_indexdef(i.indexrelid) LIKE '%(verification_status, created_at DESC)'
    ) THEN
        RAISE EXCEPTION 'Phase 11 donor verification queue index is missing or invalid';
    END IF;
    IF NOT (pg_catalog.has_schema_privilege('raktsetu', 'public', 'USAGE')
            AND pg_catalog.has_table_privilege('raktsetu', 'public.donor_profiles', 'SELECT')
            AND pg_catalog.has_table_privilege('raktsetu', 'public.donor_profiles', 'INSERT')
            AND pg_catalog.has_column_privilege('raktsetu', 'public.donor_profiles', 'verification_status', 'UPDATE')
            AND pg_catalog.has_column_privilege('raktsetu', 'public.donor_profiles', 'review_revision', 'UPDATE')
            AND pg_catalog.has_column_privilege('raktsetu', 'public.donor_profiles', 'rejection_reason', 'UPDATE')) THEN
        RAISE EXCEPTION 'Application role lacks required schema USAGE, donor-profile SELECT or INSERT, or verification-column UPDATE privileges';
    END IF;
END
$postflight$;

COMMIT;
