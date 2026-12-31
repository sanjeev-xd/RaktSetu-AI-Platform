-- Run as the owner of public.blood_requests before deploying the new API.
BEGIN;
SET LOCAL lock_timeout = '5s';
ALTER TABLE public.blood_requests
    ADD COLUMN direct_received_units integer NOT NULL DEFAULT 0,
    ADD CONSTRAINT blood_requests_direct_received_units_check
        CHECK (direct_received_units BETWEEN 0 AND units);
COMMIT;
