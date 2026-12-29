-- Applied only to the empty pilot schema or a disposable regression cluster.
ALTER TABLE public.donor_profiles RENAME CONSTRAINT donor_profiles_verification_status_check
    TO ck_donor_profiles_verification_status;
ALTER TABLE public.donor_profiles
    ADD CONSTRAINT ck_donor_profiles_review_revision CHECK (review_revision > 0),
    ADD CONSTRAINT ck_donor_profiles_rejection_reason CHECK (
       CASE WHEN verification_status = 'REJECTED'
            THEN rejection_reason IS NOT NULL AND rejection_reason ~ '[^[:space:]]'
            ELSE rejection_reason IS NULL END);
CREATE INDEX ix_donor_profiles_verification_status_created
    ON public.donor_profiles (verification_status, created_at);
ALTER TABLE public.notification_preferences
    ADD CONSTRAINT ck_notification_channel CHECK (channel = 'IN_APP');
ALTER TABLE public.account_security_state
    ADD CONSTRAINT ck_account_security_version CHECK (authentication_version >= 2);
REVOKE UPDATE, DELETE ON public.account_security_state FROM raktsetu_pilot_app;
GRANT UPDATE (authentication_version, updated_at) ON public.account_security_state TO raktsetu_pilot_app;

CREATE UNIQUE INDEX uq_active_account_deletion ON public.account_deletion_requests(user_id)
    WHERE state IN ('PENDING_REVIEW','RECOVERY_PERIOD','RETENTION_HOLD');
CREATE FUNCTION public.guard_pilot_deletion() RETURNS trigger
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
BEGIN
    IF TG_OP='INSERT' THEN
        IF NEW.revision=1 AND (
            (NEW.role='DONOR' AND NEW.state='RECOVERY_PERIOD' AND NEW.recovery_deadline > NEW.requested_at)
            OR (NEW.role IN ('HOSPITAL','BLOOD_BANK') AND NEW.state='PENDING_REVIEW'
                AND NEW.recovery_deadline IS NULL)) THEN
            RETURN NEW;
        END IF;
    ELSIF NEW.revision=OLD.revision+1 AND NEW.updated_at >= OLD.updated_at THEN
        IF OLD.state='PENDING_REVIEW' AND (
            (NEW.state IN ('CANCELLED','REJECTED') AND NEW.recovery_deadline IS NULL)
            OR (NEW.state='RECOVERY_PERIOD' AND NEW.recovery_deadline > NEW.updated_at)) THEN
            RETURN NEW;
        END IF;
        IF OLD.state='RECOVERY_PERIOD' AND NEW.state='RECOVERED'
           AND NEW.recovery_deadline=OLD.recovery_deadline
           AND NEW.updated_at < OLD.recovery_deadline AND clock_timestamp() < OLD.recovery_deadline THEN
            RETURN NEW;
        END IF;
    END IF;
    RAISE EXCEPTION 'Invalid account lifecycle transition' USING ERRCODE='23514';
END $$;
CREATE TRIGGER pilot_deletion BEFORE INSERT OR UPDATE ON public.account_deletion_requests
    FOR EACH ROW EXECUTE FUNCTION public.guard_pilot_deletion();
REVOKE ALL ON FUNCTION public.guard_pilot_deletion() FROM PUBLIC;
