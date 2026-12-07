-- Additive donor-management migration. Preserves all existing users, profiles, requests and inventory.
ALTER TABLE donor_profiles ADD COLUMN IF NOT EXISTS address VARCHAR(300);

CREATE TABLE IF NOT EXISTS donor_contact_requests (
    id UUID PRIMARY KEY,
    blood_request_id UUID NOT NULL REFERENCES blood_requests(id) ON DELETE RESTRICT,
    donor_profile_id UUID NOT NULL REFERENCES donor_profiles(id) ON DELETE RESTRICT,
    status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED', 'COMPLETED')),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    responded_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uk_donor_contact_request_pair UNIQUE (blood_request_id, donor_profile_id),
    CONSTRAINT ck_donor_contact_request_response_time CHECK
        ((status = 'PENDING') = (responded_at IS NULL)),
    CONSTRAINT ck_donor_contact_request_completion_time CHECK
        ((status = 'COMPLETED') = (completed_at IS NOT NULL))
);

CREATE INDEX IF NOT EXISTS ix_donor_contact_request_donor_status
    ON donor_contact_requests (donor_profile_id, status, created_at DESC);
CREATE INDEX IF NOT EXISTS ix_donor_contact_request_blood_request
    ON donor_contact_requests (blood_request_id, created_at DESC);
