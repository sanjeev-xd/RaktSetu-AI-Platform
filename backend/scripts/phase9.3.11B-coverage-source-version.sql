-- Phase 9.3.11B: source-versioned coverage assessments.
-- NEW additive migration draft. Requires the Phase 9.3.10 assessment table
-- to have been applied first. Do not edit the prior migration if applied.
-- Existing rows receive BLOOD_REQUESTS_V1 through the immutable column default;
-- no assessment rows are updated, deleted, or relabeled by application code.
-- COMPLETE remains blocked by the existing database constraint.
-- Deployment prerequisite: drain old coverage-writing application instances and
-- their in-flight assessment transactions before deploying the new lock-key format.

BEGIN;
SET LOCAL search_path = pg_catalog;

ALTER TABLE public.ai_forecast_week_coverage_assessments
    ADD COLUMN aggregation_source_version VARCHAR(32)
        NOT NULL DEFAULT 'BLOOD_REQUESTS_V1';

ALTER TABLE public.ai_forecast_week_coverage_assessments
    ADD CONSTRAINT ck_ai_forecast_coverage_source_version
        CHECK (aggregation_source_version IN ('BLOOD_REQUESTS_V1', 'DEMAND_SNAPSHOTS_V1'));

-- Keep ix_ai_forecast_coverage_latest and the original five-column unique
-- constraint intact. This index supports latest-row lookup scoped by source.
CREATE INDEX ix_ai_forecast_coverage_source_latest
    ON public.ai_forecast_week_coverage_assessments
       (aggregation_source_version, week_start, coverage_scope, city_key, assessment_sequence);

COMMENT ON COLUMN public.ai_forecast_week_coverage_assessments.aggregation_source_version IS
    'Versioned identity of the facts and semantics reconciled by this assessment. Existing rows default to BLOOD_REQUESTS_V1.';

COMMIT;
