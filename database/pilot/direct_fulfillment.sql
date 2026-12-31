-- Run as an operator with CREATE on public before deploying the new API.
BEGIN;
SET LOCAL lock_timeout = '5s';
CREATE TABLE public.blood_request_direct_receipts (
    request_id uuid PRIMARY KEY,
    received_units integer NOT NULL CHECK (received_units > 0)
);
-- Hibernate's MERGE requires DELETE privilege for its optional-row branch.
-- Receipt rows must never be removed by the API.
CREATE FUNCTION public.reject_direct_receipt_delete() RETURNS trigger
    LANGUAGE plpgsql SET search_path = pg_catalog AS $$
BEGIN
    RAISE EXCEPTION 'Direct fulfillment receipts cannot be deleted';
END;
$$;
CREATE TRIGGER preserve_direct_receipt BEFORE DELETE ON public.blood_request_direct_receipts
    FOR EACH ROW EXECUTE FUNCTION public.reject_direct_receipt_delete();
COMMIT;
