--
-- PostgreSQL database dump
--


-- Dumped from database version 18.6
-- Dumped by pg_dump version 18.6

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET transaction_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

--
-- Name: pgcrypto; Type: EXTENSION; Schema: -; Owner: -
--

CREATE EXTENSION IF NOT EXISTS pgcrypto WITH SCHEMA public;


--
-- Name: guard_blood_assistance_decision(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.guard_blood_assistance_decision() RETURNS trigger
    LANGUAGE plpgsql
    SET search_path TO 'pg_catalog'
    AS $$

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

$$;


--
-- Name: guard_donor_reward_event(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.guard_donor_reward_event() RETURNS trigger
    LANGUAGE plpgsql
    SET search_path TO 'pg_catalog'
    AS $$

BEGIN

    IF TG_OP <> 'INSERT' THEN

        RAISE EXCEPTION 'Donor reward events are append-only';

    END IF;

    IF NEW.kind = 'BENEFIT' THEN

        -- The query after this lock needs a fresh snapshot of committed ledger rows.

        IF current_setting('transaction_isolation') <> 'read committed' THEN

            RAISE EXCEPTION 'Benefit issuance requires READ COMMITTED' USING ERRCODE = '25000';

        END IF;

        PERFORM 1 FROM public.donor_profiles WHERE id = NEW.donor_profile_id FOR NO KEY UPDATE;

    END IF;

    IF NOT EXISTS (

        SELECT FROM public.donor_contact_requests c

        JOIN public.blood_requests r ON r.id = c.blood_request_id

        JOIN public.hospital_profiles h ON h.id = r.hospital_profile_id

        JOIN public.donor_profiles d ON d.id = c.donor_profile_id

        WHERE c.id = NEW.contact_id AND c.status = 'COMPLETED' AND c.completed_at = NEW.issued_at

          AND NEW.donation_date = (c.completed_at AT TIME ZONE 'Asia/Kolkata')::date

          AND EXISTS (SELECT FROM public.donor_profile_donation_dates history

                      WHERE history.donor_profile_id = c.donor_profile_id AND history.donation_date = NEW.donation_date)

          AND r.status <> 'CANCELLED'

          AND d.id = NEW.donor_profile_id AND d.verification_status = 'APPROVED'

          AND h.user_id = NEW.actor_user_id AND h.verified

    ) THEN

        RAISE EXCEPTION 'Reward requires an approved donor and an authorized completion with its recorded donation date';

    END IF;

    IF NEW.kind = 'BENEFIT' AND EXISTS (

        SELECT FROM public.donor_reward_events prior

        WHERE prior.donor_profile_id = NEW.donor_profile_id AND prior.kind = 'BENEFIT'

          AND prior.contact_id <> NEW.contact_id

          AND prior.issued_at < NEW.expires_at AND NEW.issued_at < prior.expires_at

    ) THEN

        RAISE EXCEPTION 'Conditional assistance periods cannot overlap' USING ERRCODE = '23P01';

    END IF;

    RETURN NEW;

END

$$;


SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- Name: account_deletion_requests; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.account_deletion_requests (
    recovery_deadline timestamp(6) with time zone,
    requested_at timestamp(6) with time zone NOT NULL,
    revision bigint NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    id uuid NOT NULL,
    reviewed_by uuid,
    user_id uuid NOT NULL,
    role character varying(20) NOT NULL,
    state character varying(20) NOT NULL,
    review_reason character varying(500),
    CONSTRAINT account_deletion_requests_role_check CHECK (((role)::text = ANY ((ARRAY['DONOR'::character varying, 'HOSPITAL'::character varying, 'BLOOD_BANK'::character varying, 'ADMIN'::character varying])::text[]))),
    CONSTRAINT account_deletion_requests_state_check CHECK (((state)::text = ANY ((ARRAY['PENDING_REVIEW'::character varying, 'RECOVERY_PERIOD'::character varying, 'REJECTED'::character varying, 'CANCELLED'::character varying, 'RECOVERED'::character varying, 'RETENTION_HOLD'::character varying])::text[])))
);


--
-- Name: account_lifecycle_events; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.account_lifecycle_events (
    occurred_at timestamp(6) with time zone NOT NULL,
    recovery_deadline timestamp(6) with time zone,
    revision bigint NOT NULL,
    actor_id uuid NOT NULL,
    id uuid NOT NULL,
    request_id uuid NOT NULL,
    state character varying(20) NOT NULL,
    CONSTRAINT account_lifecycle_events_state_check CHECK (((state)::text = ANY ((ARRAY['PENDING_REVIEW'::character varying, 'RECOVERY_PERIOD'::character varying, 'REJECTED'::character varying, 'CANCELLED'::character varying, 'RECOVERED'::character varying, 'RETENTION_HOLD'::character varying])::text[])))
);


--
-- Name: account_security_state; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.account_security_state (
    authentication_version bigint NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    user_id uuid NOT NULL
);


--
-- Name: admin_audit_logs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.admin_audit_logs (
    action_timestamp timestamp(6) with time zone NOT NULL,
    admin_user_id uuid NOT NULL,
    id uuid NOT NULL,
    action_result character varying(20) NOT NULL,
    target_entity_type character varying(50) NOT NULL,
    action character varying(100) NOT NULL,
    target_entity_id character varying(100) NOT NULL,
    reason character varying(500),
    metadata character varying(1000)
);


--
-- Name: ai_blood_request_demand_snapshots; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.ai_blood_request_demand_snapshots (
    original_units integer NOT NULL,
    original_created_at timestamp(6) with time zone NOT NULL,
    snapshot_created_at timestamp(6) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    request_id uuid NOT NULL,
    original_blood_group character varying(20) NOT NULL,
    original_component character varying(20) NOT NULL,
    original_city_key character varying(100) NOT NULL,
    CONSTRAINT ai_blood_request_demand_snapshots_original_blood_group_check CHECK (((original_blood_group)::text = ANY ((ARRAY['O_NEGATIVE'::character varying, 'O_POSITIVE'::character varying, 'A_NEGATIVE'::character varying, 'A_POSITIVE'::character varying, 'B_NEGATIVE'::character varying, 'B_POSITIVE'::character varying, 'AB_NEGATIVE'::character varying, 'AB_POSITIVE'::character varying])::text[]))),
    CONSTRAINT ai_blood_request_demand_snapshots_original_component_check CHECK (((original_component)::text = ANY ((ARRAY['RBC'::character varying, 'PLASMA'::character varying, 'PLATELETS'::character varying])::text[])))
);


--
-- Name: ai_donor_response_examples; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.ai_donor_response_examples (
    feature_schema_version smallint NOT NULL,
    invitation_day_of_week_iso smallint NOT NULL,
    invitation_hour_utc smallint NOT NULL,
    prior_accepted_count integer NOT NULL,
    prior_rejected_count integer NOT NULL,
    requested_units integer NOT NULL,
    same_city boolean NOT NULL,
    recorded_at timestamp(6) with time zone NOT NULL,
    donor_contact_request_id uuid NOT NULL,
    id uuid NOT NULL,
    blood_component character varying(20) NOT NULL,
    distance_band character varying(20) NOT NULL,
    request_urgency character varying(20) NOT NULL,
    response_outcome character varying(20),
    compatibility_category character varying(32) NOT NULL,
    CONSTRAINT ai_donor_response_examples_blood_component_check CHECK (((blood_component)::text = ANY ((ARRAY['RBC'::character varying, 'PLASMA'::character varying, 'PLATELETS'::character varying])::text[]))),
    CONSTRAINT ai_donor_response_examples_compatibility_category_check CHECK (((compatibility_category)::text = ANY ((ARRAY['EXACT'::character varying, 'COMPATIBLE_ALTERNATIVE'::character varying])::text[]))),
    CONSTRAINT ai_donor_response_examples_request_urgency_check CHECK (((request_urgency)::text = ANY ((ARRAY['ROUTINE'::character varying, 'URGENT'::character varying, 'EMERGENCY'::character varying])::text[]))),
    CONSTRAINT ai_donor_response_examples_response_outcome_check CHECK (((response_outcome)::text = ANY ((ARRAY['ACCEPTED'::character varying, 'REJECTED'::character varying])::text[])))
);


--
-- Name: ai_forecast_week_coverage_assessments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.ai_forecast_week_coverage_assessments (
    week_start date NOT NULL,
    assessed_at timestamp(6) with time zone NOT NULL,
    assessment_sequence bigint CONSTRAINT ai_forecast_week_coverage_assessme_assessment_sequence_not_null NOT NULL,
    covered_from_local timestamp(6) without time zone,
    covered_to_local timestamp(6) without time zone,
    coverage_status character varying(12) NOT NULL,
    assessment_id uuid NOT NULL,
    coverage_scope character varying(16) NOT NULL,
    aggregation_source_version character varying(32) CONSTRAINT ai_forecast_week_coverage_a_aggregation_source_version_not_null NOT NULL,
    coverage_basis character varying(32) NOT NULL,
    city_key character varying(100) NOT NULL,
    assessed_by character varying(160) NOT NULL,
    evidence_reference character varying(500),
    notes text,
    CONSTRAINT ai_forecast_week_coverage_asse_aggregation_source_version_check CHECK (((aggregation_source_version)::text = ANY ((ARRAY['BLOOD_REQUESTS_V1'::character varying, 'DEMAND_SNAPSHOTS_V1'::character varying])::text[]))),
    CONSTRAINT ai_forecast_week_coverage_assessments_coverage_basis_check CHECK (((coverage_basis)::text = ANY ((ARRAY['SOURCE_RECONCILIATION'::character varying, 'KNOWN_GAP'::character varying, 'NOT_ASSESSED'::character varying])::text[]))),
    CONSTRAINT ai_forecast_week_coverage_assessments_coverage_scope_check CHECK (((coverage_scope)::text = ANY ((ARRAY['PLATFORM'::character varying, 'CITY'::character varying])::text[]))),
    CONSTRAINT ai_forecast_week_coverage_assessments_coverage_status_check CHECK (((coverage_status)::text = ANY ((ARRAY['COMPLETE'::character varying, 'INCOMPLETE'::character varying, 'UNKNOWN'::character varying])::text[])))
);


--
-- Name: ai_model_metrics; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.ai_model_metrics (
    accuracy numeric(8,7),
    evaluation_dataset_size integer NOT NULL,
    f1_score numeric(8,7),
    mean_absolute_error numeric(14,6),
    precision_score numeric(8,7),
    recall_score numeric(8,7),
    root_mean_squared_error numeric(14,6),
    evaluation_timestamp timestamp(6) with time zone NOT NULL,
    ai_model_id uuid NOT NULL,
    id uuid NOT NULL,
    model_version character varying(64) NOT NULL
);


--
-- Name: ai_models; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.ai_models (
    created_at timestamp(6) with time zone NOT NULL,
    deployment_timestamp timestamp(6) with time zone,
    updated_at timestamp(6) with time zone NOT NULL,
    id uuid NOT NULL,
    model_status character varying(20) NOT NULL,
    model_type character varying(40) NOT NULL,
    model_version character varying(64) NOT NULL,
    framework character varying(80) NOT NULL,
    model_name character varying(120) NOT NULL,
    artifact_location character varying(500),
    description character varying(1000)
);


--
-- Name: ai_prediction_logs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.ai_prediction_logs (
    confidence numeric(8,7),
    prediction_timestamp timestamp(6) with time zone NOT NULL,
    ai_model_id uuid NOT NULL,
    id uuid NOT NULL,
    input_reference uuid NOT NULL,
    prediction_type character varying(40) NOT NULL,
    model_version character varying(64) NOT NULL,
    prediction_result jsonb NOT NULL
);


--
-- Name: ai_training_runs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.ai_training_runs (
    dataset_size integer NOT NULL,
    training_completion_time timestamp(6) with time zone,
    training_start_time timestamp(6) with time zone NOT NULL,
    ai_model_id uuid NOT NULL,
    id uuid NOT NULL,
    training_status character varying(24) NOT NULL,
    model_version character varying(64) NOT NULL,
    error_information character varying(2000),
    evaluation_summary jsonb
);


--
-- Name: blood_bank_donation_intake; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.blood_bank_donation_intake (
    intake_id uuid NOT NULL,
    blood_bank_profile_id uuid NOT NULL,
    collected_on date NOT NULL,
    units integer NOT NULL,
    recorded_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT blood_bank_donation_intake_collected_on_check CHECK ((collected_on <= CURRENT_DATE)),
    CONSTRAINT blood_bank_donation_intake_units_check CHECK (((units >= 1) AND (units <= 1000)))
);


--
-- Name: blood_bank_inventory; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.blood_bank_inventory (
    available_units integer NOT NULL,
    expiry_date date NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    version bigint NOT NULL,
    blood_bank_profile_id uuid NOT NULL,
    id uuid NOT NULL,
    blood_group character varying(20) NOT NULL,
    component character varying(20) NOT NULL,
    CONSTRAINT blood_bank_inventory_blood_group_check CHECK (((blood_group)::text = ANY ((ARRAY['O_NEGATIVE'::character varying, 'O_POSITIVE'::character varying, 'A_NEGATIVE'::character varying, 'A_POSITIVE'::character varying, 'B_NEGATIVE'::character varying, 'B_POSITIVE'::character varying, 'AB_NEGATIVE'::character varying, 'AB_POSITIVE'::character varying])::text[]))),
    CONSTRAINT blood_bank_inventory_component_check CHECK (((component)::text = ANY ((ARRAY['RBC'::character varying, 'PLASMA'::character varying, 'PLATELETS'::character varying])::text[])))
);


--
-- Name: blood_bank_profiles; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.blood_bank_profiles (
    latitude double precision NOT NULL,
    longitude double precision NOT NULL,
    verified boolean NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    verified_at timestamp(6) with time zone,
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    verification_status character varying(20) NOT NULL,
    registration_number character varying(50) NOT NULL,
    registration_number_normalized character varying(50) NOT NULL,
    city character varying(100) NOT NULL,
    name character varying(160) NOT NULL,
    address character varying(300) NOT NULL,
    rejection_reason character varying(500),
    CONSTRAINT blood_bank_profiles_verification_status_check CHECK (((verification_status)::text = ANY ((ARRAY['PENDING'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying])::text[])))
);


--
-- Name: blood_bank_request_assignment_events; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.blood_bank_request_assignment_events (
    occurred_at timestamp(6) with time zone NOT NULL,
    actor_type character varying(16) NOT NULL,
    actor_user_id uuid,
    assignment_id uuid NOT NULL,
    event_id uuid NOT NULL,
    from_status character varying(24),
    to_status character varying(24) NOT NULL,
    event_type character varying(32) NOT NULL,
    event_key character varying(160) NOT NULL,
    CONSTRAINT blood_bank_request_assignment_events_actor_type_check CHECK (((actor_type)::text = ANY ((ARRAY['HOSPITAL'::character varying, 'BLOOD_BANK'::character varying, 'SYSTEM'::character varying])::text[]))),
    CONSTRAINT blood_bank_request_assignment_events_event_type_check CHECK (((event_type)::text = ANY ((ARRAY['ASSIGNED'::character varying, 'ACCEPTED'::character varying, 'REJECTED'::character varying, 'FULFILLED'::character varying, 'CLOSED_CANCELLED'::character varying, 'CLOSED_FULFILLED'::character varying])::text[]))),
    CONSTRAINT blood_bank_request_assignment_events_from_status_check CHECK (((from_status)::text = ANY ((ARRAY['PENDING'::character varying, 'ACCEPTED'::character varying, 'REJECTED'::character varying, 'FULFILLED'::character varying, 'CLOSED_CANCELLED'::character varying, 'CLOSED_FULFILLED'::character varying])::text[]))),
    CONSTRAINT blood_bank_request_assignment_events_to_status_check CHECK (((to_status)::text = ANY ((ARRAY['PENDING'::character varying, 'ACCEPTED'::character varying, 'REJECTED'::character varying, 'FULFILLED'::character varying, 'CLOSED_CANCELLED'::character varying, 'CLOSED_FULFILLED'::character varying])::text[])))
);


--
-- Name: blood_bank_request_assignments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.blood_bank_request_assignments (
    closed_at timestamp(6) with time zone,
    created_at timestamp(6) with time zone NOT NULL,
    fulfilled_at timestamp(6) with time zone,
    responded_at timestamp(6) with time zone,
    updated_at timestamp(6) with time zone NOT NULL,
    version bigint NOT NULL,
    assignment_id uuid NOT NULL,
    blood_bank_profile_id uuid NOT NULL,
    blood_request_id uuid NOT NULL,
    status character varying(24) NOT NULL,
    CONSTRAINT blood_bank_request_assignments_status_check CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'ACCEPTED'::character varying, 'REJECTED'::character varying, 'FULFILLED'::character varying, 'CLOSED_CANCELLED'::character varying, 'CLOSED_FULFILLED'::character varying])::text[])))
);


--
-- Name: blood_request_release_lines; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.blood_request_release_lines (
    released_units integer NOT NULL,
    inventory_id uuid NOT NULL,
    release_id uuid NOT NULL,
    release_line_id uuid NOT NULL
);


--
-- Name: blood_request_releases; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.blood_request_releases (
    released_units integer NOT NULL,
    released_at timestamp(6) with time zone NOT NULL,
    assignment_id uuid NOT NULL,
    release_id uuid NOT NULL,
    released_by_user_id uuid NOT NULL
);


--
-- Name: blood_requests; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.blood_requests (
    latitude double precision NOT NULL,
    longitude double precision NOT NULL,
    units integer NOT NULL,
    cancelled_at timestamp(6) with time zone,
    created_at timestamp(6) with time zone NOT NULL,
    fulfilled_at timestamp(6) with time zone,
    updated_at timestamp(6) with time zone NOT NULL,
    version bigint NOT NULL,
    request_code character varying(12) NOT NULL,
    hospital_profile_id uuid NOT NULL,
    id uuid NOT NULL,
    blood_group character varying(20) NOT NULL,
    component character varying(20) NOT NULL,
    status character varying(20) NOT NULL,
    urgency character varying(20) NOT NULL,
    city character varying(100) NOT NULL,
    hospital_name character varying(160) NOT NULL,
    CONSTRAINT blood_requests_blood_group_check CHECK (((blood_group)::text = ANY ((ARRAY['O_NEGATIVE'::character varying, 'O_POSITIVE'::character varying, 'A_NEGATIVE'::character varying, 'A_POSITIVE'::character varying, 'B_NEGATIVE'::character varying, 'B_POSITIVE'::character varying, 'AB_NEGATIVE'::character varying, 'AB_POSITIVE'::character varying])::text[]))),
    CONSTRAINT blood_requests_component_check CHECK (((component)::text = ANY ((ARRAY['RBC'::character varying, 'PLASMA'::character varying, 'PLATELETS'::character varying])::text[]))),
    CONSTRAINT blood_requests_status_check CHECK (((status)::text = ANY ((ARRAY['CREATED'::character varying, 'CANCELLED'::character varying, 'FULFILLED'::character varying])::text[]))),
    CONSTRAINT blood_requests_urgency_check CHECK (((urgency)::text = ANY ((ARRAY['ROUTINE'::character varying, 'URGENT'::character varying, 'EMERGENCY'::character varying])::text[])))
);


--
-- Name: donor_contact_requests; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.donor_contact_requests (
    phase4_snapshot_required boolean NOT NULL,
    completed_at timestamp(6) with time zone,
    created_at timestamp(6) with time zone NOT NULL,
    responded_at timestamp(6) with time zone,
    updated_at timestamp(6) with time zone NOT NULL,
    version bigint NOT NULL,
    blood_request_id uuid NOT NULL,
    donor_profile_id uuid NOT NULL,
    id uuid NOT NULL,
    status character varying(20) NOT NULL,
    CONSTRAINT donor_contact_requests_status_check CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'ACCEPTED'::character varying, 'REJECTED'::character varying, 'COMPLETED'::character varying])::text[])))
);


--
-- Name: donor_profile_donation_dates; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.donor_profile_donation_dates (
    donation_date date NOT NULL,
    donor_profile_id uuid NOT NULL
);


--
-- Name: donor_profiles; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.donor_profiles (
    date_of_birth date NOT NULL,
    latitude double precision,
    longitude double precision,
    verified boolean NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    review_revision bigint NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    availability character varying(20) NOT NULL,
    blood_group character varying(20) NOT NULL,
    verification_status character varying(20) NOT NULL,
    city character varying(100) NOT NULL,
    address character varying(300),
    rejection_reason character varying(500),
    CONSTRAINT donor_profiles_availability_check CHECK (((availability)::text = ANY ((ARRAY['AVAILABLE'::character varying, 'UNAVAILABLE'::character varying])::text[]))),
    CONSTRAINT donor_profiles_blood_group_check CHECK (((blood_group)::text = ANY ((ARRAY['O_NEGATIVE'::character varying, 'O_POSITIVE'::character varying, 'A_NEGATIVE'::character varying, 'A_POSITIVE'::character varying, 'B_NEGATIVE'::character varying, 'B_POSITIVE'::character varying, 'AB_NEGATIVE'::character varying, 'AB_POSITIVE'::character varying])::text[]))),
    CONSTRAINT donor_profiles_verification_status_check CHECK (((verification_status)::text = ANY ((ARRAY['PENDING'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying])::text[])))
);


--
-- Name: donor_reward_events; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.donor_reward_events (
    id uuid NOT NULL,
    donor_profile_id uuid NOT NULL,
    contact_id uuid NOT NULL,
    actor_user_id uuid NOT NULL,
    kind character varying(16) NOT NULL,
    reward_key character varying(40) NOT NULL,
    points integer NOT NULL,
    donation_date date NOT NULL,
    issued_at timestamp with time zone NOT NULL,
    expires_at timestamp with time zone,
    certificate_name character varying(200),
    certificate_issuer character varying(200),
    CONSTRAINT ck_donor_reward_certificate CHECK (((((kind)::text = 'CERTIFICATE'::text) AND (certificate_name IS NOT NULL) AND (certificate_issuer IS NOT NULL)) OR (((kind)::text <> 'CERTIFICATE'::text) AND (certificate_name IS NULL) AND (certificate_issuer IS NULL)))),
    CONSTRAINT ck_donor_reward_expiry CHECK (((((kind)::text = 'BENEFIT'::text) AND (expires_at IS NOT NULL) AND (expires_at = (((issued_at AT TIME ZONE 'UTC'::text) + '6 mons'::interval) AT TIME ZONE 'UTC'::text))) OR (((kind)::text <> 'BENEFIT'::text) AND (expires_at IS NULL)))),
    CONSTRAINT ck_donor_reward_kind CHECK (((kind)::text = ANY ((ARRAY['CERTIFICATE'::character varying, 'POINTS'::character varying, 'BADGE'::character varying, 'BENEFIT'::character varying])::text[]))),
    CONSTRAINT ck_donor_reward_points CHECK (((((kind)::text = 'POINTS'::text) AND (points > 0)) OR (((kind)::text <> 'POINTS'::text) AND (points = 0))))
);


--
-- Name: hospital_profiles; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.hospital_profiles (
    latitude double precision NOT NULL,
    longitude double precision NOT NULL,
    verified boolean NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    verified_at timestamp(6) with time zone,
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    verification_status character varying(20) NOT NULL,
    registration_number character varying(50) NOT NULL,
    registration_number_normalized character varying(50) NOT NULL,
    city character varying(100) NOT NULL,
    hospital_name character varying(160) NOT NULL,
    address character varying(300) NOT NULL,
    rejection_reason character varying(500),
    CONSTRAINT hospital_profiles_verification_status_check CHECK (((verification_status)::text = ANY ((ARRAY['PENDING'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying])::text[])))
);


--
-- Name: notification_delivery_receipts; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.notification_delivery_receipts (
    suppressed boolean NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    recipient_user_id uuid NOT NULL,
    event_key character varying(160) NOT NULL
);


--
-- Name: notification_preferences; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.notification_preferences (
    enabled boolean NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    revision bigint NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    channel character varying(16) NOT NULL,
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    category character varying(32) NOT NULL,
    CONSTRAINT notification_preferences_category_check CHECK (((category)::text = ANY ((ARRAY['EMERGENCY_REQUESTS'::character varying, 'DONATION_INVITATIONS'::character varying, 'ELIGIBILITY_REMINDERS'::character varying, 'REWARD_REMINDERS'::character varying, 'ANNOUNCEMENTS'::character varying, 'INVENTORY_REMINDERS'::character varying, 'ESSENTIAL'::character varying])::text[])))
);


--
-- Name: public_blood_assistance_events; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.public_blood_assistance_events (
    request_id uuid NOT NULL,
    revision bigint NOT NULL,
    state character varying(24) NOT NULL,
    actor_id uuid,
    occurred_at timestamp with time zone NOT NULL,
    CONSTRAINT ck_assistance_event CHECK ((((revision = 1) AND ((state)::text = 'PENDING_VERIFICATION'::text) AND (actor_id IS NULL)) OR ((revision = 2) AND ((state)::text = ANY ((ARRAY['APPROVED'::character varying, 'REJECTED'::character varying])::text[])) AND (actor_id IS NOT NULL))))
);


--
-- Name: public_blood_assistance_participation; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.public_blood_assistance_participation (
    hospital_id uuid NOT NULL,
    participating boolean DEFAULT false NOT NULL
);


--
-- Name: public_blood_assistance_requests; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.public_blood_assistance_requests (
    id uuid NOT NULL,
    hospital_id uuid NOT NULL,
    city character varying(100) NOT NULL,
    blood_group character varying(12) NOT NULL,
    component character varying(16) NOT NULL,
    units integer NOT NULL,
    reported_urgency character varying(12) NOT NULL,
    encrypted_contact character varying(700) NOT NULL,
    submission_digest character varying(43) NOT NULL,
    payload_fingerprint character varying(43) NOT NULL,
    tracking_digest character varying(43) NOT NULL,
    tracking_key_version integer NOT NULL,
    tracking_expires_at timestamp with time zone NOT NULL,
    submitted_at timestamp with time zone NOT NULL,
    state character varying(24) DEFAULT 'PENDING_VERIFICATION'::character varying NOT NULL,
    revision bigint DEFAULT 1 NOT NULL,
    official_request_id uuid,
    decided_by uuid,
    decided_at timestamp with time zone,
    rejection_reason character varying(300),
    CONSTRAINT ck_assistance_credentials CHECK (((length((encrypted_contact)::text) >= 38) AND regexp_like((encrypted_contact)::text, '^[A-Za-z0-9_-]+$'::text) AND regexp_like((submission_digest)::text, '^[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]$'::text) AND regexp_like((payload_fingerprint)::text, '^[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]$'::text) AND regexp_like((tracking_digest)::text, '^[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]$'::text) AND (tracking_key_version > 0) AND (tracking_expires_at > submitted_at))),
    CONSTRAINT ck_assistance_decision CHECK (((((state)::text = 'PENDING_VERIFICATION'::text) AND (revision = 1) AND (official_request_id IS NULL) AND (decided_by IS NULL) AND (decided_at IS NULL) AND (rejection_reason IS NULL)) OR (((state)::text = 'APPROVED'::text) AND (revision = 2) AND (official_request_id IS NOT NULL) AND (decided_by IS NOT NULL) AND (decided_at IS NOT NULL) AND (decided_at >= submitted_at) AND (rejection_reason IS NULL)) OR (((state)::text = 'REJECTED'::text) AND (revision = 2) AND (official_request_id IS NULL) AND (decided_by IS NOT NULL) AND (decided_at IS NOT NULL) AND (decided_at >= submitted_at) AND (rejection_reason IS NOT NULL) AND (length(TRIM(BOTH FROM rejection_reason)) > 0)))),
    CONSTRAINT ck_assistance_fields CHECK ((((blood_group)::text = ANY ((ARRAY['O_NEGATIVE'::character varying, 'O_POSITIVE'::character varying, 'A_NEGATIVE'::character varying, 'A_POSITIVE'::character varying, 'B_NEGATIVE'::character varying, 'B_POSITIVE'::character varying, 'AB_NEGATIVE'::character varying, 'AB_POSITIVE'::character varying])::text[])) AND ((component)::text = ANY ((ARRAY['RBC'::character varying, 'PLASMA'::character varying, 'PLATELETS'::character varying])::text[])) AND ((units >= 1) AND (units <= 20)) AND ((reported_urgency)::text = ANY ((ARRAY['ROUTINE'::character varying, 'URGENT'::character varying, 'EMERGENCY'::character varying])::text[])) AND (length(TRIM(BOTH FROM city)) > 0)))
);


--
-- Name: user_notifications; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.user_notifications (
    is_read boolean NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    id uuid NOT NULL,
    recipient_user_id uuid NOT NULL,
    related_request_id character varying(40),
    type character varying(40) NOT NULL,
    title character varying(120) NOT NULL,
    event_key character varying(160) NOT NULL,
    message character varying(1000) NOT NULL,
    CONSTRAINT user_notifications_type_check CHECK (((type)::text = ANY ((ARRAY['DONOR_CONSENT_REQUEST'::character varying, 'DONOR_ACCEPTED'::character varying, 'DONOR_REJECTED'::character varying, 'DONATION_COMPLETED'::character varying, 'EMERGENCY_BLOOD_REQUEST'::character varying, 'EMERGENCY_DONOR_INVITATION'::character varying, 'GENERAL_ANNOUNCEMENT'::character varying, 'OPTIONAL_INVENTORY_REMINDER'::character varying, 'DONOR_AVAILABILITY_UPDATED'::character varying, 'DONOR_ELIGIBILITY_UPDATED'::character varying, 'DONOR_VERIFICATION_STATUS_CHANGED'::character varying, 'DONOR_REWARD'::character varying, 'DONOR_ELIGIBILITY_REMINDER'::character varying, 'DONOR_BENEFIT_EXPIRY_REMINDER'::character varying, 'ADMIN_PLATFORM_EVENT'::character varying, 'ACCOUNT_LIFECYCLE_EVENT'::character varying])::text[])))
);


--
-- Name: users; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.users (
    enabled boolean NOT NULL,
    verified boolean NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    id uuid NOT NULL,
    phone character varying(20) NOT NULL,
    role character varying(20) NOT NULL,
    password_hash character varying(100) NOT NULL,
    name character varying(120) NOT NULL,
    email character varying(254) NOT NULL,
    CONSTRAINT users_role_check CHECK (((role)::text = ANY ((ARRAY['DONOR'::character varying, 'HOSPITAL'::character varying, 'BLOOD_BANK'::character varying, 'ADMIN'::character varying])::text[])))
);


--
-- Name: account_deletion_requests account_deletion_requests_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.account_deletion_requests
    ADD CONSTRAINT account_deletion_requests_pkey PRIMARY KEY (id);


--
-- Name: account_lifecycle_events account_lifecycle_events_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.account_lifecycle_events
    ADD CONSTRAINT account_lifecycle_events_pkey PRIMARY KEY (id);


--
-- Name: account_lifecycle_events account_lifecycle_events_request_id_revision_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.account_lifecycle_events
    ADD CONSTRAINT account_lifecycle_events_request_id_revision_key UNIQUE (request_id, revision);


--
-- Name: account_security_state account_security_state_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.account_security_state
    ADD CONSTRAINT account_security_state_pkey PRIMARY KEY (user_id);


--
-- Name: admin_audit_logs admin_audit_logs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.admin_audit_logs
    ADD CONSTRAINT admin_audit_logs_pkey PRIMARY KEY (id);


--
-- Name: ai_blood_request_demand_snapshots ai_blood_request_demand_snapshots_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ai_blood_request_demand_snapshots
    ADD CONSTRAINT ai_blood_request_demand_snapshots_pkey PRIMARY KEY (request_id);


--
-- Name: ai_donor_response_examples ai_donor_response_examples_donor_contact_request_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ai_donor_response_examples
    ADD CONSTRAINT ai_donor_response_examples_donor_contact_request_id_key UNIQUE (donor_contact_request_id);


--
-- Name: ai_donor_response_examples ai_donor_response_examples_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ai_donor_response_examples
    ADD CONSTRAINT ai_donor_response_examples_pkey PRIMARY KEY (id);


--
-- Name: ai_forecast_week_coverage_assessments ai_forecast_week_coverage_assessments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ai_forecast_week_coverage_assessments
    ADD CONSTRAINT ai_forecast_week_coverage_assessments_pkey PRIMARY KEY (assessment_id);


--
-- Name: ai_model_metrics ai_model_metrics_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ai_model_metrics
    ADD CONSTRAINT ai_model_metrics_pkey PRIMARY KEY (id);


--
-- Name: ai_models ai_models_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ai_models
    ADD CONSTRAINT ai_models_pkey PRIMARY KEY (id);


--
-- Name: ai_prediction_logs ai_prediction_logs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ai_prediction_logs
    ADD CONSTRAINT ai_prediction_logs_pkey PRIMARY KEY (id);


--
-- Name: ai_training_runs ai_training_runs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ai_training_runs
    ADD CONSTRAINT ai_training_runs_pkey PRIMARY KEY (id);


--
-- Name: blood_bank_donation_intake blood_bank_donation_intake_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_bank_donation_intake
    ADD CONSTRAINT blood_bank_donation_intake_pkey PRIMARY KEY (intake_id);


--
-- Name: blood_bank_inventory blood_bank_inventory_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_bank_inventory
    ADD CONSTRAINT blood_bank_inventory_pkey PRIMARY KEY (id);


--
-- Name: blood_bank_profiles blood_bank_profiles_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_bank_profiles
    ADD CONSTRAINT blood_bank_profiles_pkey PRIMARY KEY (id);


--
-- Name: blood_bank_profiles blood_bank_profiles_user_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_bank_profiles
    ADD CONSTRAINT blood_bank_profiles_user_id_key UNIQUE (user_id);


--
-- Name: blood_bank_request_assignment_events blood_bank_request_assignment_events_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_bank_request_assignment_events
    ADD CONSTRAINT blood_bank_request_assignment_events_pkey PRIMARY KEY (event_id);


--
-- Name: blood_bank_request_assignments blood_bank_request_assignments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_bank_request_assignments
    ADD CONSTRAINT blood_bank_request_assignments_pkey PRIMARY KEY (assignment_id);


--
-- Name: blood_request_release_lines blood_request_release_lines_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_request_release_lines
    ADD CONSTRAINT blood_request_release_lines_pkey PRIMARY KEY (release_line_id);


--
-- Name: blood_request_releases blood_request_releases_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_request_releases
    ADD CONSTRAINT blood_request_releases_pkey PRIMARY KEY (release_id);


--
-- Name: blood_requests blood_requests_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_requests
    ADD CONSTRAINT blood_requests_pkey PRIMARY KEY (id);


--
-- Name: donor_contact_requests donor_contact_requests_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.donor_contact_requests
    ADD CONSTRAINT donor_contact_requests_pkey PRIMARY KEY (id);


--
-- Name: donor_profiles donor_profiles_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.donor_profiles
    ADD CONSTRAINT donor_profiles_pkey PRIMARY KEY (id);


--
-- Name: donor_profiles donor_profiles_user_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.donor_profiles
    ADD CONSTRAINT donor_profiles_user_id_key UNIQUE (user_id);


--
-- Name: donor_reward_events donor_reward_events_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.donor_reward_events
    ADD CONSTRAINT donor_reward_events_pkey PRIMARY KEY (id);


--
-- Name: hospital_profiles hospital_profiles_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.hospital_profiles
    ADD CONSTRAINT hospital_profiles_pkey PRIMARY KEY (id);


--
-- Name: hospital_profiles hospital_profiles_user_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.hospital_profiles
    ADD CONSTRAINT hospital_profiles_user_id_key UNIQUE (user_id);


--
-- Name: notification_delivery_receipts notification_delivery_receipts_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notification_delivery_receipts
    ADD CONSTRAINT notification_delivery_receipts_pkey PRIMARY KEY (event_key);


--
-- Name: notification_preferences notification_preferences_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notification_preferences
    ADD CONSTRAINT notification_preferences_pkey PRIMARY KEY (id);


--
-- Name: public_blood_assistance_events public_blood_assistance_events_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.public_blood_assistance_events
    ADD CONSTRAINT public_blood_assistance_events_pkey PRIMARY KEY (request_id, revision);


--
-- Name: public_blood_assistance_participation public_blood_assistance_participation_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.public_blood_assistance_participation
    ADD CONSTRAINT public_blood_assistance_participation_pkey PRIMARY KEY (hospital_id);


--
-- Name: public_blood_assistance_requests public_blood_assistance_requests_official_request_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.public_blood_assistance_requests
    ADD CONSTRAINT public_blood_assistance_requests_official_request_id_key UNIQUE (official_request_id);


--
-- Name: public_blood_assistance_requests public_blood_assistance_requests_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.public_blood_assistance_requests
    ADD CONSTRAINT public_blood_assistance_requests_pkey PRIMARY KEY (id);


--
-- Name: public_blood_assistance_requests public_blood_assistance_requests_submission_digest_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.public_blood_assistance_requests
    ADD CONSTRAINT public_blood_assistance_requests_submission_digest_key UNIQUE (submission_digest);


--
-- Name: public_blood_assistance_requests public_blood_assistance_requests_tracking_digest_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.public_blood_assistance_requests
    ADD CONSTRAINT public_blood_assistance_requests_tracking_digest_key UNIQUE (tracking_digest);


--
-- Name: blood_bank_profiles uk_blood_bank_registration_number; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_bank_profiles
    ADD CONSTRAINT uk_blood_bank_registration_number UNIQUE (registration_number);


--
-- Name: blood_bank_profiles uk_blood_bank_registration_number_ci; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_bank_profiles
    ADD CONSTRAINT uk_blood_bank_registration_number_ci UNIQUE (registration_number_normalized);


--
-- Name: blood_requests uk_blood_requests_request_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_requests
    ADD CONSTRAINT uk_blood_requests_request_code UNIQUE (request_code);


--
-- Name: donor_contact_requests uk_donor_contact_request_pair; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.donor_contact_requests
    ADD CONSTRAINT uk_donor_contact_request_pair UNIQUE (blood_request_id, donor_profile_id);


--
-- Name: hospital_profiles uk_hospital_registration_number; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.hospital_profiles
    ADD CONSTRAINT uk_hospital_registration_number UNIQUE (registration_number);


--
-- Name: hospital_profiles uk_hospital_registration_number_ci; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.hospital_profiles
    ADD CONSTRAINT uk_hospital_registration_number_ci UNIQUE (registration_number_normalized);


--
-- Name: user_notifications uk_user_notifications_event_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_notifications
    ADD CONSTRAINT uk_user_notifications_event_key UNIQUE (event_key);


--
-- Name: users uk_users_email; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.users
    ADD CONSTRAINT uk_users_email UNIQUE (email);


--
-- Name: users uk_users_phone; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.users
    ADD CONSTRAINT uk_users_phone UNIQUE (phone);


--
-- Name: ai_forecast_week_coverage_assessments uq_ai_forecast_week_coverage_reference; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ai_forecast_week_coverage_assessments
    ADD CONSTRAINT uq_ai_forecast_week_coverage_reference UNIQUE (assessment_sequence, week_start, coverage_scope, city_key, coverage_status);


--
-- Name: ai_forecast_week_coverage_assessments uq_ai_forecast_week_coverage_sequence; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ai_forecast_week_coverage_assessments
    ADD CONSTRAINT uq_ai_forecast_week_coverage_sequence UNIQUE (assessment_sequence);


--
-- Name: blood_bank_request_assignment_events uq_blood_bank_request_assignment_event_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_bank_request_assignment_events
    ADD CONSTRAINT uq_blood_bank_request_assignment_event_key UNIQUE (event_key);


--
-- Name: blood_bank_request_assignments uq_blood_bank_request_assignment_pair; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_bank_request_assignments
    ADD CONSTRAINT uq_blood_bank_request_assignment_pair UNIQUE (blood_request_id, blood_bank_profile_id);


--
-- Name: blood_request_release_lines uq_blood_request_release_line_batch; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_request_release_lines
    ADD CONSTRAINT uq_blood_request_release_line_batch UNIQUE (release_id, inventory_id);


--
-- Name: blood_request_releases uq_blood_request_releases_assignment; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_request_releases
    ADD CONSTRAINT uq_blood_request_releases_assignment UNIQUE (assignment_id);


--
-- Name: donor_reward_events uq_donor_reward_source; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.donor_reward_events
    ADD CONSTRAINT uq_donor_reward_source UNIQUE (contact_id, kind, reward_key);


--
-- Name: notification_preferences uq_notification_preference; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notification_preferences
    ADD CONSTRAINT uq_notification_preference UNIQUE (user_id, category, channel);


--
-- Name: user_notifications user_notifications_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_notifications
    ADD CONSTRAINT user_notifications_pkey PRIMARY KEY (id);


--
-- Name: users users_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_pkey PRIMARY KEY (id);


--
-- Name: ix_admin_audit_logs_admin_timestamp; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_admin_audit_logs_admin_timestamp ON public.admin_audit_logs USING btree (admin_user_id, action_timestamp);


--
-- Name: ix_admin_audit_logs_target; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_admin_audit_logs_target ON public.admin_audit_logs USING btree (target_entity_type, target_entity_id);


--
-- Name: ix_admin_audit_logs_timestamp; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_admin_audit_logs_timestamp ON public.admin_audit_logs USING btree (action_timestamp);


--
-- Name: ix_ai_forecast_coverage_latest; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_ai_forecast_coverage_latest ON public.ai_forecast_week_coverage_assessments USING btree (week_start, coverage_scope, city_key, assessment_sequence);


--
-- Name: ix_ai_forecast_coverage_source_latest; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_ai_forecast_coverage_source_latest ON public.ai_forecast_week_coverage_assessments USING btree (aggregation_source_version, week_start, coverage_scope, city_key, assessment_sequence);


--
-- Name: ix_assistance_hospital_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_assistance_hospital_date ON public.public_blood_assistance_requests USING btree (hospital_id, submitted_at DESC, id DESC);


--
-- Name: ix_assistance_hospital_state_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_assistance_hospital_state_date ON public.public_blood_assistance_requests USING btree (hospital_id, state, submitted_at DESC, id DESC);


--
-- Name: ix_bank_donation_intake_bank_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_bank_donation_intake_bank_date ON public.blood_bank_donation_intake USING btree (blood_bank_profile_id, collected_on);


--
-- Name: ix_blood_bank_request_assignment_events_actor; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_blood_bank_request_assignment_events_actor ON public.blood_bank_request_assignment_events USING btree (actor_user_id);


--
-- Name: ix_blood_bank_request_assignment_events_assignment_occurred; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_blood_bank_request_assignment_events_assignment_occurred ON public.blood_bank_request_assignment_events USING btree (assignment_id, occurred_at, event_id);


--
-- Name: ix_blood_bank_request_assignments_bank_status_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_blood_bank_request_assignments_bank_status_created ON public.blood_bank_request_assignments USING btree (blood_bank_profile_id, status, created_at);


--
-- Name: ix_blood_bank_request_assignments_request_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_blood_bank_request_assignments_request_created ON public.blood_bank_request_assignments USING btree (blood_request_id, created_at);


--
-- Name: ix_blood_requests_hospital_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_blood_requests_hospital_created ON public.blood_requests USING btree (hospital_profile_id, created_at);


--
-- Name: ix_donor_contact_request_blood_request; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_donor_contact_request_blood_request ON public.donor_contact_requests USING btree (blood_request_id, created_at);


--
-- Name: ix_donor_contact_request_donor_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_donor_contact_request_donor_status ON public.donor_contact_requests USING btree (donor_profile_id, status, created_at);


--
-- Name: ix_donor_reward_admin; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_donor_reward_admin ON public.donor_reward_events USING btree (kind, donation_date, issued_at DESC);


--
-- Name: ix_donor_reward_benefit_donor; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_donor_reward_benefit_donor ON public.donor_reward_events USING btree (donor_profile_id, expires_at) WHERE ((kind)::text = 'BENEFIT'::text);


--
-- Name: ix_donor_reward_benefit_expiry; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_donor_reward_benefit_expiry ON public.donor_reward_events USING btree (expires_at) WHERE ((kind)::text = 'BENEFIT'::text);


--
-- Name: ix_donor_reward_history; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_donor_reward_history ON public.donor_reward_events USING btree (donor_profile_id, issued_at DESC, id DESC);


--
-- Name: ix_user_notifications_recipient_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_user_notifications_recipient_created ON public.user_notifications USING btree (recipient_user_id, created_at);


--
-- Name: ix_user_notifications_recipient_unread_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_user_notifications_recipient_unread_created ON public.user_notifications USING btree (recipient_user_id, is_read, created_at);


--
-- Name: uq_donor_reward_badge; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_donor_reward_badge ON public.donor_reward_events USING btree (donor_profile_id, reward_key) WHERE ((kind)::text = 'BADGE'::text);


--
-- Name: uq_donor_reward_contact_kind; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_donor_reward_contact_kind ON public.donor_reward_events USING btree (contact_id, kind) WHERE ((kind)::text <> 'BADGE'::text);


--
-- Name: public_blood_assistance_requests assistance_decision_guard; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER assistance_decision_guard BEFORE INSERT OR UPDATE ON public.public_blood_assistance_requests FOR EACH ROW EXECUTE FUNCTION public.guard_blood_assistance_decision();


--
-- Name: donor_reward_events donor_reward_append_only; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER donor_reward_append_only BEFORE DELETE OR UPDATE OR TRUNCATE ON public.donor_reward_events FOR EACH STATEMENT EXECUTE FUNCTION public.guard_donor_reward_event();


--
-- Name: donor_reward_events donor_reward_source_guard; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER donor_reward_source_guard BEFORE INSERT ON public.donor_reward_events FOR EACH ROW EXECUTE FUNCTION public.guard_donor_reward_event();


--
-- Name: blood_bank_donation_intake blood_bank_donation_intake_blood_bank_profile_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_bank_donation_intake
    ADD CONSTRAINT blood_bank_donation_intake_blood_bank_profile_id_fkey FOREIGN KEY (blood_bank_profile_id) REFERENCES public.blood_bank_profiles(id);


--
-- Name: donor_reward_events donor_reward_events_actor_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.donor_reward_events
    ADD CONSTRAINT donor_reward_events_actor_user_id_fkey FOREIGN KEY (actor_user_id) REFERENCES public.users(id);


--
-- Name: donor_reward_events donor_reward_events_contact_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.donor_reward_events
    ADD CONSTRAINT donor_reward_events_contact_id_fkey FOREIGN KEY (contact_id) REFERENCES public.donor_contact_requests(id);


--
-- Name: donor_reward_events donor_reward_events_donor_profile_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.donor_reward_events
    ADD CONSTRAINT donor_reward_events_donor_profile_id_fkey FOREIGN KEY (donor_profile_id) REFERENCES public.donor_profiles(id);


--
-- Name: donor_profiles fk7h7kum7l387kv5d3o4yh3oyow; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.donor_profiles
    ADD CONSTRAINT fk7h7kum7l387kv5d3o4yh3oyow FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: blood_bank_profiles fk7m10d8gag73w3q682it62xamg; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_bank_profiles
    ADD CONSTRAINT fk7m10d8gag73w3q682it62xamg FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: donor_contact_requests fk7p706nvjw3hgr031ojpg0wtvl; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.donor_contact_requests
    ADD CONSTRAINT fk7p706nvjw3hgr031ojpg0wtvl FOREIGN KEY (donor_profile_id) REFERENCES public.donor_profiles(id);


--
-- Name: blood_bank_request_assignment_events fk8112k0d2q5k2sdlc8dvkcyx87; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_bank_request_assignment_events
    ADD CONSTRAINT fk8112k0d2q5k2sdlc8dvkcyx87 FOREIGN KEY (actor_user_id) REFERENCES public.users(id);


--
-- Name: admin_audit_logs fkbtwshyurt1yhoxaa5bgptvy7y; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.admin_audit_logs
    ADD CONSTRAINT fkbtwshyurt1yhoxaa5bgptvy7y FOREIGN KEY (admin_user_id) REFERENCES public.users(id);


--
-- Name: blood_bank_request_assignment_events fkc9vgllsgjnr3hg8nhhgepciv3; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_bank_request_assignment_events
    ADD CONSTRAINT fkc9vgllsgjnr3hg8nhhgepciv3 FOREIGN KEY (assignment_id) REFERENCES public.blood_bank_request_assignments(assignment_id);


--
-- Name: blood_request_release_lines fkcjkumwqhvs69b5u4y3ielstbs; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_request_release_lines
    ADD CONSTRAINT fkcjkumwqhvs69b5u4y3ielstbs FOREIGN KEY (release_id) REFERENCES public.blood_request_releases(release_id);


--
-- Name: blood_request_releases fkd84t3tdm97eainjt6qnnni4n; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_request_releases
    ADD CONSTRAINT fkd84t3tdm97eainjt6qnnni4n FOREIGN KEY (released_by_user_id) REFERENCES public.users(id);


--
-- Name: user_notifications fkeg2bd3tm3ly15jkkid12up4ia; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_notifications
    ADD CONSTRAINT fkeg2bd3tm3ly15jkkid12up4ia FOREIGN KEY (recipient_user_id) REFERENCES public.users(id);


--
-- Name: blood_bank_request_assignments fkh4hj5bocwy3qd6jcjcj1wjcr9; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_bank_request_assignments
    ADD CONSTRAINT fkh4hj5bocwy3qd6jcjcj1wjcr9 FOREIGN KEY (blood_request_id) REFERENCES public.blood_requests(id);


--
-- Name: blood_requests fkhykshtanicpsb62smcsr1hfxm; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_requests
    ADD CONSTRAINT fkhykshtanicpsb62smcsr1hfxm FOREIGN KEY (hospital_profile_id) REFERENCES public.hospital_profiles(id);


--
-- Name: hospital_profiles fkjk78j2jri80g470rv26dcwki0; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.hospital_profiles
    ADD CONSTRAINT fkjk78j2jri80g470rv26dcwki0 FOREIGN KEY (user_id) REFERENCES public.users(id);


--
-- Name: donor_contact_requests fklt0vx9j8xx4cw8o78gxe02hiu; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.donor_contact_requests
    ADD CONSTRAINT fklt0vx9j8xx4cw8o78gxe02hiu FOREIGN KEY (blood_request_id) REFERENCES public.blood_requests(id);


--
-- Name: ai_donor_response_examples fkm4p91fkis12whsxb2j8byr8wt; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ai_donor_response_examples
    ADD CONSTRAINT fkm4p91fkis12whsxb2j8byr8wt FOREIGN KEY (donor_contact_request_id) REFERENCES public.donor_contact_requests(id);


--
-- Name: donor_profile_donation_dates fkmllgh90767o3yco3gshs9xcn3; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.donor_profile_donation_dates
    ADD CONSTRAINT fkmllgh90767o3yco3gshs9xcn3 FOREIGN KEY (donor_profile_id) REFERENCES public.donor_profiles(id);


--
-- Name: blood_bank_inventory fkoqqrj6g1echgplhvtfoq9on3j; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_bank_inventory
    ADD CONSTRAINT fkoqqrj6g1echgplhvtfoq9on3j FOREIGN KEY (blood_bank_profile_id) REFERENCES public.blood_bank_profiles(id);


--
-- Name: blood_request_release_lines fkqfsauadiiybb0tbpeqja0kt7r; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_request_release_lines
    ADD CONSTRAINT fkqfsauadiiybb0tbpeqja0kt7r FOREIGN KEY (inventory_id) REFERENCES public.blood_bank_inventory(id);


--
-- Name: blood_bank_request_assignments fkt5grnhy8dnkl1iv4sm5axl8hu; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_bank_request_assignments
    ADD CONSTRAINT fkt5grnhy8dnkl1iv4sm5axl8hu FOREIGN KEY (blood_bank_profile_id) REFERENCES public.blood_bank_profiles(id);


--
-- Name: notification_preferences fkt9qjvmcl36i14utm5uptyqg84; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notification_preferences
    ADD CONSTRAINT fkt9qjvmcl36i14utm5uptyqg84 FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: notification_delivery_receipts fktb5xg0fsooqoevrjb12gsjt2u; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notification_delivery_receipts
    ADD CONSTRAINT fktb5xg0fsooqoevrjb12gsjt2u FOREIGN KEY (recipient_user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: blood_request_releases fkwdm6q3lb78m819awsf8o7c1j; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.blood_request_releases
    ADD CONSTRAINT fkwdm6q3lb78m819awsf8o7c1j FOREIGN KEY (assignment_id) REFERENCES public.blood_bank_request_assignments(assignment_id);


--
-- Name: public_blood_assistance_events public_blood_assistance_events_actor_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.public_blood_assistance_events
    ADD CONSTRAINT public_blood_assistance_events_actor_id_fkey FOREIGN KEY (actor_id) REFERENCES public.users(id) ON DELETE RESTRICT;


--
-- Name: public_blood_assistance_events public_blood_assistance_events_request_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.public_blood_assistance_events
    ADD CONSTRAINT public_blood_assistance_events_request_id_fkey FOREIGN KEY (request_id) REFERENCES public.public_blood_assistance_requests(id) ON DELETE RESTRICT;


--
-- Name: public_blood_assistance_participation public_blood_assistance_participation_hospital_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.public_blood_assistance_participation
    ADD CONSTRAINT public_blood_assistance_participation_hospital_id_fkey FOREIGN KEY (hospital_id) REFERENCES public.hospital_profiles(id) ON DELETE RESTRICT;


--
-- Name: public_blood_assistance_requests public_blood_assistance_requests_decided_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.public_blood_assistance_requests
    ADD CONSTRAINT public_blood_assistance_requests_decided_by_fkey FOREIGN KEY (decided_by) REFERENCES public.users(id) ON DELETE RESTRICT;


--
-- Name: public_blood_assistance_requests public_blood_assistance_requests_hospital_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.public_blood_assistance_requests
    ADD CONSTRAINT public_blood_assistance_requests_hospital_id_fkey FOREIGN KEY (hospital_id) REFERENCES public.hospital_profiles(id) ON DELETE RESTRICT;


--
-- Name: public_blood_assistance_requests public_blood_assistance_requests_official_request_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.public_blood_assistance_requests
    ADD CONSTRAINT public_blood_assistance_requests_official_request_id_fkey FOREIGN KEY (official_request_id) REFERENCES public.blood_requests(id) ON DELETE RESTRICT;


--
-- PostgreSQL database dump complete
--
