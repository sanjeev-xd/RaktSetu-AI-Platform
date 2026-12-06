\set ON_ERROR_STOP on
-- Draft for the separately approved Phase D rehearsal.
BEGIN;
SET LOCAL search_path = pg_catalog;
SET LOCAL lock_timeout = '5s';
SET LOCAL ROLE raktsetu_schema_owner;
DO $guard$
BEGIN
    IF current_database() <> 'raktsetu_phased_test'
       OR inet_server_addr() IS DISTINCT FROM '127.0.0.1'::inet
       OR inet_server_port() IS DISTINCT FROM 5435
       OR current_setting('server_version_num')::int <> 180006
       OR session_user <> 'raktsetu_migrator' OR current_user <> 'raktsetu_schema_owner' THEN
        RAISE EXCEPTION 'Unexpected Phase D rehearsal target or role';
    END IF;
    IF NOT EXISTS (SELECT FROM pg_database WHERE datname = current_database() AND datdba = 'postgres'::regrole::oid)
       OR pg_has_role('raktsetu', 'raktsetu_schema_owner', 'MEMBER')
       OR pg_has_role('raktsetu', 'raktsetu_schema_owner', 'SET')
       OR EXISTS (SELECT FROM (VALUES ('raktsetu'), ('raktsetu_migrator')) r(role_name)
          WHERE NOT has_database_privilege(r.role_name::name, current_database(), 'CONNECT')
             OR has_database_privilege(r.role_name::name, current_database(), 'CONNECT WITH GRANT OPTION')
             OR has_database_privilege(r.role_name::name, current_database(), 'CREATE')
             OR has_database_privilege(r.role_name::name, current_database(), 'TEMPORARY')) THEN
        RAISE EXCEPTION 'Unexpected clone owner, role membership, or database privileges';
    END IF;
    IF EXISTS (SELECT FROM pg_stat_activity WHERE datname = current_database()
        AND backend_type = 'client backend' AND pid <> pg_backend_pid())
        OR EXISTS (SELECT FROM pg_prepared_xacts WHERE database = current_database()) THEN
        RAISE EXCEPTION 'Phase D target is occupied';
    END IF;
    IF to_regclass('public.donor_reward_events') IS NULL
        OR NOT has_schema_privilege(current_user, 'public', 'USAGE')
        OR NOT has_schema_privilege(current_user, 'public', 'CREATE')
        OR NOT has_column_privilege(current_user, 'public.users', 'id', 'REFERENCES')
        OR NOT has_schema_privilege('raktsetu', 'public', 'USAGE')
        OR NOT has_table_privilege('raktsetu', 'public.users', 'SELECT')
        OR NOT has_any_column_privilege('raktsetu', 'public.users', 'UPDATE')
        OR NOT has_table_privilege('raktsetu', 'public.user_notifications', 'SELECT')
        OR NOT has_table_privilege('raktsetu', 'public.user_notifications', 'INSERT') THEN
        RAISE EXCEPTION 'Phase C schema or required privileges missing';
    END IF;
END
$guard$;

CREATE TABLE public.notification_preferences (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    category varchar(32) NOT NULL,
    channel varchar(16) NOT NULL,
    enabled boolean NOT NULL,
    revision bigint NOT NULL,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT uq_notification_preference UNIQUE (user_id, category, channel),
    CONSTRAINT ck_notification_preference_category CHECK (category::text = ANY (ARRAY[
        'EMERGENCY_REQUESTS','DONATION_INVITATIONS','ELIGIBILITY_REMINDERS','REWARD_REMINDERS',
        'ANNOUNCEMENTS','INVENTORY_REMINDERS']::text[])),
    CONSTRAINT ck_notification_preference_channel CHECK (channel = 'IN_APP'),
    CONSTRAINT ck_notification_preference_revision CHECK (revision > 0),
    CONSTRAINT ck_notification_preference_timestamps CHECK (updated_at >= created_at)
);
CREATE TABLE public.notification_delivery_receipts (
    event_key varchar(160) PRIMARY KEY,
    recipient_user_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL,
    suppressed boolean NOT NULL
);
CREATE INDEX ix_notification_receipts_recipient ON public.notification_delivery_receipts(recipient_user_id);

REVOKE ALL ON TABLE public.notification_preferences, public.notification_delivery_receipts FROM PUBLIC;
GRANT SELECT, INSERT ON TABLE public.notification_preferences TO raktsetu;
GRANT UPDATE (enabled, revision, updated_at) ON public.notification_preferences TO raktsetu;
GRANT INSERT ON TABLE public.notification_delivery_receipts TO raktsetu;

\ir phase13-notification-preferences-verify.sql
COMMIT;
