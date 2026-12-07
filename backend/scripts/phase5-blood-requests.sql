-- Additive Phase 5.1 migration. Creates persistent blood request storage only.
-- No existing tables, users, or profiles are modified or deleted.

CREATE TABLE IF NOT EXISTS blood_requests (
    id UUID PRIMARY KEY,
    request_code VARCHAR(12) NOT NULL,
    hospital_profile_id UUID NOT NULL REFERENCES hospital_profiles(id) ON DELETE RESTRICT,
    blood_group VARCHAR(20) NOT NULL CHECK (blood_group IN (
        'O_NEGATIVE', 'O_POSITIVE', 'A_NEGATIVE', 'A_POSITIVE',
        'B_NEGATIVE', 'B_POSITIVE', 'AB_NEGATIVE', 'AB_POSITIVE'
    )),
    component VARCHAR(20) NOT NULL CHECK (component IN ('RBC', 'PLASMA', 'PLATELETS')),
    units INTEGER NOT NULL CHECK (units > 0),
    urgency VARCHAR(20) NOT NULL CHECK (urgency IN ('ROUTINE', 'URGENT', 'EMERGENCY')),
    hospital_name VARCHAR(160) NOT NULL,
    city VARCHAR(100) NOT NULL,
    latitude DOUBLE PRECISION NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    longitude DOUBLE PRECISION NOT NULL CHECK (longitude BETWEEN -180 AND 180),
    status VARCHAR(20) NOT NULL DEFAULT 'CREATED' CHECK (status IN ('CREATED', 'CANCELLED')),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    cancelled_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uk_blood_requests_request_code UNIQUE (request_code),
    CONSTRAINT ck_blood_requests_request_code CHECK (request_code ~ '^REQ-[A-F0-9]{8}$'),
    CONSTRAINT ck_blood_requests_cancelled_at CHECK
        ((status = 'CANCELLED') = (cancelled_at IS NOT NULL))
);

CREATE INDEX IF NOT EXISTS ix_blood_requests_hospital_created
    ON blood_requests (hospital_profile_id, created_at);
