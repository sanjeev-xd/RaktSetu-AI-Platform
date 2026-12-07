-- Corrected, role-separated Phase 9.3.11B draft.
-- MUST run after phase9.3.10-coverage-assessments-role-separated.sql.
-- Requires the base assessment table to be owned by raktsetu_schema_owner.
-- Existing rows receive BLOOD_REQUESTS_V1 through the column default; no row
-- is updated, relabeled, deleted, or backfilled by application code.
-- COMPLETE remains blocked by the base migration's existing CHECK constraint.
-- Drain all older assessment-writing application instances and in-flight
-- transactions before deploying source-qualified advisory-lock writers.
--
-- Preconditions managed separately by an authorized DBA:
--   * raktsetu_migrator can SET ROLE raktsetu_schema_owner.
--   * raktsetu_schema_owner has USAGE and temporary CREATE on public for this
--     migration (CREATE is needed for the new index); revoke temporary CREATE
--     after this migration completes.
--   * Do not change ownership of the existing application tables or view.
--
-- No application ACL changes are needed here. The base migration grants only
-- direct SELECT and INSERT on the assessment table to raktsetu. No application
-- UPDATE, DELETE, TRUNCATE, TRIGGER, ownership, or sequence privileges are
-- granted by this source-version migration.

BEGIN;
SET LOCAL ROLE raktsetu_schema_owner;
SET LOCAL search_path = pg_catalog;

ALTER TABLE public.ai_forecast_week_coverage_assessments
    ADD COLUMN aggregation_source_version VARCHAR(32)
        NOT NULL DEFAULT 'BLOOD_REQUESTS_V1';

ALTER TABLE public.ai_forecast_week_coverage_assessments
    ADD CONSTRAINT ck_ai_forecast_coverage_source_version
        CHECK (aggregation_source_version IN ('BLOOD_REQUESTS_V1', 'DEMAND_SNAPSHOTS_V1'));

-- Preserve the original latest index and the original five-column unique key.
-- PostgreSQL places an index in its parent table's schema; the table is
-- explicitly public-qualified (index names themselves are not schema-qualified).
CREATE INDEX ix_ai_forecast_coverage_source_latest
    ON public.ai_forecast_week_coverage_assessments
       (aggregation_source_version, week_start, coverage_scope, city_key, assessment_sequence);

COMMENT ON COLUMN public.ai_forecast_week_coverage_assessments.aggregation_source_version IS
    'Versioned identity of the facts and semantics reconciled by this assessment. Existing rows default to BLOOD_REQUESTS_V1.';

COMMIT;
