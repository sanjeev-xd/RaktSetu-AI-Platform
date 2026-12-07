DO $lifecycle_verify$
DECLARE
    requests regclass := 'public.account_deletion_requests'::regclass;
    events regclass := 'public.account_lifecycle_events'::regclass;
    guard_function regprocedure := 'public.enforce_account_deletion_transition()'::regprocedure;
    expected record;
BEGIN
    IF (SELECT count(*) FROM pg_class WHERE oid IN ('public.account_deletion_requests'::regclass,
           'public.account_lifecycle_events'::regclass) AND relowner = 'raktsetu_schema_owner'::regrole) <> 2
       OR (SELECT count(*) FROM pg_constraint WHERE conrelid IN (requests, events)
           AND contype IN ('c','f','p','u') AND convalidated AND conenforced) <> 21
       OR (SELECT count(*) FROM pg_constraint WHERE conrelid IN (requests, events)
           AND contype IN ('c','f','p','u')) <> 21
       OR NOT EXISTS (SELECT FROM pg_index WHERE indexrelid = 'public.account_deletion_active_user'::regclass
           AND indisunique AND indisvalid AND indisready AND indislive AND indpred IS NOT NULL)
       OR has_table_privilege('raktsetu', 'public.account_deletion_requests', 'UPDATE,DELETE,TRUNCATE')
       OR has_table_privilege('raktsetu', 'public.account_lifecycle_events', 'SELECT,UPDATE,DELETE,TRUNCATE')
       OR has_column_privilege('raktsetu', 'public.account_deletion_requests', 'user_id', 'UPDATE')
       OR NOT has_table_privilege('raktsetu', 'public.account_lifecycle_events', 'INSERT') THEN
        RAISE EXCEPTION 'Unexpected lifecycle schema or privileges';
    END IF;
    FOR expected IN SELECT * FROM (VALUES
        (requests, 'account_deletion_requests_pkey', true, true, ARRAY['id'], NULL::text),
        (requests, 'account_deletion_active_user', true, false, ARRAY['user_id'],
            $$state=ANYARRAY['PENDING_REVIEW','RECOVERY_PERIOD']$$),
        (requests, 'account_deletion_history', false, false, ARRAY['user_id','requested_at DESC','id DESC'], NULL),
        (requests, 'account_deletion_review_queue', false, false, ARRAY['state','requested_at DESC','id DESC'], NULL),
        (events, 'account_lifecycle_events_pkey', true, true, ARRAY['id'], NULL),
        (events, 'account_lifecycle_events_request_id_revision_key', true, false, ARRAY['request_id','revision'], NULL)
    ) i(rel, name, unique_key, primary_key, columns, predicate) LOOP
        IF NOT EXISTS (
            SELECT FROM pg_index i JOIN pg_class c ON c.oid = i.indexrelid
            JOIN pg_am am ON am.oid = c.relam
            WHERE i.indrelid = expected.rel AND c.relname = expected.name AND am.amname = 'btree'
              AND i.indisunique = expected.unique_key AND i.indisprimary = expected.primary_key
              AND i.indisvalid AND i.indisready AND i.indislive AND i.indimmediate AND NOT i.indnullsnotdistinct
              AND i.indnatts = i.indnkeyatts AND i.indexprs IS NULL
              AND split_part(pg_get_indexdef(i.indexrelid), ' WHERE ', 1) =
                    'CREATE ' || (CASE WHEN expected.unique_key THEN 'UNIQUE ' ELSE '' END)
                    || 'INDEX ' || expected.name || ' ON ' || expected.rel::text
                    || ' USING btree (' || array_to_string(expected.columns, ', ') || ')'
              AND regexp_replace(regexp_replace(pg_get_expr(i.indpred, i.indrelid),
                    '::(character varying|text)(\[\])?', '', 'g'), '[[:space:]()]', '', 'g')
                    IS NOT DISTINCT FROM expected.predicate
        ) THEN
            RAISE EXCEPTION 'Unexpected lifecycle index definition: %', expected.name;
        END IF;
    END LOOP;
    FOR expected IN SELECT * FROM (VALUES
        (requests, 'ck_deletion_role', ARRAY['role']),
        (requests, 'ck_deletion_state', ARRAY['state']),
        (requests, 'ck_deletion_order', ARRAY['requested_at','updated_at']),
        (requests, 'ck_deletion_revision', ARRAY['revision']),
        (requests, 'ck_deletion_deadline_presence', ARRAY['recovery_deadline','state']),
        (requests, 'ck_deletion_deadline_minimum', ARRAY['recovery_deadline','requested_at']),
        (requests, 'ck_deletion_recovery_before_deadline', ARRAY['recovery_deadline','state','updated_at']),
        (requests, 'ck_deletion_rejection_reason', ARRAY['review_reason','state']),
        (requests, 'ck_deletion_reason_content', ARRAY['review_reason']),
        (requests, 'ck_deletion_reviewer', ARRAY['reviewed_by','role','state']),
        (requests, 'ck_deletion_donor_state', ARRAY['role','state']),
        (events, 'ck_lifecycle_event_revision', ARRAY['revision']),
        (events, 'ck_lifecycle_event_state', ARRAY['state']),
        (events, 'ck_lifecycle_event_deadline', ARRAY['recovery_deadline','state'])
    ) checks(rel, name, columns) LOOP
        IF NOT EXISTS (
            SELECT FROM pg_constraint c
            WHERE c.conrelid = expected.rel AND c.conname = expected.name AND c.contype = 'c'
              AND c.convalidated AND c.conenforced
              AND ARRAY(SELECT a.attname::text FROM pg_attribute a
                        WHERE a.attrelid = c.conrelid AND a.attnum = ANY(c.conkey)
                        ORDER BY a.attname::text COLLATE "C") = expected.columns
        ) THEN
            RAISE EXCEPTION 'Unexpected lifecycle check constraint: %', expected.name;
        END IF;
    END LOOP;
    IF (SELECT array_agg(attname::text ORDER BY attname::text COLLATE "C") FROM pg_attribute
        WHERE attrelid = requests AND attnum > 0 AND NOT attisdropped AND attnotnull)
           IS DISTINCT FROM ARRAY['id','requested_at','revision','role','state','updated_at','user_id']
       OR (SELECT array_agg(attname::text ORDER BY attname::text COLLATE "C") FROM pg_attribute
           WHERE attrelid = events AND attnum > 0 AND NOT attisdropped AND attnotnull)
           IS DISTINCT FROM ARRAY['actor_id','id','occurred_at','request_id','revision','state'] THEN
        RAISE EXCEPTION 'Unexpected lifecycle required columns';
    END IF;
    FOR expected IN SELECT * FROM (VALUES
        (requests, 'user_id', 'public.users'::regclass),
        (requests, 'reviewed_by', 'public.users'::regclass),
        (events, 'actor_id', 'public.users'::regclass),
        (events, 'request_id', requests)
    ) f(rel, column_name, parent) LOOP
        IF NOT EXISTS (
            SELECT FROM pg_constraint c
            JOIN pg_attribute child ON child.attrelid = c.conrelid AND ARRAY[child.attnum] = c.conkey
            JOIN pg_attribute parent ON parent.attrelid = c.confrelid AND ARRAY[parent.attnum] = c.confkey
            WHERE c.conrelid = expected.rel AND child.attname = expected.column_name
              AND c.contype = 'f' AND c.confrelid = expected.parent AND parent.attname = 'id'
              AND c.confdeltype = 'r' AND c.confupdtype = 'a' AND c.confmatchtype = 's'
              AND c.convalidated AND c.conenforced AND NOT c.condeferrable
        ) THEN
            RAISE EXCEPTION 'Unexpected lifecycle foreign key on %', expected.column_name;
        END IF;
    END LOOP;
    IF NOT EXISTS (SELECT FROM pg_proc WHERE oid = guard_function
                   AND proowner = 'raktsetu_schema_owner'::regrole AND NOT prosecdef
                   AND proconfig = ARRAY['search_path=pg_catalog'] AND prorettype = 'trigger'::regtype)
       OR has_function_privilege('raktsetu', guard_function, 'EXECUTE')
       OR EXISTS (SELECT FROM pg_proc p CROSS JOIN LATERAL
                  aclexplode(coalesce(p.proacl, acldefault('f', p.proowner))) acl
                  WHERE p.oid = guard_function AND acl.grantee = 0)
       OR NOT EXISTS (SELECT FROM pg_trigger WHERE tgrelid = requests AND tgfoid = guard_function
                      AND tgname = 'account_deletion_transition_guard' AND tgtype = 23
                      AND tgqual IS NULL AND tgnargs = 0 AND tgenabled = 'O' AND NOT tgisinternal)
       OR (SELECT count(*) FROM pg_trigger WHERE tgrelid IN (requests, events) AND NOT tgisinternal) <> 1
       OR (SELECT count(*) FROM pg_index WHERE indrelid IN (requests, events)) <> 6
       OR (SELECT count(*) FROM pg_index WHERE indrelid IN (requests, events)
           AND indisvalid AND indisready AND indislive) <> 6 THEN
        RAISE EXCEPTION 'Unexpected lifecycle indexes or transition guard';
    END IF;
    IF NOT EXISTS (
        SELECT FROM pg_constraint c WHERE c.conrelid = events AND c.contype = 'u'
          AND c.conindid = 'public.account_lifecycle_events_request_id_revision_key'::regclass
          AND c.convalidated AND c.conenforced AND NOT c.condeferrable
    ) THEN
        RAISE EXCEPTION 'Unexpected lifecycle event uniqueness';
    END IF;
    IF EXISTS (SELECT FROM pg_class c CROSS JOIN LATERAL aclexplode(c.relacl) acl
               WHERE c.oid IN (requests, events) AND acl.grantee = 0)
    OR EXISTS (SELECT FROM pg_attribute a CROSS JOIN LATERAL aclexplode(a.attacl) acl
               WHERE a.attrelid IN (requests, events) AND acl.grantee = 0)
    OR EXISTS (
        SELECT FROM (VALUES (requests), (events)) t(rel)
        CROSS JOIN (VALUES ('SELECT'), ('INSERT'), ('UPDATE'), ('DELETE'), ('TRUNCATE'),
                           ('REFERENCES'), ('TRIGGER'), ('MAINTAIN')) p(privilege)
        WHERE has_table_privilege('raktsetu', rel, privilege) IS DISTINCT FROM
              (privilege = 'INSERT' OR (rel = requests AND privilege = 'SELECT'))
           OR has_table_privilege('raktsetu', rel, privilege || ' WITH GRANT OPTION')
    ) OR EXISTS (
        SELECT FROM pg_attribute a
        CROSS JOIN (VALUES ('SELECT'), ('INSERT'), ('UPDATE'), ('REFERENCES')) p(privilege)
        WHERE a.attrelid IN (requests, events) AND a.attnum > 0 AND NOT a.attisdropped
          AND (has_column_privilege('raktsetu', a.attrelid, a.attnum, privilege) IS DISTINCT FROM
              (privilege = 'INSERT' OR (a.attrelid = requests AND (privilege = 'SELECT'
                  OR (privilege = 'UPDATE' AND a.attname IN
                      ('state','updated_at','recovery_deadline','reviewed_by','review_reason','revision')))))
               OR has_column_privilege('raktsetu', a.attrelid, a.attnum, privilege || ' WITH GRANT OPTION'))
    ) THEN
        RAISE EXCEPTION 'Unexpected lifecycle table or column grants';
    END IF;
END;
$lifecycle_verify$;
