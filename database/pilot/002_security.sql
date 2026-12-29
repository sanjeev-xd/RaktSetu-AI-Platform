-- Included in the guarded migration transaction only.
REVOKE DELETE ON public.users FROM raktsetu_pilot_app;
REVOKE DELETE ON public.donor_profiles FROM raktsetu_pilot_app;
REVOKE UPDATE, DELETE ON public.notification_preferences FROM raktsetu_pilot_app;
GRANT UPDATE (enabled, revision, updated_at) ON public.notification_preferences TO raktsetu_pilot_app;
REVOKE SELECT, UPDATE, DELETE ON public.notification_delivery_receipts FROM raktsetu_pilot_app;
REVOKE INSERT, UPDATE, DELETE ON public.ai_models, public.ai_training_runs,
  public.ai_donor_response_examples, public.ai_blood_request_demand_snapshots,
  public.ai_model_metrics FROM raktsetu_pilot_app;
REVOKE INSERT, UPDATE, DELETE ON public.ai_prediction_logs FROM raktsetu_pilot_app;

CREATE FUNCTION pilot_meta.guard_identity() RETURNS trigger
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
BEGIN
  IF current_user='raktsetu_pilot_app' THEN
    IF TG_OP='INSERT' AND NEW.role='ADMIN' THEN
      RAISE EXCEPTION 'Operator provisioning required' USING ERRCODE='42501';
    ELSIF TG_OP='UPDATE' AND (NEW.role IS DISTINCT FROM OLD.role OR NEW.id IS DISTINCT FROM OLD.id
           OR NEW.email IS DISTINCT FROM OLD.email OR NEW.phone IS DISTINCT FROM OLD.phone) THEN
      RAISE EXCEPTION 'Identity change requires review' USING ERRCODE='42501';
    END IF;
  END IF;
  RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION pilot_meta.guard_identity() FROM PUBLIC;
CREATE TRIGGER pilot_identity BEFORE INSERT OR UPDATE ON public.users
  FOR EACH ROW EXECUTE FUNCTION pilot_meta.guard_identity();

CREATE TABLE pilot_meta.privacy_receipt (
  user_id uuid NOT NULL REFERENCES public.users(id),
  notice_version text NOT NULL CHECK (notice_version='pilot-privacy-v1'),
  accepted_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY(user_id,notice_version)
);
GRANT INSERT(user_id,notice_version) ON pilot_meta.privacy_receipt TO raktsetu_pilot_app;
REVOKE INSERT ON public.pilot_invitation FROM raktsetu_pilot_app;
GRANT INSERT(id,binding_digest,invited_role,issued_by,issued_at,expires_at)
  ON public.pilot_invitation TO raktsetu_pilot_app;
ALTER TABLE public.pilot_invitation ADD CONSTRAINT pilot_invitation_lifetime
  CHECK (expires_at <= issued_at + interval '24 hours');
