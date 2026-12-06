-- Additive Phase 8 changes. Existing application and workflow data are preserved.
ALTER TABLE hospital_profiles ADD COLUMN IF NOT EXISTS verification_status VARCHAR(20);
UPDATE hospital_profiles SET verification_status = CASE WHEN verified THEN 'APPROVED' ELSE 'PENDING' END
    WHERE verification_status IS NULL;
ALTER TABLE hospital_profiles ALTER COLUMN verification_status SET NOT NULL;
ALTER TABLE hospital_profiles ADD COLUMN IF NOT EXISTS rejection_reason VARCHAR(500);

ALTER TABLE blood_bank_profiles ADD COLUMN IF NOT EXISTS verification_status VARCHAR(20);
UPDATE blood_bank_profiles SET verification_status = CASE WHEN verified THEN 'APPROVED' ELSE 'PENDING' END
    WHERE verification_status IS NULL;
ALTER TABLE blood_bank_profiles ALTER COLUMN verification_status SET NOT NULL;
ALTER TABLE blood_bank_profiles ADD COLUMN IF NOT EXISTS rejection_reason VARCHAR(500);

CREATE TABLE IF NOT EXISTS admin_audit_logs (
    id UUID PRIMARY KEY,
    admin_user_id UUID NOT NULL REFERENCES users(id),
    action VARCHAR(100) NOT NULL,
    target_entity_type VARCHAR(50) NOT NULL,
    target_entity_id VARCHAR(100) NOT NULL,
    action_timestamp TIMESTAMPTZ NOT NULL,
    action_result VARCHAR(20) NOT NULL,
    reason VARCHAR(500),
    metadata VARCHAR(1000)
);
CREATE INDEX IF NOT EXISTS ix_admin_audit_logs_timestamp ON admin_audit_logs (action_timestamp DESC);
CREATE INDEX IF NOT EXISTS ix_admin_audit_logs_admin_timestamp ON admin_audit_logs (admin_user_id, action_timestamp DESC);
CREATE INDEX IF NOT EXISTS ix_admin_audit_logs_target ON admin_audit_logs (target_entity_type, target_entity_id);
