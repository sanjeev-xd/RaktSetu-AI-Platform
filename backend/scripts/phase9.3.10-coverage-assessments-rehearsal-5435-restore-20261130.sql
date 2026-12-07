-- DRAFT ONLY — target-specific 127.0.0.1:5435 restore rehearsal copy.
-- Original migration remains unchanged; exact target guard runs before SET ROLE or DDL.
-- Corrected, role-separated Phase 9.3.10 draft.
-- Apply before phase9.3.11B-coverage-source-version-rehearsal-5435-restore-20261130.sql.
-- This is additive: it creates one new table, one index, one trigger function,
-- and two append-only triggers. It does not alter or backfill existing data.
--
-- Ownership model: run as raktsetu_migrator, which must be able to SET ROLE
-- raktsetu_schema_owner. SET LOCAL ROLE makes the new table and function owned
-- by raktsetu_schema_owner. Existing application object ownership is untouched.
-- The application role raktsetu is not made owner of this table or function.
--
-- Preconditions managed separately by an authorized DBA (no role or schema
-- grants are created by this draft):
--   * raktsetu_schema_owner is NOLOGIN and has USAGE on schema public.
--   * raktsetu_schema_owner has temporary CREATE on public for this migration
--     and the immediately following source-version migration; revoke CREATE
--     after both migrations complete.
--   * raktsetu_migrator has a SET-capable membership in raktsetu_schema_owner;
--     raktsetu has no direct or inherited SET path to that role.
--   * raktsetu already has USAGE on public. Preserve existing schema ACLs;
--     if it does not, an authorized DBA must separately grant USAGE.
--   * No REFERENCES privilege is required by this coverage migration.
--
-- COMPLETE remains blocked until a separately reviewed trusted evidence
-- verifier exists. A non-empty evidence reference is not proof of reconciliation.
-- Rollback guidance: application rollback may leave this additive schema in
-- place. Do not automatically drop the table or delete assessment history.
-- Any future schema removal requires separate approval and an archival plan.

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

CREATE TABLE public.ai_forecast_week_coverage_assessments (
    assessment_id UUID NOT NULL,
    assessment_sequence BIGINT GENERATED ALWAYS AS IDENTITY NOT NULL,
    week_start DATE NOT NULL,
    coverage_scope VARCHAR(16) NOT NULL,
    city_key VARCHAR(100) NOT NULL DEFAULT '',
    coverage_status VARCHAR(12) NOT NULL,
    coverage_basis VARCHAR(32) NOT NULL,
    covered_from_local TIMESTAMP WITHOUT TIME ZONE,
    covered_to_local TIMESTAMP WITHOUT TIME ZONE,
    assessed_by VARCHAR(160) NOT NULL,
    evidence_reference VARCHAR(500),
    notes TEXT,
    assessed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_ai_forecast_week_coverage_assessments
        PRIMARY KEY (assessment_id),
    CONSTRAINT uq_ai_forecast_week_coverage_sequence
        UNIQUE (assessment_sequence),
    -- Preserved for the approved future snapshot composite foreign key.
    CONSTRAINT uq_ai_forecast_week_coverage_reference
        UNIQUE (assessment_sequence, week_start, coverage_scope, city_key, coverage_status),

    CONSTRAINT ck_ai_forecast_coverage_scope
        CHECK (coverage_scope IN ('PLATFORM', 'CITY')),
    CONSTRAINT ck_ai_forecast_coverage_week_start_monday
        CHECK (EXTRACT(ISODOW FROM week_start) = 1),
    CONSTRAINT ck_ai_forecast_coverage_status
        CHECK (coverage_status IN ('COMPLETE', 'INCOMPLETE', 'UNKNOWN')),
    CONSTRAINT ck_ai_forecast_coverage_basis
        CHECK (coverage_basis IN ('SOURCE_RECONCILIATION', 'KNOWN_GAP', 'NOT_ASSESSED')),
    CONSTRAINT ck_ai_forecast_coverage_assessed_by_nonempty
        CHECK (NULLIF(BTRIM(assessed_by), '') IS NOT NULL),
    CONSTRAINT ck_ai_forecast_coverage_notes_length
        CHECK (notes IS NULL OR char_length(notes) <= 2000),
    CONSTRAINT ck_ai_forecast_coverage_city_scope
        CHECK (
            (coverage_scope = 'PLATFORM' AND city_key = '')
            OR
            (
                coverage_scope = 'CITY'
                AND city_key <> ''
                AND city_key = BTRIM(city_key)
                AND city_key NOT LIKE '%  %'
                AND city_key !~ '[[:cntrl:]]'
            )
        ),
    -- The evidence token must contain non-whitespace characters; it is not
    -- independently verified by this constraint.
    CONSTRAINT ck_ai_forecast_coverage_reconciliation_evidence
        CHECK (
            coverage_basis <> 'SOURCE_RECONCILIATION'
            OR (
                evidence_reference IS NOT NULL
                AND evidence_reference !~ '^[[:space:]]*$'
            )
        ),
    CONSTRAINT ck_ai_forecast_coverage_status_window
        CHECK (
            (
                coverage_status = 'COMPLETE'
                AND coverage_basis = 'SOURCE_RECONCILIATION'
                AND NULLIF(BTRIM(evidence_reference), '') IS NOT NULL
                AND covered_from_local = CAST(week_start AS TIMESTAMP WITHOUT TIME ZONE)
                AND covered_to_local = CAST(week_start + 7 AS TIMESTAMP WITHOUT TIME ZONE)
            )
            OR
            (
                coverage_status = 'INCOMPLETE'
                AND coverage_basis IN ('KNOWN_GAP', 'SOURCE_RECONCILIATION')
                AND (
                    (covered_from_local IS NULL AND covered_to_local IS NULL)
                    OR
                    (
                        covered_from_local IS NOT NULL
                        AND covered_to_local IS NOT NULL
                        AND covered_from_local >= CAST(week_start AS TIMESTAMP WITHOUT TIME ZONE)
                        AND covered_to_local <= CAST(week_start + 7 AS TIMESTAMP WITHOUT TIME ZONE)
                        AND covered_from_local < covered_to_local
                        AND NOT (
                            covered_from_local = CAST(week_start AS TIMESTAMP WITHOUT TIME ZONE)
                            AND covered_to_local = CAST(week_start + 7 AS TIMESTAMP WITHOUT TIME ZONE)
                        )
                    )
                )
            )
            OR
            (
                coverage_status = 'UNKNOWN'
                AND coverage_basis = 'NOT_ASSESSED'
                AND covered_from_local IS NULL
                AND covered_to_local IS NULL
            )
        ),
    -- Fail closed while no trusted evidence-verification mechanism exists.
    CONSTRAINT ck_ai_forecast_coverage_complete_requires_verifier
        CHECK (coverage_status <> 'COMPLETE')
);

-- PostgreSQL places an index in its parent table's schema; the table is
-- explicitly public-qualified (index names themselves are not schema-qualified).
CREATE INDEX ix_ai_forecast_coverage_latest
    ON public.ai_forecast_week_coverage_assessments
       (week_start, coverage_scope, city_key, assessment_sequence);

COMMENT ON COLUMN public.ai_forecast_week_coverage_assessments.week_start IS
    'Monday date identifying the calendar week in Asia/Kolkata local time.';
COMMENT ON COLUMN public.ai_forecast_week_coverage_assessments.covered_from_local IS
    'Local wall-clock lower bound in Asia/Kolkata; not an instant or UTC timestamp.';
COMMENT ON COLUMN public.ai_forecast_week_coverage_assessments.covered_to_local IS
    'Local wall-clock exclusive upper bound in Asia/Kolkata; full weeks end the following Monday at 00:00.';
COMMENT ON COLUMN public.ai_forecast_week_coverage_assessments.evidence_reference IS
    'Opaque reference to reconciliation evidence. A non-empty value alone is not verified evidence.';
COMMENT ON TABLE public.ai_forecast_week_coverage_assessments IS
    'Append-only history of weekly coverage assessments. Missing coverage remains UNKNOWN and is never zero-filled.';

CREATE FUNCTION public.prevent_ai_forecast_week_coverage_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog
AS $$
BEGIN
    RAISE EXCEPTION USING
        ERRCODE = '55000',
        MESSAGE = 'AI forecast coverage assessment history is append-only';
END;
$$;

CREATE TRIGGER trg_ai_forecast_week_coverage_no_update_delete
    BEFORE UPDATE OR DELETE ON public.ai_forecast_week_coverage_assessments
    FOR EACH ROW
    EXECUTE FUNCTION public.prevent_ai_forecast_week_coverage_mutation();

CREATE TRIGGER trg_ai_forecast_week_coverage_no_truncate
    BEFORE TRUNCATE ON public.ai_forecast_week_coverage_assessments
    FOR EACH STATEMENT
    EXECUTE FUNCTION public.prevent_ai_forecast_week_coverage_mutation();

-- Remove default PUBLIC function execution and direct application table ACLs,
-- then grant only the application's required table operations. These ACL
-- statements do not neutralize privileges inherited through other roles;
-- verify effective privileges separately before deployment.
REVOKE ALL ON FUNCTION public.prevent_ai_forecast_week_coverage_mutation() FROM PUBLIC;
REVOKE ALL ON FUNCTION public.prevent_ai_forecast_week_coverage_mutation() FROM raktsetu;
REVOKE ALL ON TABLE public.ai_forecast_week_coverage_assessments FROM PUBLIC;
REVOKE ALL ON TABLE public.ai_forecast_week_coverage_assessments FROM raktsetu;
GRANT SELECT, INSERT ON TABLE public.ai_forecast_week_coverage_assessments TO raktsetu;

-- No sequence privilege is granted here. Verify identity-generated INSERT
-- behavior using the actual application role in the isolated PostgreSQL test
-- environment; add a narrowly scoped sequence grant only if that test proves
-- it is required and a separately reviewed correction approves it.

COMMIT;
