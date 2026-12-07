-- DRAFT ONLY — target-specific restore rehearsal copy. Original migration remains unchanged.
-- Phase 10.1: transactional whole-request blood release and immutable release history.
-- DRAFT ONLY. Do not execute until the isolated PostgreSQL 18.6 rehearsal is approved.
-- Exact rehearsal target: 127.0.0.1:5435/raktsetu_prod_restore_rehearsal_20261130, data directory
-- C:\Users\<LOCAL_USER>\AppData\Local\RaktSetu\PostgreSQL18Rehearsal5435\data.
-- This script is not for production port 5432.
--
-- Role and ownership model:
--   * Connect only through an authorized DBA/superuser session that can alter
--     public.blood_requests (whose existing owner remains raktsetu) and can
--     SET ROLE raktsetu_schema_owner.
--   * The existing request status CHECK must be changed by its table owner or
--     DBA; PostgreSQL has no GRANT ALTER TABLE privilege. The application role
--     is not granted schema-owner membership by this migration.
--   * After the narrowly scoped request lifecycle alteration, SET LOCAL ROLE
--     raktsetu_schema_owner creates all new tables, indexes, functions and
--     triggers. Existing table ownership is not transferred.
--   * raktsetu_schema_owner needs USAGE and temporary CREATE on public,
--     REFERENCES on public.blood_requests(id), public.blood_bank_inventory(id),
--     and public.users(id). It owns the Phase 10 assignment table it references.
--   * Revoke temporary schema CREATE only after post-migration verification,
--     using the separately approved role cleanup procedure.
--   * raktsetu receives SELECT/INSERT on the two new append-only release tables.
--     Assignment lifecycle updates use the existing narrow status-column grants.
--
-- The request-row lock serializes release against cancellation and other release
-- attempts. Eligible inventory rows are locked in FEFO order (expiry, creation,
-- ID) before any deduction. All deductions, release records, assignment events,
-- assignment status changes and request status change must commit together.
--
-- Rollback: application rollback may leave these additive objects in place.
-- Do not automatically drop tables or delete release history. Schema removal
-- requires separate approval and an archival/retention plan.

BEGIN;
SET LOCAL search_path = pg_catalog;

DO $preflight$
DECLARE
    request_table_oid oid;
    request_owner name;
    current_is_superuser boolean;
    old_status_check text;
    old_status_check_valid boolean;
BEGIN
    IF current_database() <> 'raktsetu_prod_restore_rehearsal_20261130'
       OR inet_server_addr() IS DISTINCT FROM '127.0.0.1'::inet
       OR inet_server_port() <> 5435
       OR replace(current_setting('data_directory'), '/', chr(92)) <> 'C:\Users\<LOCAL_USER>\AppData\Local\RaktSetu\PostgreSQL18Rehearsal5435\data' THEN
        RAISE EXCEPTION 'Wrong PostgreSQL target; expected the isolated PostgreSQL 5435 rehearsal cluster';
    END IF;

    SELECT c.oid, pg_catalog.pg_get_userbyid(c.relowner)
      INTO request_table_oid, request_owner
      FROM pg_catalog.pg_class c
      JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
     WHERE n.nspname = 'public' AND c.relname = 'blood_requests' AND c.relkind = 'r';
    IF request_table_oid IS NULL THEN
        RAISE EXCEPTION 'Required public.blood_requests table is missing';
    END IF;
    IF request_owner <> 'raktsetu' THEN
        RAISE EXCEPTION 'Unexpected blood_requests owner; expected existing owner raktsetu';
    END IF;

    SELECT r.rolsuper INTO current_is_superuser
      FROM pg_catalog.pg_roles r WHERE r.rolname = CURRENT_USER;
    IF NOT COALESCE(current_is_superuser, false) AND request_owner <> CURRENT_USER THEN
        RAISE EXCEPTION 'Run the request status constraint change as its existing owner or an authorized DBA';
    END IF;

    IF pg_catalog.to_regrole('raktsetu') IS NULL
       OR pg_catalog.to_regrole('raktsetu_schema_owner') IS NULL THEN
        RAISE EXCEPTION 'Required application or schema-owner role is missing';
    END IF;
    IF NOT COALESCE(current_is_superuser, false)
       AND NOT pg_catalog.pg_has_role(CURRENT_USER, 'raktsetu_schema_owner', 'SET') THEN
        RAISE EXCEPTION 'Migration session cannot SET ROLE raktsetu_schema_owner';
    END IF;
    IF NOT pg_catalog.has_schema_privilege('raktsetu_schema_owner', 'public', 'USAGE')
       OR NOT pg_catalog.has_schema_privilege('raktsetu_schema_owner', 'public', 'CREATE') THEN
        RAISE EXCEPTION 'Schema owner requires USAGE and temporary CREATE on public';
    END IF;

    IF pg_catalog.to_regclass('public.blood_bank_request_assignments') IS NULL
       OR pg_catalog.to_regclass('public.blood_bank_request_assignment_events') IS NULL
       OR pg_catalog.to_regclass('public.blood_bank_inventory') IS NULL
       OR pg_catalog.to_regclass('public.users') IS NULL THEN
        RAISE EXCEPTION 'Phase 10 assignments, inventory or user tables are missing';
    END IF;
    IF NOT pg_catalog.has_column_privilege('raktsetu_schema_owner', 'public.blood_requests', 'id', 'REFERENCES')
       OR NOT pg_catalog.has_column_privilege('raktsetu_schema_owner', 'public.blood_bank_inventory', 'id', 'REFERENCES')
       OR NOT pg_catalog.has_column_privilege('raktsetu_schema_owner', 'public.users', 'id', 'REFERENCES') THEN
        RAISE EXCEPTION 'Schema owner requires REFERENCES on request, inventory and user IDs';
    END IF;

    SELECT pg_catalog.pg_get_constraintdef(c.oid), c.convalidated
      INTO old_status_check, old_status_check_valid
      FROM pg_catalog.pg_constraint c
     WHERE c.conrelid = request_table_oid
       AND c.conname = 'blood_requests_status_check'
       AND c.contype = 'c';
    IF old_status_check IS NULL OR NOT old_status_check_valid
       OR pg_catalog.strpos(old_status_check, 'CREATED') = 0
       OR pg_catalog.strpos(old_status_check, 'CANCELLED') = 0
       OR pg_catalog.strpos(old_status_check, 'FULFILLED') > 0 THEN
        RAISE EXCEPTION 'Expected unapplied Phase 5 request status CHECK was not found';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_catalog.pg_constraint c
                   WHERE c.conrelid = request_table_oid
                     AND c.conname = 'ck_blood_requests_cancelled_at' AND c.contype = 'c') THEN
        RAISE EXCEPTION 'Expected cancellation timestamp constraint is missing';
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = 'public' AND table_name = 'blood_requests'
                 AND column_name = 'fulfilled_at') THEN
        RAISE EXCEPTION 'blood_requests.fulfilled_at already exists; inspect migration state';
    END IF;
    IF pg_catalog.to_regclass('public.blood_request_releases') IS NOT NULL
       OR pg_catalog.to_regclass('public.blood_request_release_lines') IS NOT NULL THEN
        RAISE EXCEPTION 'A release-history table already exists; inspect migration state';
    END IF;
END;
$preflight$;

-- This is the only lifecycle constraint change to the existing request table.
-- Keep its current owner and the existing cancellation timestamp constraint.
ALTER TABLE public.blood_requests
    DROP CONSTRAINT blood_requests_status_check;
ALTER TABLE public.blood_requests
    ADD CONSTRAINT ck_blood_requests_status
    CHECK (status IN ('CREATED', 'CANCELLED', 'FULFILLED'));
ALTER TABLE public.blood_requests
    ADD COLUMN fulfilled_at TIMESTAMPTZ;
ALTER TABLE public.blood_requests
    ADD CONSTRAINT ck_blood_requests_fulfilled_at
    CHECK ((status = 'FULFILLED') = (fulfilled_at IS NOT NULL));
COMMENT ON COLUMN public.blood_requests.fulfilled_at IS
    'Instant at which the complete hospital request was confirmed as released by an authorized blood bank.';

SET LOCAL ROLE raktsetu_schema_owner;
DO $schema_owner_check$
BEGIN
    IF CURRENT_USER <> 'raktsetu_schema_owner' THEN
        RAISE EXCEPTION 'New release objects must be owned by raktsetu_schema_owner';
    END IF;
END;
$schema_owner_check$;

CREATE TABLE public.blood_request_releases (
    release_id UUID NOT NULL,
    assignment_id UUID NOT NULL,
    released_by_user_id UUID NOT NULL,
    released_units INTEGER NOT NULL,
    released_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_blood_request_releases PRIMARY KEY (release_id),
    CONSTRAINT uq_blood_request_releases_assignment UNIQUE (assignment_id),
    CONSTRAINT fk_blood_request_releases_assignment
        FOREIGN KEY (assignment_id)
        REFERENCES public.blood_bank_request_assignments (assignment_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_blood_request_releases_actor
        FOREIGN KEY (released_by_user_id)
        REFERENCES public.users (id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_blood_request_releases_units CHECK (released_units > 0)
);

CREATE INDEX ix_blood_request_releases_actor
    ON public.blood_request_releases (released_by_user_id, released_at DESC);

CREATE TABLE public.blood_request_release_lines (
    release_line_id UUID NOT NULL,
    release_id UUID NOT NULL,
    inventory_id UUID NOT NULL,
    released_units INTEGER NOT NULL,
    CONSTRAINT pk_blood_request_release_lines PRIMARY KEY (release_line_id),
    CONSTRAINT fk_blood_request_release_lines_release
        FOREIGN KEY (release_id)
        REFERENCES public.blood_request_releases (release_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_blood_request_release_lines_inventory
        FOREIGN KEY (inventory_id)
        REFERENCES public.blood_bank_inventory (id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_blood_request_release_line_batch UNIQUE (release_id, inventory_id),
    CONSTRAINT ck_blood_request_release_lines_units CHECK (released_units > 0)
);

CREATE INDEX ix_blood_request_release_lines_inventory
    ON public.blood_request_release_lines (inventory_id);

CREATE FUNCTION public.prevent_blood_request_release_history_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog
AS $function$
BEGIN
    RAISE EXCEPTION USING
        ERRCODE = '55000',
        MESSAGE = 'Blood request release history is append-only';
END;
$function$;

CREATE TRIGGER trg_blood_request_releases_no_update_delete
    BEFORE UPDATE OR DELETE ON public.blood_request_releases
    FOR EACH ROW EXECUTE FUNCTION public.prevent_blood_request_release_history_mutation();
CREATE TRIGGER trg_blood_request_releases_no_truncate
    BEFORE TRUNCATE ON public.blood_request_releases
    FOR EACH STATEMENT EXECUTE FUNCTION public.prevent_blood_request_release_history_mutation();
CREATE TRIGGER trg_blood_request_release_lines_no_update_delete
    BEFORE UPDATE OR DELETE ON public.blood_request_release_lines
    FOR EACH ROW EXECUTE FUNCTION public.prevent_blood_request_release_history_mutation();
CREATE TRIGGER trg_blood_request_release_lines_no_truncate
    BEFORE TRUNCATE ON public.blood_request_release_lines
    FOR EACH STATEMENT EXECUTE FUNCTION public.prevent_blood_request_release_history_mutation();

COMMENT ON TABLE public.blood_request_releases IS
    'One completed whole-request blood release, linked to the accepted assignment and authenticated bank actor.';
COMMENT ON TABLE public.blood_request_release_lines IS
    'Append-only inventory batch and unit quantities consumed by a blood request release.';

REVOKE ALL PRIVILEGES ON TABLE public.blood_request_releases FROM PUBLIC, raktsetu;
GRANT SELECT, INSERT ON TABLE public.blood_request_releases TO raktsetu;
REVOKE ALL PRIVILEGES ON TABLE public.blood_request_release_lines FROM PUBLIC, raktsetu;
GRANT SELECT, INSERT ON TABLE public.blood_request_release_lines TO raktsetu;
REVOKE ALL PRIVILEGES
    ON FUNCTION public.prevent_blood_request_release_history_mutation()
    FROM PUBLIC, raktsetu;

COMMIT;
