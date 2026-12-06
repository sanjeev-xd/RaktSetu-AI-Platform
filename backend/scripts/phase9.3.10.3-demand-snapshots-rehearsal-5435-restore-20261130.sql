-- DRAFT ONLY — target-specific 127.0.0.1:5435 restore rehearsal copy.
-- Original migration remains unchanged; exact target guard runs before SET ROLE or DDL.
-- Phase 9.3.10.3C: immutable original-demand snapshots.
-- Additive only. Existing public.blood_requests rows are not backfilled.
-- Legacy requests without a snapshot remain unverified for trusted forecasting.
--
-- Migration prerequisites:
--   * The migration login must be permitted to SET ROLE raktsetu_schema_owner.
--   * raktsetu_schema_owner needs USAGE on schema public and REFERENCES on
--     public.blood_requests(id). The latter is required to create the foreign key.
--   * Temporarily grant raktsetu_schema_owner CREATE on schema public for this
--     migration, then revoke that temporary CREATE privilege after verification.
--   * The application role raktsetu must not own this table or its trigger function.
--
-- The foreign key proves that the referenced request exists. It does not prove
-- that copied snapshot values match the parent request; that consistency depends
-- on the reviewed transactional application insert path.
-- City canonicalization is performed by the application using Java Locale.ROOT;
-- SQL validates shape but does not attempt to reproduce Java case normalization.
--
-- Application rollback may leave this additive table and its history in place.
-- Do not automatically drop the table or delete snapshots.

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

SET LOCAL search_path = pg_catalog;
SET LOCAL ROLE raktsetu_schema_owner;

CREATE TABLE public.ai_blood_request_demand_snapshots (
    request_id UUID NOT NULL,
    original_created_at TIMESTAMPTZ NOT NULL,
    original_blood_group VARCHAR(20) NOT NULL,
    original_component VARCHAR(20) NOT NULL,
    original_units INTEGER NOT NULL,
    original_city_key VARCHAR(100) NOT NULL,
    snapshot_created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_ai_blood_request_demand_snapshots
        PRIMARY KEY (request_id),

    CONSTRAINT fk_ai_blood_request_demand_snapshots_request
        FOREIGN KEY (request_id)
        REFERENCES public.blood_requests (id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_ai_blood_request_demand_snapshot_units
        CHECK (original_units > 0),

    CONSTRAINT ck_ai_blood_request_demand_snapshot_blood_group
        CHECK (original_blood_group IN (
            'O_NEGATIVE', 'O_POSITIVE', 'A_NEGATIVE', 'A_POSITIVE',
            'B_NEGATIVE', 'B_POSITIVE', 'AB_NEGATIVE', 'AB_POSITIVE'
        )),

    CONSTRAINT ck_ai_blood_request_demand_snapshot_component
        CHECK (original_component IN ('RBC', 'PLASMA', 'PLATELETS')),

    CONSTRAINT ck_ai_blood_request_demand_snapshot_city_key
        CHECK (
            original_city_key <> ''
            AND original_city_key = BTRIM(original_city_key)
            AND original_city_key NOT LIKE '%  %'
            AND original_city_key !~ '[[:cntrl:]]'
        )
);

COMMENT ON TABLE public.ai_blood_request_demand_snapshots IS
    'Immutable, non-PII original demand dimensions for requests created after snapshot cutover. No historical backfill.';

COMMENT ON COLUMN public.ai_blood_request_demand_snapshots.original_created_at IS
    'Original public.blood_requests.created_at instant, stored as TIMESTAMPTZ and grouped into Asia/Kolkata weeks by the application.';

COMMENT ON COLUMN public.ai_blood_request_demand_snapshots.original_city_key IS
    'Canonical city grouping key produced by the application using trim, whitespace collapse, and Locale.ROOT uppercase.';

COMMENT ON COLUMN public.ai_blood_request_demand_snapshots.snapshot_created_at IS
    'Time the snapshot row was inserted; distinct from the original request creation instant.';

CREATE FUNCTION public.prevent_ai_blood_request_demand_snapshot_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog
AS $function$
BEGIN
    RAISE EXCEPTION USING
        ERRCODE = '55000',
        MESSAGE = 'AI blood-request demand snapshots are append-only';
END;
$function$;

CREATE TRIGGER trg_ai_blood_request_demand_snapshot_no_update_delete
    BEFORE UPDATE OR DELETE
    ON public.ai_blood_request_demand_snapshots
    FOR EACH ROW
    EXECUTE FUNCTION public.prevent_ai_blood_request_demand_snapshot_mutation();

CREATE TRIGGER trg_ai_blood_request_demand_snapshot_no_truncate
    BEFORE TRUNCATE
    ON public.ai_blood_request_demand_snapshots
    FOR EACH STATEMENT
    EXECUTE FUNCTION public.prevent_ai_blood_request_demand_snapshot_mutation();

REVOKE ALL PRIVILEGES
    ON TABLE public.ai_blood_request_demand_snapshots
    FROM PUBLIC, raktsetu;

GRANT SELECT, INSERT
    ON TABLE public.ai_blood_request_demand_snapshots
    TO raktsetu;

REVOKE ALL PRIVILEGES
    ON FUNCTION public.prevent_ai_blood_request_demand_snapshot_mutation()
    FROM PUBLIC, raktsetu;

COMMIT;
