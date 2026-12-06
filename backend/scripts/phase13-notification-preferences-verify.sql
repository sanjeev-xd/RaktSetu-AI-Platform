-- Shared checks. Included inside the migration and by post-migration inspection.
SET LOCAL standard_conforming_strings = on;
DO $verify$
DECLARE
    prefs regclass := 'public.notification_preferences'::regclass;
    receipts regclass := 'public.notification_delivery_receipts'::regclass;
    users_table regclass := 'public.users'::regclass;
    item record;
BEGIN
    IF EXISTS (SELECT FROM pg_class WHERE oid IN (prefs, receipts)
        AND (relowner <> 'raktsetu_schema_owner'::regrole::oid OR relkind <> 'r')) THEN
        RAISE EXCEPTION 'Phase D table ownership or kind is incorrect';
    END IF;
    FOR item IN SELECT * FROM (VALUES
        (prefs, 'notification_preferences_pkey', 'p', ARRAY['id'], NULL::text),
        (prefs, 'notification_preferences_user_id_fkey', 'f', ARRAY['user_id'], NULL),
        (prefs, 'uq_notification_preference', 'u', ARRAY['user_id','category','channel'], NULL),
        (prefs, 'ck_notification_preference_category', 'c', ARRAY['category'],
            $$category=ANYARRAY['EMERGENCY_REQUESTS','DONATION_INVITATIONS','ELIGIBILITY_REMINDERS','REWARD_REMINDERS','ANNOUNCEMENTS','INVENTORY_REMINDERS']$$),
        (prefs, 'ck_notification_preference_channel', 'c', ARRAY['channel'], $$channel='IN_APP'$$),
        (prefs, 'ck_notification_preference_revision', 'c', ARRAY['revision'], 'revision>0'),
        (prefs, 'ck_notification_preference_timestamps', 'c', ARRAY['created_at','updated_at'], 'updated_at>=created_at'),
        (receipts, 'notification_delivery_receipts_pkey', 'p', ARRAY['event_key'], NULL),
        (receipts, 'notification_delivery_receipts_recipient_user_id_fkey', 'f', ARRAY['recipient_user_id'], NULL)
    ) expected(rel, constraint_name, kind, columns, expression) LOOP
        IF NOT EXISTS (
            SELECT FROM pg_constraint c
            WHERE c.conrelid = item.rel AND c.conname = item.constraint_name AND c.contype::text = item.kind
              AND c.convalidated AND c.conenforced AND NOT c.condeferrable
              AND ARRAY(SELECT a.attname::text FROM unnest(c.conkey) WITH ORDINALITY k(num, pos)
                        JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = k.num
                        ORDER BY CASE WHEN item.kind = 'c' THEN k.num ELSE k.pos END) = item.columns
              AND (item.kind <> 'f' OR (c.confrelid = users_table AND c.confdeltype = 'c'
                  AND c.confupdtype = 'a' AND c.confmatchtype = 's'
                  AND c.confkey = ARRAY[(SELECT attnum FROM pg_attribute WHERE attrelid = users_table AND attname = 'id')]))
              AND (item.kind <> 'c' OR regexp_replace(
                  regexp_replace(pg_get_expr(c.conbin, c.conrelid), '::(character varying|text|bigint|integer)(\[\])?', '', 'g'),
                  '[[:space:]()]', '', 'g') = item.expression)
        ) THEN
            RAISE EXCEPTION 'Unexpected constraint definition: %', item.constraint_name;
        END IF;
    END LOOP;
    IF (SELECT count(*) FROM pg_constraint WHERE conrelid IN (prefs, receipts) AND contype IN ('p','u','f','c')) <> 9
       OR EXISTS (SELECT FROM pg_attribute WHERE attrelid IN (prefs, receipts) AND attnum > 0
                   AND (attisdropped OR NOT attnotnull)) THEN
        RAISE EXCEPTION 'Unexpected constraints or nullable Phase D columns';
    END IF;
    FOR item IN SELECT * FROM (VALUES
        (prefs, 'notification_preferences_pkey', true, true, 'id'),
        (prefs, 'uq_notification_preference', true, false, 'user_id, category, channel'),
        (receipts, 'notification_delivery_receipts_pkey', true, true, 'event_key'),
        (receipts, 'ix_notification_receipts_recipient', false, false, 'recipient_user_id')
    ) expected(rel, index_name, is_unique, is_primary, columns) LOOP
        IF NOT EXISTS (
            SELECT FROM pg_index i JOIN pg_class idx ON idx.oid = i.indexrelid
            WHERE i.indrelid = item.rel AND idx.relname = item.index_name
              AND i.indisvalid AND i.indisready AND i.indislive
              AND i.indisunique = item.is_unique AND i.indisprimary = item.is_primary
              AND pg_get_indexdef(i.indexrelid) = 'CREATE ' || CASE WHEN item.is_unique THEN 'UNIQUE ' ELSE '' END
                  || 'INDEX ' || item.index_name || ' ON ' || item.rel::regclass::text
                  || ' USING btree (' || item.columns || ')'
        ) THEN
            RAISE EXCEPTION 'Unexpected index definition: %', item.index_name;
        END IF;
    END LOOP;
    IF (SELECT count(*) FROM pg_index WHERE indrelid IN (prefs, receipts)) <> 4 THEN
        RAISE EXCEPTION 'Unexpected Phase D index count';
    END IF;
    IF EXISTS (
        SELECT FROM pg_class c CROSS JOIN LATERAL aclexplode(c.relacl) acl
        WHERE c.oid IN (prefs, receipts) AND acl.grantee = 0
    ) OR EXISTS (
        SELECT FROM pg_attribute a CROSS JOIN LATERAL aclexplode(a.attacl) acl
        WHERE a.attrelid IN (prefs, receipts) AND a.attnum > 0 AND NOT a.attisdropped AND acl.grantee = 0
    ) OR EXISTS (
        SELECT FROM (VALUES (prefs), (receipts)) t(rel)
        CROSS JOIN (VALUES ('SELECT'),('INSERT'),('UPDATE'),('DELETE'),('TRUNCATE'),('REFERENCES'),('TRIGGER'),('MAINTAIN')) p(priv)
        WHERE has_table_privilege('raktsetu', t.rel, p.priv)
                IS DISTINCT FROM (p.priv = 'INSERT' OR (t.rel = prefs AND p.priv = 'SELECT'))
           OR has_table_privilege('raktsetu', t.rel, p.priv || ' WITH GRANT OPTION')
    ) OR EXISTS (
        SELECT FROM pg_attribute a
        CROSS JOIN (VALUES ('SELECT'),('INSERT'),('UPDATE'),('REFERENCES')) p(priv)
        WHERE a.attrelid IN (prefs, receipts) AND a.attnum > 0 AND NOT a.attisdropped
          AND (has_column_privilege('raktsetu', a.attrelid, a.attnum, p.priv) IS DISTINCT FROM (
                p.priv = 'INSERT' OR (a.attrelid = prefs AND (p.priv = 'SELECT'
                OR (p.priv = 'UPDATE' AND a.attname IN ('enabled','revision','updated_at')))))
            OR has_column_privilege('raktsetu', a.attrelid, a.attnum, p.priv || ' WITH GRANT OPTION'))
    ) THEN
        RAISE EXCEPTION 'Unexpected Phase D runtime privileges or grant options';
    END IF;
END
$verify$;
