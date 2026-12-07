CREATE FUNCTION public.guard_blood_assistance_decision() RETURNS trigger
LANGUAGE plpgsql SET search_path = pg_catalog AS $body$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.state <> 'PENDING_VERIFICATION' OR NEW.revision <> 1 THEN
            RAISE EXCEPTION 'Assistance must start pending' USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;
    IF OLD.state <> 'PENDING_VERIFICATION'
       OR NEW.state NOT IN ('APPROVED','REJECTED')
       OR NEW.revision <> OLD.revision + 1
       OR (to_jsonb(NEW) - ARRAY['state','revision','official_request_id','decided_by','decided_at','rejection_reason'])
          IS DISTINCT FROM
          (to_jsonb(OLD) - ARRAY['state','revision','official_request_id','decided_by','decided_at','rejection_reason'])
       OR NOT EXISTS (SELECT FROM public.hospital_profiles h
                      WHERE h.id = NEW.hospital_id AND h.user_id = NEW.decided_by)
       OR (NEW.state = 'APPROVED' AND NOT EXISTS (SELECT FROM public.blood_requests r
                    WHERE r.id = NEW.official_request_id AND r.hospital_profile_id = NEW.hospital_id)) THEN
        RAISE EXCEPTION 'Invalid assistance decision' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$body$;
REVOKE ALL ON FUNCTION public.guard_blood_assistance_decision() FROM PUBLIC;
CREATE TRIGGER assistance_decision_guard BEFORE INSERT OR UPDATE ON public.public_blood_assistance_requests
FOR EACH ROW EXECUTE FUNCTION public.guard_blood_assistance_decision();
