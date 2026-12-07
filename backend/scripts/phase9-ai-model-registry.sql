-- Phase 9 AI registry and privacy-limited training data foundations.
-- Additive only: creates new tables, views, and indexes. No existing rows are updated,
-- backfilled, or deleted. This script is for manual review/application; it is not run
-- automatically by the application.

BEGIN;

-- A registry row represents an actual model version. This migration inserts no rows.
CREATE TABLE IF NOT EXISTS ai_models (
    id UUID PRIMARY KEY,
    model_name VARCHAR(120) NOT NULL,
    model_type VARCHAR(40) NOT NULL,
    description VARCHAR(1000),
    model_version VARCHAR(64) NOT NULL,
    framework VARCHAR(80) NOT NULL,
    model_status VARCHAR(20) NOT NULL DEFAULT 'DEVELOPMENT',
    artifact_location VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deployment_timestamp TIMESTAMPTZ,

    CONSTRAINT uq_ai_models_name_version
        UNIQUE (model_name, model_version),
    -- Also supports composite versioned foreign keys from immutable history rows.
    CONSTRAINT uq_ai_models_id_version
        UNIQUE (id, model_version),
    CONSTRAINT ck_ai_models_type
        CHECK (model_type IN ('DONOR_RESPONSE', 'BLOOD_DEMAND')),
    CONSTRAINT ck_ai_models_status
        CHECK (model_status IN ('DEVELOPMENT', 'TRAINING', 'ACTIVE', 'INACTIVE', 'FAILED')),
    CONSTRAINT ck_ai_models_active_has_deployment_time
        CHECK (model_status <> 'ACTIVE' OR deployment_timestamp IS NOT NULL)
);

-- Deployment policy: Spring Boot selects one production model per task type.
-- This permits multiple development/inactive versions and one active version per type.
CREATE UNIQUE INDEX IF NOT EXISTS ux_ai_models_one_active_per_type
    ON ai_models (model_type)
    WHERE model_status = 'ACTIVE';

CREATE INDEX IF NOT EXISTS ix_ai_models_type_status
    ON ai_models (model_type, model_status);


-- Evaluation results are append-only measurements for an exact registered version.
CREATE TABLE IF NOT EXISTS ai_model_metrics (
    id UUID PRIMARY KEY,
    ai_model_id UUID NOT NULL,
    model_version VARCHAR(64) NOT NULL,
    accuracy NUMERIC(8, 7),
    precision_score NUMERIC(8, 7),
    recall_score NUMERIC(8, 7),
    f1_score NUMERIC(8, 7),
    mean_absolute_error NUMERIC(14, 6),
    root_mean_squared_error NUMERIC(14, 6),
    evaluation_dataset_size INTEGER NOT NULL,
    evaluation_timestamp TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_ai_model_metrics_model_version
        FOREIGN KEY (ai_model_id, model_version)
        REFERENCES ai_models (id, model_version) ON DELETE RESTRICT,
    CONSTRAINT ck_ai_model_metrics_accuracy
        CHECK (accuracy IS NULL OR accuracy BETWEEN 0 AND 1),
    CONSTRAINT ck_ai_model_metrics_precision
        CHECK (precision_score IS NULL OR precision_score BETWEEN 0 AND 1),
    CONSTRAINT ck_ai_model_metrics_recall
        CHECK (recall_score IS NULL OR recall_score BETWEEN 0 AND 1),
    CONSTRAINT ck_ai_model_metrics_f1
        CHECK (f1_score IS NULL OR f1_score BETWEEN 0 AND 1),
    CONSTRAINT ck_ai_model_metrics_mae
        CHECK (mean_absolute_error IS NULL OR mean_absolute_error >= 0),
    CONSTRAINT ck_ai_model_metrics_rmse
        CHECK (root_mean_squared_error IS NULL OR root_mean_squared_error >= 0),
    CONSTRAINT ck_ai_model_metrics_dataset_size
        CHECK (evaluation_dataset_size > 0),
    CONSTRAINT ck_ai_model_metrics_has_metric
        CHECK (
            num_nonnulls(
                accuracy,
                precision_score,
                recall_score,
                f1_score,
                mean_absolute_error,
                root_mean_squared_error
            ) > 0
        )
);

CREATE INDEX IF NOT EXISTS ix_ai_model_metrics_model_evaluated
    ON ai_model_metrics (ai_model_id, evaluation_timestamp DESC);


-- Prediction output is constrained to aggregate result fields. Extra JSON keys are
-- rejected, so identifiers, PII, coordinates, and raw feature vectors cannot be stored
-- in prediction_result. input_reference is an opaque random correlation UUID, with no FK.
CREATE TABLE IF NOT EXISTS ai_prediction_logs (
    id UUID PRIMARY KEY,
    ai_model_id UUID NOT NULL,
    model_version VARCHAR(64) NOT NULL,
    prediction_type VARCHAR(40) NOT NULL,
    input_reference UUID NOT NULL,
    prediction_result JSONB NOT NULL,
    confidence NUMERIC(8, 7),
    prediction_timestamp TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_ai_prediction_logs_model_version
        FOREIGN KEY (ai_model_id, model_version)
        REFERENCES ai_models (id, model_version) ON DELETE RESTRICT,
    CONSTRAINT ck_ai_prediction_logs_type
        CHECK (prediction_type IN ('DONOR_RESPONSE', 'BLOOD_DEMAND')),
    CONSTRAINT ck_ai_prediction_logs_confidence
        CHECK (confidence IS NULL OR confidence BETWEEN 0 AND 1),
    CONSTRAINT ck_ai_prediction_logs_result_shape
        CHECK (
            jsonb_typeof(prediction_result) = 'object'
            AND (
                (
                    prediction_type = 'DONOR_RESPONSE'
                    AND prediction_result ?& ARRAY['outcome', 'acceptanceProbability']
                    AND prediction_result - ARRAY['outcome', 'acceptanceProbability']::TEXT[] = '{}'::JSONB
                    AND jsonb_typeof(prediction_result -> 'outcome') = 'string'
                    AND prediction_result ->> 'outcome' IN ('ACCEPTED', 'REJECTED')
                    AND CASE
                        WHEN jsonb_typeof(prediction_result -> 'acceptanceProbability') = 'number'
                        THEN (prediction_result ->> 'acceptanceProbability')::NUMERIC BETWEEN 0 AND 1
                        ELSE FALSE
                    END
                )
                OR
                (
                    prediction_type = 'BLOOD_DEMAND'
                    AND prediction_result ?& ARRAY['forecastUnits', 'horizonDays']
                    AND prediction_result - ARRAY['forecastUnits', 'horizonDays']::TEXT[] = '{}'::JSONB
                    AND CASE
                        WHEN jsonb_typeof(prediction_result -> 'forecastUnits') = 'number'
                        THEN (prediction_result ->> 'forecastUnits')::NUMERIC >= 0
                        ELSE FALSE
                    END
                    AND CASE
                        WHEN jsonb_typeof(prediction_result -> 'horizonDays') = 'number'
                        THEN (prediction_result ->> 'horizonDays')::NUMERIC BETWEEN 1 AND 365
                             AND TRUNC((prediction_result ->> 'horizonDays')::NUMERIC)
                                 = (prediction_result ->> 'horizonDays')::NUMERIC
                        ELSE FALSE
                    END
                )
            )
        )
);

CREATE INDEX IF NOT EXISTS ix_ai_prediction_logs_model_time
    ON ai_prediction_logs (ai_model_id, prediction_timestamp DESC);

CREATE INDEX IF NOT EXISTS ix_ai_prediction_logs_type_time
    ON ai_prediction_logs (prediction_type, prediction_timestamp DESC);


-- One invitation-time feature row per donor contact request. There is deliberately no
-- donor/user ID, name, email, phone, address, city string, coordinate, or exact distance
-- column in this snapshot. The opaque FK is used only to join to the eventual outcome.
-- Existing contact rows receive no snapshot row and are not backfilled.
CREATE TABLE IF NOT EXISTS ai_donor_response_examples (
    id UUID PRIMARY KEY,
    donor_contact_request_id UUID NOT NULL,
    feature_schema_version SMALLINT NOT NULL DEFAULT 1,
    blood_component VARCHAR(20) NOT NULL,
    request_urgency VARCHAR(20) NOT NULL,
    requested_units INTEGER NOT NULL,
    compatibility_category VARCHAR(32) NOT NULL,
    same_city BOOLEAN NOT NULL,
    distance_band VARCHAR(20) NOT NULL,
    invitation_hour_utc SMALLINT NOT NULL,
    invitation_day_of_week_iso SMALLINT NOT NULL,
    prior_accepted_count INTEGER NOT NULL,
    prior_rejected_count INTEGER NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_ai_donor_response_examples_contact
        UNIQUE (donor_contact_request_id),
    CONSTRAINT fk_ai_donor_response_examples_contact
        FOREIGN KEY (donor_contact_request_id)
        REFERENCES donor_contact_requests (id) ON DELETE RESTRICT,
    CONSTRAINT ck_ai_donor_response_examples_schema_version
        CHECK (feature_schema_version = 1),
    -- Values match BloodRequestComponent in Java.
    CONSTRAINT ck_ai_donor_response_examples_component
        CHECK (blood_component IN ('RBC', 'PLASMA', 'PLATELETS')),
    -- Values match BloodRequestUrgency in Java.
    CONSTRAINT ck_ai_donor_response_examples_urgency
        CHECK (request_urgency IN ('ROUTINE', 'URGENT', 'EMERGENCY')),
    CONSTRAINT ck_ai_donor_response_examples_units
        CHECK (requested_units > 0),
    CONSTRAINT ck_ai_donor_response_examples_compatibility
        CHECK (compatibility_category IN ('EXACT', 'COMPATIBLE_ALTERNATIVE')),
    CONSTRAINT ck_ai_donor_response_examples_distance_band
        CHECK (
            distance_band IN (
                'SAME_CITY',
                'LT_10_KM',
                '10_TO_25_KM',
                '25_TO_50_KM',
                '50_TO_100_KM',
                'UNKNOWN'
            )
        ),
    CONSTRAINT ck_ai_donor_response_examples_city_distance
        CHECK (
            (same_city AND distance_band = 'SAME_CITY')
            OR
            (NOT same_city AND distance_band <> 'SAME_CITY')
        ),
    CONSTRAINT ck_ai_donor_response_examples_invitation_hour
        CHECK (invitation_hour_utc BETWEEN 0 AND 23),
    CONSTRAINT ck_ai_donor_response_examples_weekday
        CHECK (invitation_day_of_week_iso BETWEEN 1 AND 7),
    CONSTRAINT ck_ai_donor_response_examples_prior_accepted
        CHECK (prior_accepted_count >= 0),
    CONSTRAINT ck_ai_donor_response_examples_prior_rejected
        CHECK (prior_rejected_count >= 0)
);

CREATE INDEX IF NOT EXISTS ix_ai_donor_response_examples_recorded
    ON ai_donor_response_examples (recorded_at DESC);

-- The existing Java enum and phase6 migration define PENDING, ACCEPTED, REJECTED,
-- COMPLETED. This index supports the filtered training view below.
CREATE INDEX IF NOT EXISTS ix_donor_contact_requests_training_status_created
    ON donor_contact_requests (status, created_at DESC);

-- Training code should read this view, not the raw example table. It admits only valid
-- schema-version-1 snapshots whose terminal response is ACCEPTED or REJECTED. It
-- intentionally excludes PENDING and COMPLETED outcomes, and omits the contact FK.
CREATE OR REPLACE VIEW ai_donor_response_training_examples AS
SELECT
    e.id AS example_id,
    e.feature_schema_version,
    e.blood_component,
    e.request_urgency,
    e.requested_units,
    e.compatibility_category,
    e.same_city,
    e.distance_band,
    e.invitation_hour_utc,
    e.invitation_day_of_week_iso,
    e.prior_accepted_count,
    e.prior_rejected_count,
    c.status AS outcome,
    e.recorded_at
FROM ai_donor_response_examples e
JOIN donor_contact_requests c ON c.id = e.donor_contact_request_id
WHERE e.feature_schema_version = 1
  AND c.status IN ('ACCEPTED', 'REJECTED');


-- Training history stores only aggregate evaluation summaries. The JSON allowlist
-- prevents identifiers, PII, feature vectors, and arbitrary nested payloads here too.
CREATE TABLE IF NOT EXISTS ai_training_runs (
    id UUID PRIMARY KEY,
    ai_model_id UUID NOT NULL,
    model_version VARCHAR(64) NOT NULL,
    training_status VARCHAR(24) NOT NULL,
    dataset_size INTEGER NOT NULL DEFAULT 0,
    training_start_time TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    training_completion_time TIMESTAMPTZ,
    evaluation_summary JSONB,
    error_information VARCHAR(2000),

    CONSTRAINT fk_ai_training_runs_model_version
        FOREIGN KEY (ai_model_id, model_version)
        REFERENCES ai_models (id, model_version) ON DELETE RESTRICT,
    CONSTRAINT ck_ai_training_runs_status
        CHECK (
            training_status IN (
                'TRAINING',
                'SUCCEEDED',
                'INSUFFICIENT_DATA',
                'FAILED',
                'CANCELLED'
            )
        ),
    CONSTRAINT ck_ai_training_runs_dataset_size
        CHECK (dataset_size >= 0),
    CONSTRAINT ck_ai_training_runs_completion_time
        CHECK (
            (training_status = 'TRAINING' AND training_completion_time IS NULL)
            OR
            (
                training_status IN ('SUCCEEDED', 'INSUFFICIENT_DATA', 'FAILED', 'CANCELLED')
                AND training_completion_time IS NOT NULL
            )
        ),
    CONSTRAINT ck_ai_training_runs_success_has_data
        CHECK (training_status <> 'SUCCEEDED' OR dataset_size > 0),
    CONSTRAINT ck_ai_training_runs_failed_has_error
        CHECK (
            training_status <> 'FAILED'
            OR NULLIF(BTRIM(error_information), '') IS NOT NULL
        ),
    CONSTRAINT ck_ai_training_runs_evaluation_summary
        CHECK (
            evaluation_summary IS NULL
            OR (
                jsonb_typeof(evaluation_summary) = 'object'
                AND evaluation_summary - ARRAY[
                    'accuracy', 'precision', 'recall', 'f1Score', 'mae', 'rmse'
                ]::TEXT[] = '{}'::JSONB
                AND evaluation_summary <> '{}'::JSONB
                AND (
                    NOT (evaluation_summary ? 'accuracy')
                    OR (
                        jsonb_typeof(evaluation_summary -> 'accuracy') = 'number'
                        AND CASE
                            WHEN jsonb_typeof(evaluation_summary -> 'accuracy') = 'number'
                            THEN (evaluation_summary ->> 'accuracy')::NUMERIC BETWEEN 0 AND 1
                            ELSE FALSE
                        END
                    )
                )
                AND (
                    NOT (evaluation_summary ? 'precision')
                    OR (
                        jsonb_typeof(evaluation_summary -> 'precision') = 'number'
                        AND CASE
                            WHEN jsonb_typeof(evaluation_summary -> 'precision') = 'number'
                            THEN (evaluation_summary ->> 'precision')::NUMERIC BETWEEN 0 AND 1
                            ELSE FALSE
                        END
                    )
                )
                AND (
                    NOT (evaluation_summary ? 'recall')
                    OR (
                        jsonb_typeof(evaluation_summary -> 'recall') = 'number'
                        AND CASE
                            WHEN jsonb_typeof(evaluation_summary -> 'recall') = 'number'
                            THEN (evaluation_summary ->> 'recall')::NUMERIC BETWEEN 0 AND 1
                            ELSE FALSE
                        END
                    )
                )
                AND (
                    NOT (evaluation_summary ? 'f1Score')
                    OR (
                        jsonb_typeof(evaluation_summary -> 'f1Score') = 'number'
                        AND CASE
                            WHEN jsonb_typeof(evaluation_summary -> 'f1Score') = 'number'
                            THEN (evaluation_summary ->> 'f1Score')::NUMERIC BETWEEN 0 AND 1
                            ELSE FALSE
                        END
                    )
                )
                AND (
                    NOT (evaluation_summary ? 'mae')
                    OR (
                        jsonb_typeof(evaluation_summary -> 'mae') = 'number'
                        AND CASE
                            WHEN jsonb_typeof(evaluation_summary -> 'mae') = 'number'
                            THEN (evaluation_summary ->> 'mae')::NUMERIC >= 0
                            ELSE FALSE
                        END
                    )
                )
                AND (
                    NOT (evaluation_summary ? 'rmse')
                    OR (
                        jsonb_typeof(evaluation_summary -> 'rmse') = 'number'
                        AND CASE
                            WHEN jsonb_typeof(evaluation_summary -> 'rmse') = 'number'
                            THEN (evaluation_summary ->> 'rmse')::NUMERIC >= 0
                            ELSE FALSE
                        END
                    )
                )
            )
        )
);

CREATE INDEX IF NOT EXISTS ix_ai_training_runs_model_started
    ON ai_training_runs (ai_model_id, training_start_time DESC);

CREATE INDEX IF NOT EXISTS ix_ai_training_runs_status_started
    ON ai_training_runs (training_status, training_start_time DESC);

COMMIT;
