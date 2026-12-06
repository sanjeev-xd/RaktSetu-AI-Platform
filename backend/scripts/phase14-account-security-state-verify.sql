-- Shared foundation assertions. Call inside the guarded Phase E transaction.
DO $verify$
DECLARE
    state_table regclass := 'public.account_security_state'::regclass;
    guard_function regprocedure := 'public.enforce_account_security_version()'::regprocedure;
BEGIN
    IF NOT EXISTS (SELECT FROM pg_class WHERE oid = state_table
                   AND relowner = 'raktsetu_schema_owner'::regrole AND relkind = 'r')
        OR NOT EXISTS (SELECT FROM pg_proc WHERE oid = guard_function
                       AND proowner = 'raktsetu_schema_owner'::regrole AND NOT prosecdef
                       AND proconfig = ARRAY['search_path=pg_catalog'] AND prorettype = 'trigger'::regtype)
        OR EXISTS (SELECT FROM pg_proc p CROSS JOIN LATERAL
                   aclexplode(coalesce(p.proacl, acldefault('f', p.proowner))) acl
                   WHERE p.oid = guard_function AND acl.grantee = 0)
        OR has_function_privilege('raktsetu', guard_function, 'EXECUTE')
        OR NOT EXISTS (SELECT FROM pg_trigger WHERE tgrelid = state_table
                       AND tgfoid = guard_function AND tgname = 'account_security_version_guard'
                       AND tgtype = 23 AND tgqual IS NULL AND tgnargs = 0 AND tgenabled = 'O' AND NOT tgisinternal)
        OR (SELECT count(*) FROM pg_trigger WHERE tgrelid = state_table AND NOT tgisinternal) <> 1 THEN
        RAISE EXCEPTION 'Unexpected security-state ownership or version guard';
    END IF;
    IF (SELECT count(*) FROM pg_constraint WHERE conrelid = state_table
        AND contype IN ('p', 'f', 'c') AND convalidated AND conenforced AND NOT condeferrable
        AND (pg_get_constraintdef(oid) IN ('PRIMARY KEY (user_id)', 'CHECK ((authentication_version >= 2))')
            OR pg_get_constraintdef(oid) = 'FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE RESTRICT')) <> 3
        OR (SELECT count(*) FROM pg_index WHERE indrelid = state_table) <> 1
        OR NOT EXISTS (SELECT FROM pg_index i JOIN pg_class c ON c.oid = i.indexrelid
                       JOIN pg_am am ON am.oid = c.relam
                       WHERE i.indrelid = state_table AND c.relname = 'account_security_state_pkey'
                       AND am.amname = 'btree' AND i.indnatts = 1 AND i.indnkeyatts = 1
                       AND i.indpred IS NULL AND i.indexprs IS NULL AND i.indimmediate
                       AND pg_get_indexdef(i.indexrelid, 1, false) = 'user_id'
                       AND indisprimary AND indisunique AND indisvalid AND indisready AND indislive)
        OR (SELECT count(*) FROM pg_attribute WHERE attrelid = state_table
            AND attnum > 0 AND NOT attisdropped AND attnotnull) <> 3 THEN
        RAISE EXCEPTION 'Unexpected security-state constraints or primary index';
    END IF;
    IF EXISTS (SELECT FROM pg_class c CROSS JOIN LATERAL aclexplode(c.relacl) acl
               WHERE c.oid = state_table AND acl.grantee = 0)
    OR EXISTS (SELECT FROM pg_attribute a CROSS JOIN LATERAL aclexplode(a.attacl) acl
               WHERE a.attrelid = state_table AND acl.grantee = 0)
    OR EXISTS (
        SELECT FROM (VALUES ('SELECT'), ('INSERT'), ('UPDATE'), ('DELETE'), ('TRUNCATE'),
                            ('REFERENCES'), ('TRIGGER'), ('MAINTAIN')) p(privilege)
        WHERE has_table_privilege('raktsetu', state_table, p.privilege) IS DISTINCT FROM (p.privilege = 'SELECT')
           OR has_table_privilege('raktsetu', state_table, p.privilege || ' WITH GRANT OPTION')
    ) OR EXISTS (
        SELECT FROM pg_attribute a
        CROSS JOIN (VALUES ('SELECT'), ('INSERT'), ('UPDATE'), ('REFERENCES')) p(privilege)
        WHERE a.attrelid = state_table AND a.attnum > 0 AND NOT a.attisdropped
          AND (has_column_privilege('raktsetu', state_table, a.attnum, p.privilege) IS DISTINCT FROM
              (p.privilege IN ('SELECT', 'INSERT') OR
               (p.privilege = 'UPDATE' AND a.attname IN ('authentication_version', 'updated_at')))
           OR has_column_privilege('raktsetu', state_table, a.attnum, p.privilege || ' WITH GRANT OPTION'))
    ) THEN
        RAISE EXCEPTION 'Unexpected application security-state permissions';
    END IF;
END;
$verify$;
