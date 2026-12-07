-- DRAFT ONLY — target-specific 127.0.0.1:5435 restore rehearsal copy.
-- Original migration remains unchanged; exact target guard runs before SET ROLE or DDL.
-- Phase 10: blood-bank request assignments and immutable response history.
-- Additive only: creates the assignment and event tables and their supporting
-- function, triggers, constraints, indexes, comments, and application ACLs.
-- Existing application tables and rows are not changed or backfilled.
--
-- Execution identity and prerequisites:
--   * Run as raktsetu_migrator with permission to SET ROLE
--     raktsetu_schema_owner. The SET LOCAL ROLE below makes new objects owned
--     by raktsetu_schema_owner; do not run as the application role.
--   * raktsetu_schema_owner must have USAGE and temporary CREATE on schema
--     public. Revoke temporary CREATE after migration verification.
--   * It must have REFERENCES on public.blood_requests(id),
--     public.blood_bank_profiles(id), and public.users(id). The existing role
--     setup draft documents only the first of these; an authorized owner/DBA
--     must separately grant the missing column-level REFERENCES privileges.
--   * raktsetu must exist. It receives SELECT/INSERT and narrowly scoped
--     assignment-state UPDATE privileges, and SELECT/INSERT on event history.
--     It receives no DELETE, TRUNCATE, TRIGGER, ownership, or event UPDATE.
--   * These are transactional PostgreSQL grants/objects. Verify inherited
--     privileges separately; direct ACL revocation cannot cancel inherited
--     grants or owner/superuser powers.
--
-- Assignment is not allocation: creating an assignment and accepting it do
-- not reserve or deduct inventory. Final allocation/fulfillment is a separate
-- application transaction. The partial unique index below permits at most one
-- assignment to enter FULFILLED for each request; that transaction must also
-- atomically record the later allocation and inventory release. Partial
-- fulfillment is not supported by this design.
--
-- Response history is append-only for the application role and is additionally
-- protected against UPDATE, DELETE, and TRUNCATE by triggers. The event table
-- stores actor user IDs and transition data only; do not put JWTs or personal
-- details into event fields.
--
-- Rerun/rollback: this draft intentionally fails if either target table already
-- exists. Do not use DROP or automatically remove assignment/event history to
-- roll back application code. Any future schema removal requires separate
-- approval and an archival/retention plan.

BEGIN;
-- Exact rehearsal target guard: database, address, port, and data directory must all match.
DO $rehearsal_target_guard$
BEGIN
    IF pg_catalog.current_database() <> 'raktsetu_prod_restore_rehearsal_20261130'
       OR pg_catalog.inet_server_addr() IS DISTINCT FROM '127.0.0.1'::pg_catalog.inet
       OR pg_catalog.inet_server_port() <> 5435
       OR pg_catalog.lower(
              pg_catalog.rtrim(
                  pg_catalog.replace(pg_catalog.current_setting('data_directory'), pg_catalog.chr(92), '/'),
                  '/'
              )
          ) <> 'c:/users/hp world/appdata/local/raktsetu/postgresql18rehearsal5435/data' THEN
        RAISE EXCEPTION 'Wrong PostgreSQL target; expected the exact isolated restore rehearsal database';
    END IF;
END;
$rehearsal_target_guard$;

SET LOCAL ROLE raktsetu_schema_owner;
SET LOCAL search_path = pg_catalog;

DO $preflight$
BEGIN
    IF CURRENT_USER <> 'raktsetu_schema_owner' THEN
        RAISE EXCEPTION 'Migration must run with SET ROLE raktsetu_schema_owner';
    END IF;

    IF pg_catalog.to_regrole('raktsetu') IS NULL THEN
        RAISE EXCEPTION 'Required application role raktsetu is missing';
    END IF;

    IF NOT pg_catalog.has_schema_privilege(CURRENT_USER, 'public', 'USAGE')
       OR NOT pg_catalog.has_schema_privilege(CURRENT_USER, 'public', 'CREATE') THEN
        RAISE EXCEPTION 'Schema owner requires USAGE and temporary CREATE on public';
    END IF;

    IF pg_catalog.to_regclass('public.blood_requests') IS NULL
       OR pg_catalog.to_regclass('public.blood_bank_profiles') IS NULL
       OR pg_catalog.to_regclass('public.users') IS NULL THEN
        RAISE EXCEPTION 'A required parent table is missing from schema public';
    END IF;

    IF NOT pg_catalog.has_column_privilege(CURRENT_USER, 'public.blood_requests', 'id', 'REFERENCES')
       OR NOT pg_catalog.has_column_privilege(CURRENT_USER, 'public.blood_bank_profiles', 'id', 'REFERENCES')
       OR NOT pg_catalog.has_column_privilege(CURRENT_USER, 'public.users', 'id', 'REFERENCES') THEN
        RAISE EXCEPTION 'Schema owner requires REFERENCES on all referenced id columns';
    END IF;

    IF pg_catalog.to_regclass('public.blood_bank_request_assignments') IS NOT NULL
       OR pg_catalog.to_regclass('public.blood_bank_request_assignment_events') IS NOT NULL THEN
        RAISE EXCEPTION 'A target assignment table already exists; inspect state before proceeding';
    END IF;
END;
$preflight$;

CREATE TABLE public.blood_bank_request_assignments (
    assignment_id UUID NOT NULL,
    blood_request_id UUID NOT NULL,
    blood_bank_profile_id UUID NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    responded_at TIMESTAMPTZ,
    closed_at TIMESTAMPTZ,
    fulfilled_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT pk_blood_bank_request_assignments
        PRIMARY KEY (assignment_id),
    CONSTRAINT fk_blood_bank_request_assignments_request
        FOREIGN KEY (blood_request_id)
        REFERENCES public.blood_requests (id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_blood_bank_request_assignments_bank
        FOREIGN KEY (blood_bank_profile_id)
        REFERENCES public.blood_bank_profiles (id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_blood_bank_request_assignment_pair
        UNIQUE (blood_request_id, blood_bank_profile_id),
    CONSTRAINT ck_blood_bank_request_assignment_status
        CHECK (status IN (
            'PENDING', 'ACCEPTED', 'REJECTED', 'FULFILLED',
            'CLOSED_CANCELLED', 'CLOSED_FULFILLED'
        )),
    CONSTRAINT ck_blood_bank_request_assignment_timestamps
        CHECK (
            (status = 'PENDING'
                AND responded_at IS NULL AND closed_at IS NULL AND fulfilled_at IS NULL)
            OR
            (status IN ('ACCEPTED', 'REJECTED')
                AND responded_at IS NOT NULL AND closed_at IS NULL AND fulfilled_at IS NULL)
            OR
            (status = 'FULFILLED'
                AND responded_at IS NOT NULL AND closed_at IS NULL AND fulfilled_at IS NOT NULL)
            OR
            (status IN ('CLOSED_CANCELLED', 'CLOSED_FULFILLED')
                AND closed_at IS NOT NULL AND fulfilled_at IS NULL)
        ),
    CONSTRAINT ck_blood_bank_request_assignment_version
        CHECK (version >= 0)
);

-- Prevent two banks from being marked as the fulfilling bank for one request,
-- including concurrent finalization transactions.
CREATE UNIQUE INDEX uq_blood_bank_request_assignments_one_fulfilled_per_request
    ON public.blood_bank_request_assignments (blood_request_id)
    WHERE status = 'FULFILLED';

CREATE INDEX ix_blood_bank_request_assignments_bank_status_created
    ON public.blood_bank_request_assignments
       (blood_bank_profile_id, status, created_at DESC);

CREATE INDEX ix_blood_bank_request_assignments_request_created
    ON public.blood_bank_request_assignments
       (blood_request_id, created_at DESC);

CREATE TABLE public.blood_bank_request_assignment_events (
    event_id UUID NOT NULL,
    assignment_id UUID NOT NULL,
    event_key VARCHAR(160) NOT NULL,
    event_type VARCHAR(32) NOT NULL,
    from_status VARCHAR(24),
    to_status VARCHAR(24) NOT NULL,
    actor_type VARCHAR(16) NOT NULL,
    actor_user_id UUID,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_blood_bank_request_assignment_events
        PRIMARY KEY (event_id),
    CONSTRAINT fk_blood_bank_request_assignment_events_assignment
        FOREIGN KEY (assignment_id)
        REFERENCES public.blood_bank_request_assignments (assignment_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_blood_bank_request_assignment_events_actor
        FOREIGN KEY (actor_user_id)
        REFERENCES public.users (id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_blood_bank_request_assignment_event_key
        UNIQUE (event_key),
    CONSTRAINT ck_blood_bank_request_assignment_event_type
        CHECK (event_type IN (
            'ASSIGNED', 'ACCEPTED', 'REJECTED', 'FULFILLED',
            'CLOSED_CANCELLED', 'CLOSED_FULFILLED'
        )),
    CONSTRAINT ck_blood_bank_request_assignment_event_from_status
        CHECK (from_status IS NULL OR from_status IN (
            'PENDING', 'ACCEPTED', 'REJECTED', 'FULFILLED',
            'CLOSED_CANCELLED', 'CLOSED_FULFILLED'
        )),
    CONSTRAINT ck_blood_bank_request_assignment_event_to_status
        CHECK (to_status IN (
            'PENDING', 'ACCEPTED', 'REJECTED', 'FULFILLED',
            'CLOSED_CANCELLED', 'CLOSED_FULFILLED'
        )),
    CONSTRAINT ck_blood_bank_request_assignment_event_transition
        CHECK (
            (event_type = 'ASSIGNED' AND from_status IS NULL AND to_status = 'PENDING')
            OR (event_type = 'ACCEPTED' AND from_status IS NOT NULL
                AND from_status = 'PENDING' AND to_status = 'ACCEPTED')
            OR (event_type = 'REJECTED' AND from_status IS NOT NULL
                AND from_status = 'PENDING' AND to_status = 'REJECTED')
            OR (event_type = 'FULFILLED' AND from_status IS NOT NULL
                AND from_status = 'ACCEPTED' AND to_status = 'FULFILLED')
            OR (event_type = 'CLOSED_CANCELLED'
                AND from_status IS NOT NULL
                AND from_status IN ('PENDING', 'ACCEPTED') AND to_status = 'CLOSED_CANCELLED')
            OR (event_type = 'CLOSED_FULFILLED'
                AND from_status IS NOT NULL
                AND from_status IN ('PENDING', 'ACCEPTED') AND to_status = 'CLOSED_FULFILLED')
        ),
    CONSTRAINT ck_blood_bank_request_assignment_event_actor
        CHECK (
            (actor_type = 'SYSTEM' AND actor_user_id IS NULL)
            OR (actor_type IN ('HOSPITAL', 'BLOOD_BANK') AND actor_user_id IS NOT NULL)
        )
);

CREATE INDEX ix_blood_bank_request_assignment_events_assignment_occurred
    ON public.blood_bank_request_assignment_events
       (assignment_id, occurred_at DESC, event_id);

CREATE INDEX ix_blood_bank_request_assignment_events_actor
    ON public.blood_bank_request_assignment_events (actor_user_id)
    WHERE actor_user_id IS NOT NULL;

CREATE FUNCTION public.prevent_blood_bank_request_assignment_event_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog
AS $function$
BEGIN
    RAISE EXCEPTION USING
        ERRCODE = '55000',
        MESSAGE = 'Blood-bank request assignment event history is append-only';
END;
$function$;

CREATE TRIGGER trg_blood_bank_request_assignment_events_no_update_delete
    BEFORE UPDATE OR DELETE
    ON public.blood_bank_request_assignment_events
    FOR EACH ROW
    EXECUTE FUNCTION public.prevent_blood_bank_request_assignment_event_mutation();

CREATE TRIGGER trg_blood_bank_request_assignment_events_no_truncate
    BEFORE TRUNCATE
    ON public.blood_bank_request_assignment_events
    FOR EACH STATEMENT
    EXECUTE FUNCTION public.prevent_blood_bank_request_assignment_event_mutation();

COMMENT ON TABLE public.blood_bank_request_assignments IS
    'One persistent assignment per hospital blood request and eligible verified blood bank. Acceptance does not reserve or deduct inventory.';
COMMENT ON COLUMN public.blood_bank_request_assignments.status IS
    'Assignment response/lifecycle only; FULFILLED marks the single selected bank after a separate final allocation transaction.';
COMMENT ON TABLE public.blood_bank_request_assignment_events IS
    'Append-only audit history for assignment creation, bank response, cancellation closure, and fulfillment closure.';
COMMENT ON COLUMN public.blood_bank_request_assignment_events.actor_user_id IS
    'Authenticated user UUID for human actions; NULL only for SYSTEM events. Never store credentials or tokens.';

REVOKE ALL PRIVILEGES
    ON TABLE public.blood_bank_request_assignments
    FROM PUBLIC, raktsetu;
GRANT SELECT, INSERT
    ON TABLE public.blood_bank_request_assignments
    TO raktsetu;
-- Limit mutation to workflow state; backend updates must use explicit updates
-- of these columns rather than a generic full-row ORM merge/update.
GRANT UPDATE (status, updated_at, responded_at, closed_at, fulfilled_at, version)
    ON TABLE public.blood_bank_request_assignments
    TO raktsetu;

REVOKE ALL PRIVILEGES
    ON TABLE public.blood_bank_request_assignment_events
    FROM PUBLIC, raktsetu;
GRANT SELECT, INSERT
    ON TABLE public.blood_bank_request_assignment_events
    TO raktsetu;

REVOKE ALL PRIVILEGES
    ON FUNCTION public.prevent_blood_bank_request_assignment_event_mutation()
    FROM PUBLIC, raktsetu;

COMMIT;
