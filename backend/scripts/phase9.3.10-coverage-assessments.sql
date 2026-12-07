-- Proposed Phase 9.3.10 coverage-assessment schema.
-- Additive only: creates a new table, indexes, and append-only triggers.
-- Does not alter, backfill, or delete existing application data.
-- COMPLETE rows remain database-blocked until a trusted evidence-verification
-- mechanism is implemented and separately reviewed. A reference string alone
-- is not proof that source reconciliation occurred.
-- Rollback guidance: an application rollback may leave this additive schema in place.
-- Do not automatically drop this assessment table or delete assessment history.
-- Any future schema removal requires separate approval and an archival/retention plan.

BEGIN;

CREATE TABLE ai_forecast_week_coverage_assessments (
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
    -- Future immutable forecast snapshots reference the exact assessed key.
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

    -- Reconciliation references are required for every SOURCE_RECONCILIATION
    -- assessment, but this constraint does not claim to verify the referenced evidence.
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

    -- Fail closed while no trusted evidence verifier exists. Replace this
    -- gate only in a separately reviewed migration that binds COMPLETE to
    -- verifiable evidence, not merely to a caller-supplied string.
    CONSTRAINT ck_ai_forecast_coverage_complete_requires_verifier
        CHECK (coverage_status <> 'COMPLETE')
);

-- Supports the repository's latest assessment lookup by week/scope/city and
-- descending assessment_sequence. PostgreSQL can scan this B-tree backward.
CREATE INDEX ix_ai_forecast_coverage_latest
    ON ai_forecast_week_coverage_assessments
       (week_start, coverage_scope, city_key, assessment_sequence);

COMMENT ON COLUMN ai_forecast_week_coverage_assessments.week_start IS
    'Monday date identifying the calendar week in Asia/Kolkata local time.';
COMMENT ON COLUMN ai_forecast_week_coverage_assessments.covered_from_local IS
    'Local wall-clock lower bound in Asia/Kolkata; not an instant or UTC timestamp.';
COMMENT ON COLUMN ai_forecast_week_coverage_assessments.covered_to_local IS
    'Local wall-clock exclusive upper bound in Asia/Kolkata; full weeks end the following Monday at 00:00.';
COMMENT ON COLUMN ai_forecast_week_coverage_assessments.evidence_reference IS
    'Opaque reference to reconciliation evidence. A non-empty value alone is not verified evidence.';
COMMENT ON TABLE ai_forecast_week_coverage_assessments IS
    'Append-only history of weekly coverage assessments. Missing coverage remains UNKNOWN and is never zero-filled.';

CREATE FUNCTION prevent_ai_forecast_week_coverage_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION USING
        ERRCODE = '55000',
        MESSAGE = 'AI forecast coverage assessment history is append-only';
END;
$$;

CREATE TRIGGER trg_ai_forecast_week_coverage_no_update_delete
    BEFORE UPDATE OR DELETE ON ai_forecast_week_coverage_assessments
    FOR EACH ROW
    EXECUTE FUNCTION prevent_ai_forecast_week_coverage_mutation();

CREATE TRIGGER trg_ai_forecast_week_coverage_no_truncate
    BEFORE TRUNCATE ON ai_forecast_week_coverage_assessments
    FOR EACH STATEMENT
    EXECUTE FUNCTION prevent_ai_forecast_week_coverage_mutation();

COMMIT;
