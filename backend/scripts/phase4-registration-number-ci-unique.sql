-- Add concurrency-safe, case-insensitive registration-number uniqueness.
-- Run only after reviewing the preflight queries in README.md.
-- The transaction aborts before DDL if conflicting existing values are present.

BEGIN;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM hospital_profiles
        GROUP BY lower(btrim(registration_number))
        HAVING count(*) > 1
    ) THEN
        RAISE EXCEPTION 'Duplicate case-insensitive hospital registration numbers exist; resolve them before migration';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM blood_bank_profiles
        GROUP BY lower(btrim(registration_number))
        HAVING count(*) > 1
    ) THEN
        RAISE EXCEPTION 'Duplicate case-insensitive blood-bank registration numbers exist; resolve them before migration';
    END IF;
END
$$;

ALTER TABLE hospital_profiles
    ADD COLUMN IF NOT EXISTS registration_number_normalized VARCHAR(50);
UPDATE hospital_profiles
SET registration_number_normalized = lower(btrim(registration_number))
WHERE registration_number_normalized IS DISTINCT FROM lower(btrim(registration_number));
ALTER TABLE hospital_profiles
    ALTER COLUMN registration_number_normalized SET NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uk_hospital_registration_number_ci
    ON hospital_profiles (registration_number_normalized);

ALTER TABLE blood_bank_profiles
    ADD COLUMN IF NOT EXISTS registration_number_normalized VARCHAR(50);
UPDATE blood_bank_profiles
SET registration_number_normalized = lower(btrim(registration_number))
WHERE registration_number_normalized IS DISTINCT FROM lower(btrim(registration_number));
ALTER TABLE blood_bank_profiles
    ALTER COLUMN registration_number_normalized SET NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uk_blood_bank_registration_number_ci
    ON blood_bank_profiles (registration_number_normalized);

COMMIT;
