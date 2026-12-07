\set ON_ERROR_STOP on
-- Phase 14 entry point. Apply only as part of an approved Phase E rehearsal.
BEGIN;
SET LOCAL search_path = pg_catalog;
SET LOCAL lock_timeout = '5s';
SET LOCAL ROLE raktsetu_schema_owner;
DO $guard$
BEGIN
    IF current_database() <> 'raktsetu_phasee_test'
        OR inet_server_addr() IS DISTINCT FROM '127.0.0.1'::inet
        OR inet_server_port() IS DISTINCT FROM 5435
        OR current_setting('server_version_num')::integer <> 180006
        OR session_user <> 'raktsetu_migrator'
        OR current_user <> 'raktsetu_schema_owner' THEN
        RAISE EXCEPTION 'Unexpected Phase E target or role';
    END IF;
    IF NOT EXISTS (SELECT FROM pg_database
                   WHERE datname = current_database() AND datdba = 'postgres'::regrole)
        OR NOT EXISTS (SELECT FROM pg_class
                       WHERE oid = 'public.users'::regclass AND relowner = 'raktsetu'::regrole)
        OR pg_has_role('raktsetu_migrator', 'raktsetu', 'MEMBER')
        OR pg_has_role('raktsetu_migrator', 'raktsetu', 'SET')
        OR pg_has_role('raktsetu', 'raktsetu_schema_owner', 'MEMBER')
        OR pg_has_role('raktsetu', 'raktsetu_schema_owner', 'SET')
        OR EXISTS (
            SELECT FROM (VALUES ('raktsetu'), ('raktsetu_migrator')) AS r(role_name)
            WHERE NOT has_database_privilege(role_name::name, current_database(), 'CONNECT')
                OR has_database_privilege(role_name::name, current_database(), 'CREATE,TEMPORARY,CONNECT WITH GRANT OPTION')
        )
        OR NOT has_column_privilege(current_user, 'public.users', 'id', 'REFERENCES')
        OR NOT has_any_column_privilege('raktsetu', 'public.users', 'UPDATE')
        OR NOT has_column_privilege('raktsetu', 'public.users', 'id', 'SELECT')
        OR NOT has_schema_privilege(current_user, 'public', 'CREATE')
        OR NOT has_schema_privilege(current_user, 'public', 'USAGE')
        OR NOT has_schema_privilege('raktsetu', 'public', 'USAGE') THEN
        RAISE EXCEPTION 'Unexpected Phase E ownership or permissions';
    END IF;
    IF EXISTS (SELECT FROM pg_stat_activity WHERE datname = current_database()
               AND backend_type = 'client backend' AND pid <> pg_backend_pid())
        OR EXISTS (SELECT FROM pg_prepared_xacts WHERE database = current_database())
        OR to_regclass('public.account_security_state') IS NOT NULL
        OR to_regclass('public.account_deletion_requests') IS NOT NULL
        OR to_regclass('public.account_lifecycle_events') IS NOT NULL
        OR to_regclass('public.donor_profiles') IS NULL
        OR to_regclass('public.donor_reward_events') IS NULL
        OR to_regclass('public.notification_preferences') IS NULL
        OR to_regclass('public.notification_delivery_receipts') IS NULL THEN
        RAISE EXCEPTION 'Unexpected database activity or schema';
    END IF;
END;
$guard$;

CREATE TABLE public.account_security_state (
    user_id uuid PRIMARY KEY,
    authentication_version bigint NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT fk_account_security_state_user FOREIGN KEY (user_id)
        REFERENCES public.users(id) ON DELETE RESTRICT,
    CONSTRAINT ck_account_security_version CHECK (authentication_version >= 2)
);

CREATE FUNCTION public.enforce_account_security_version() RETURNS trigger
LANGUAGE plpgsql SET search_path = pg_catalog AS $version$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.authentication_version IS DISTINCT FROM 2 THEN
            RAISE EXCEPTION 'Initial persisted authentication version must be 2' USING ERRCODE = '23514';
        END IF;
    ELSIF NEW.user_id IS DISTINCT FROM OLD.user_id
        OR NEW.authentication_version::numeric IS DISTINCT FROM OLD.authentication_version::numeric + 1 THEN
        RAISE EXCEPTION 'Authentication version must advance exactly once' USING ERRCODE = '23514';
    END IF;
    NEW.updated_at := clock_timestamp();
    RETURN NEW;
END;
$version$;
REVOKE ALL ON FUNCTION public.enforce_account_security_version() FROM PUBLIC;
CREATE TRIGGER account_security_version_guard
    BEFORE INSERT OR UPDATE ON public.account_security_state
    FOR EACH ROW EXECUTE FUNCTION public.enforce_account_security_version();

REVOKE ALL ON TABLE public.account_security_state FROM PUBLIC;
GRANT SELECT ON TABLE public.account_security_state TO raktsetu;
GRANT INSERT (user_id, authentication_version, updated_at),
    UPDATE (authentication_version, updated_at) ON TABLE public.account_security_state TO raktsetu;
\ir phase14-account-lifecycle.sql
\ir phase14-account-security-state-verify.sql
\ir phase14-account-lifecycle-verify.sql
COMMIT;
