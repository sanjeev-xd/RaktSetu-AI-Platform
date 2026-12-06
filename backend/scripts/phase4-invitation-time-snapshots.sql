-- Phase 4: preserve donor response labels independently of invitation lifecycle status.
-- Additive only: no existing rows are backfilled and no application data is deleted.
BEGIN;

ALTER TABLE ai_donor_response_examples
    ADD COLUMN IF NOT EXISTS response_outcome VARCHAR(20);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'ck_ai_donor_response_examples_outcome'
          AND conrelid = 'ai_donor_response_examples'::regclass
    ) THEN
        ALTER TABLE ai_donor_response_examples
            ADD CONSTRAINT ck_ai_donor_response_examples_outcome
            CHECK (response_outcome IS NULL OR response_outcome IN ('ACCEPTED', 'REJECTED'));
    END IF;
END;
$$;

-- Existing contacts are legacy invitations and remain response-capable without snapshots.
ALTER TABLE donor_contact_requests
    ADD COLUMN IF NOT EXISTS phase4_snapshot_required BOOLEAN NOT NULL DEFAULT FALSE;

-- Keep the view's established column order and aliases. Labels now survive COMPLETED.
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
    e.response_outcome AS outcome,
    e.recorded_at
FROM ai_donor_response_examples e
JOIN donor_contact_requests c ON c.id = e.donor_contact_request_id
WHERE e.feature_schema_version = 1
  AND e.response_outcome IN ('ACCEPTED', 'REJECTED');

COMMIT;
