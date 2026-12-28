\set ON_ERROR_STOP on
-- Opt-in synthetic reference data only. Additional accounts are disabled placeholders.
BEGIN;
SET LOCAL lock_timeout = '10s';
SELECT pg_advisory_xact_lock(70631001);
LOCK TABLE public.users IN SHARE ROW EXCLUSIVE MODE;
DO $seed$
BEGIN
    IF current_database() <> 'raktsetu_demo' OR current_user <> 'raktsetu_migrator'
       OR NOT EXISTS (SELECT FROM raktsetu_meta.environment WHERE purpose='synthetic-demo')
       OR NOT EXISTS (SELECT FROM raktsetu_meta.initial_setup)
       OR (SELECT count(*) FROM public.users) <> 1
       OR NOT EXISTS (SELECT FROM public.users WHERE role='ADMIN' AND email='admin@example.invalid')
    THEN RAISE EXCEPTION 'Requires freshly initialized synthetic demo'; END IF;
END $seed$;

INSERT INTO public.users(id,name,email,phone,password_hash,role,verified,enabled,created_at,updated_at)
SELECT gen_random_uuid(), 'Demo ' || kind, lower(kind) || '@example.invalid', contact,
       public.crypt(encode(public.gen_random_bytes(32),'hex'),public.gen_salt('bf',12)),
       kind,true,false,now(),now()
FROM (VALUES ('HOSPITAL','0000000001'), ('BLOOD_BANK','0000000002'), ('DONOR','0000000003')) s(kind,contact);

INSERT INTO public.hospital_profiles(id,user_id,hospital_name,registration_number,registration_number_normalized,
     city,address,latitude,longitude,verified,verification_status,verified_at,created_at,updated_at)
SELECT gen_random_uuid(),id,'Demo Hospital','DEMOH01','DEMOH01','Demo City','Synthetic site A',
       0,0,true,'APPROVED',now(),now(),now() FROM public.users WHERE role='HOSPITAL';

INSERT INTO public.blood_bank_profiles(id,user_id,name,registration_number,registration_number_normalized,
     city,address,latitude,longitude,verified,verification_status,verified_at,created_at,updated_at)
SELECT gen_random_uuid(),id,'Demo Bank','DEMOB01','DEMOB01','Demo City','Synthetic site B',
       0,0,true,'APPROVED',now(),now(),now() FROM public.users WHERE role='BLOOD_BANK';

INSERT INTO public.donor_profiles(id,user_id,date_of_birth,city,availability,blood_group,verified,
     verification_status,review_revision,created_at,updated_at)
SELECT gen_random_uuid(),id,DATE '1990-01-01','Demo City','UNAVAILABLE','O_POSITIVE',true,
       'APPROVED',0,now(),now() FROM public.users WHERE role='DONOR';

INSERT INTO public.blood_bank_inventory(id,blood_bank_profile_id,blood_group,component,available_units,
     expiry_date,version,created_at,updated_at)
SELECT gen_random_uuid(),id,'O_POSITIVE','RBC',3,current_date+14,0,now(),now()
FROM public.blood_bank_profiles WHERE registration_number='DEMOB01';
COMMIT;
