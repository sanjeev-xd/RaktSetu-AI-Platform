REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO raktsetu_persistent_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO raktsetu_persistent_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO raktsetu_persistent_app;

REVOKE UPDATE, DELETE ON public.donor_reward_events, public.blood_request_releases,
    public.blood_request_release_lines, public.blood_bank_request_assignment_events,
    public.blood_bank_donation_intake, public.admin_audit_logs FROM raktsetu_persistent_app;
REVOKE UPDATE, DELETE ON public.blood_bank_request_assignments FROM raktsetu_persistent_app;
GRANT UPDATE (status, updated_at, responded_at, closed_at, fulfilled_at, version)
    ON public.blood_bank_request_assignments TO raktsetu_persistent_app;
REVOKE UPDATE, DELETE ON public.account_deletion_requests FROM raktsetu_persistent_app;
GRANT UPDATE (state, updated_at, recovery_deadline, reviewed_by, review_reason, revision)
    ON public.account_deletion_requests TO raktsetu_persistent_app;
REVOKE SELECT, UPDATE, DELETE ON public.account_lifecycle_events FROM raktsetu_persistent_app;
REVOKE UPDATE, DELETE ON public.public_blood_assistance_participation FROM raktsetu_persistent_app;
GRANT UPDATE (participating) ON public.public_blood_assistance_participation TO raktsetu_persistent_app;
REVOKE INSERT, UPDATE, DELETE ON public.public_blood_assistance_requests FROM raktsetu_persistent_app;
GRANT INSERT (id, hospital_id, city, blood_group, component, units, reported_urgency, encrypted_contact,
    submission_digest, payload_fingerprint, tracking_digest, tracking_key_version, tracking_expires_at,
    submitted_at) ON public.public_blood_assistance_requests TO raktsetu_persistent_app;
GRANT UPDATE (state, revision, official_request_id, decided_by, decided_at, rejection_reason)
    ON public.public_blood_assistance_requests TO raktsetu_persistent_app;
REVOKE SELECT, UPDATE, DELETE ON public.public_blood_assistance_events FROM raktsetu_persistent_app;
REVOKE ALL ON FUNCTION public.guard_donor_reward_event() FROM PUBLIC;
REVOKE ALL ON FUNCTION public.guard_blood_assistance_decision() FROM PUBLIC;
