DO $verify$
DECLARE
    participation regclass := 'public.public_blood_assistance_participation'::regclass;
    requests regclass := 'public.public_blood_assistance_requests'::regclass;
    events regclass := 'public.public_blood_assistance_events'::regclass;
    decision_guard regprocedure := 'public.guard_blood_assistance_decision()'::regprocedure;
    expected record;
BEGIN
    IF (SELECT count(*) FROM pg_attribute WHERE attrelid IN (participation,requests,events)
        AND attnum>0 AND NOT attisdropped) <> 27 THEN
        RAISE EXCEPTION 'Unexpected assistance column inventory';
    END IF;
    FOR expected IN SELECT * FROM (VALUES
        (participation,'hospital_id','uuid',true,NULL),
        (participation,'participating','boolean',true,'^false$'),
        (requests,'id','uuid',true,NULL),
        (requests,'hospital_id','uuid',true,NULL),
        (requests,'city','character varying(100)',true,NULL),
        (requests,'blood_group','character varying(12)',true,NULL),
        (requests,'component','character varying(16)',true,NULL),
        (requests,'units','integer',true,NULL),
        (requests,'reported_urgency','character varying(12)',true,NULL),
        (requests,'encrypted_contact','character varying(700)',true,NULL),
        (requests,'submission_digest','character varying(43)',true,NULL),
        (requests,'payload_fingerprint','character varying(43)',true,NULL),
        (requests,'tracking_digest','character varying(43)',true,NULL),
        (requests,'tracking_key_version','integer',true,NULL),
        (requests,'tracking_expires_at','timestamp with time zone',true,NULL),
        (requests,'submitted_at','timestamp with time zone',true,NULL),
        (requests,'state','character varying(24)',true,'^''PENDING_VERIFICATION''::character varying$'),
        (requests,'revision','bigint',true,'^(1|''1''::bigint|[(]1[)]::bigint)$'),
        (requests,'official_request_id','uuid',false,NULL),
        (requests,'decided_by','uuid',false,NULL),
        (requests,'decided_at','timestamp with time zone',false,NULL),
        (requests,'rejection_reason','character varying(300)',false,NULL),
        (events,'request_id','uuid',true,NULL),
        (events,'revision','bigint',true,NULL),
        (events,'state','character varying(24)',true,NULL),
        (events,'actor_id','uuid',false,NULL),
        (events,'occurred_at','timestamp with time zone',true,NULL)
    ) AS c(rel,col,data_type,required,default_pattern) LOOP
        IF NOT EXISTS (SELECT FROM pg_attribute a LEFT JOIN pg_attrdef d
            ON d.adrelid=a.attrelid AND d.adnum=a.attnum
            WHERE a.attrelid=expected.rel AND a.attname=expected.col AND a.attnum>0 AND NOT a.attisdropped
              AND format_type(a.atttypid,a.atttypmod)=expected.data_type AND a.attnotnull=expected.required
              AND a.attgenerated='' AND a.attidentity=''
              AND ((expected.default_pattern IS NULL AND d.oid IS NULL)
                   OR pg_get_expr(d.adbin,d.adrelid) ~ expected.default_pattern)) THEN
            RAISE EXCEPTION 'Unexpected assistance column: %.%', expected.rel, expected.col;
        END IF;
    END LOOP;
    IF (SELECT count(*) FROM pg_class WHERE oid IN (participation,requests,events)
        AND relkind = 'r' AND relowner = 'raktsetu_schema_owner'::regrole) <> 3
       OR (SELECT count(*) FROM pg_constraint WHERE conrelid IN (participation,requests,events)
           AND contype IN ('p','u','f','c') AND convalidated AND conenforced AND NOT condeferrable) <> 16
       OR EXISTS (SELECT FROM pg_constraint WHERE conrelid IN (participation,requests,events)
                  AND contype = 'f' AND (confdeltype <> 'r' OR confupdtype <> 'a')) THEN
        RAISE EXCEPTION 'Unexpected assistance ownership or constraints';
    END IF;
    FOR expected IN SELECT * FROM (VALUES
        (participation,'hospital_id','public.hospital_profiles'),
        (requests,'hospital_id','public.hospital_profiles'),
        (requests,'official_request_id','public.blood_requests'),
        (requests,'decided_by','public.users'),
        (events,'request_id','public.public_blood_assistance_requests'),
        (events,'actor_id','public.users')
    ) f(rel,column_name,parent) LOOP
        IF NOT EXISTS (SELECT FROM pg_constraint c
            JOIN pg_attribute a ON a.attrelid=c.conrelid AND c.conkey=ARRAY[a.attnum]
            JOIN pg_attribute parent ON parent.attrelid=c.confrelid AND c.confkey=ARRAY[parent.attnum]
            WHERE c.conrelid=expected.rel AND a.attname=expected.column_name AND c.contype='f'
              AND c.confrelid=expected.parent::regclass AND parent.attname='id') THEN
            RAISE EXCEPTION 'Unexpected assistance foreign key: %.%', expected.rel, expected.column_name;
        END IF;
    END LOOP;
    IF (SELECT count(*) FROM pg_constraint WHERE contype='c' AND (
           (conrelid=requests AND conname IN ('ck_assistance_fields','ck_assistance_credentials','ck_assistance_decision'))
           OR (conrelid=events AND conname='ck_assistance_event'))) <> 4 THEN
        RAISE EXCEPTION 'Unexpected assistance CHECK constraints';
    END IF;
    FOR expected IN SELECT * FROM (VALUES
        (participation,'public_blood_assistance_participation_pkey',true,true,'hospital_id'),
        (requests,'public_blood_assistance_requests_pkey',true,true,'id'),
        (requests,'public_blood_assistance_requests_submission_digest_key',true,false,'submission_digest'),
        (requests,'public_blood_assistance_requests_tracking_digest_key',true,false,'tracking_digest'),
        (requests,'public_blood_assistance_requests_official_request_id_key',true,false,'official_request_id'),
        (requests,'ix_assistance_hospital_state_date',false,false,'hospital_id, state, submitted_at DESC, id DESC'),
        (requests,'ix_assistance_hospital_date',false,false,'hospital_id, submitted_at DESC, id DESC'),
        (events,'public_blood_assistance_events_pkey',true,true,'request_id, revision')
    ) i(rel,name,unique_key,primary_key,columns) LOOP
        IF NOT EXISTS (SELECT FROM pg_index i JOIN pg_class c ON c.oid=i.indexrelid
            WHERE i.indrelid=expected.rel AND c.relname=expected.name
              AND i.indisvalid AND i.indisready AND i.indislive AND i.indimmediate AND NOT i.indnullsnotdistinct
              AND i.indisunique=expected.unique_key AND i.indisprimary=expected.primary_key
              AND pg_get_indexdef(i.indexrelid) =
                'CREATE ' || (CASE WHEN expected.unique_key THEN 'UNIQUE ' ELSE '' END) || 'INDEX ' || expected.name
                || ' ON ' || expected.rel::text || ' USING btree (' || expected.columns || ')') THEN
            RAISE EXCEPTION 'Unexpected assistance index: %', expected.name;
        END IF;
    END LOOP;
    IF (SELECT count(*) FROM pg_index WHERE indrelid IN (participation,requests,events)) <> 8
       OR NOT EXISTS (SELECT FROM pg_proc WHERE oid=decision_guard AND proowner='raktsetu_schema_owner'::regrole
                      AND NOT prosecdef AND proconfig=ARRAY['search_path=pg_catalog'] AND prorettype='trigger'::regtype)
       OR NOT EXISTS (SELECT FROM pg_trigger WHERE tgrelid=requests AND tgfoid=decision_guard
                      AND tgname='assistance_decision_guard' AND NOT tgisinternal AND tgtype=23 AND tgenabled='O'
                      AND tgqual IS NULL AND tgnargs=0 AND tgattr=''::int2vector
                      AND pg_get_triggerdef(oid) =
                          'CREATE TRIGGER assistance_decision_guard BEFORE INSERT OR UPDATE ON '
                          || 'public.public_blood_assistance_requests FOR EACH ROW '
                          || 'EXECUTE FUNCTION public.guard_blood_assistance_decision()')
       OR has_function_privilege('raktsetu',decision_guard,'EXECUTE')
       OR (SELECT count(*) FROM pg_trigger WHERE tgrelid IN (participation,requests,events) AND NOT tgisinternal) <> 1
       OR EXISTS (SELECT FROM pg_proc p CROSS JOIN LATERAL
                  aclexplode(coalesce(p.proacl,acldefault('f',p.proowner))) acl
                  WHERE p.oid=decision_guard AND acl.grantee<>p.proowner) THEN
        RAISE EXCEPTION 'Unexpected assistance trigger, function, or index inventory';
    END IF;
    IF EXISTS (SELECT FROM pg_class c CROSS JOIN LATERAL aclexplode(c.relacl) acl
               WHERE c.oid IN (participation,requests,events)
                 AND acl.grantee NOT IN (c.relowner,'raktsetu'::regrole))
       OR EXISTS (SELECT FROM pg_attribute a CROSS JOIN LATERAL aclexplode(a.attacl) acl
                  WHERE a.attrelid IN (participation,requests,events)
                    AND acl.grantee NOT IN ('raktsetu_schema_owner'::regrole,'raktsetu'::regrole))
       OR EXISTS (
            SELECT FROM (VALUES (participation),(requests),(events)) t(rel)
            CROSS JOIN (VALUES ('SELECT'),('INSERT'),('UPDATE'),('DELETE'),('TRUNCATE'),
                              ('REFERENCES'),('TRIGGER'),('MAINTAIN')) p(privilege)
            WHERE has_table_privilege('raktsetu',rel,privilege) IS DISTINCT FROM
                   ((privilege='SELECT' AND rel<>events) OR (privilege='INSERT' AND rel<>requests))
               OR has_table_privilege('raktsetu',rel,privilege || ' WITH GRANT OPTION')
       ) OR EXISTS (
            SELECT FROM pg_attribute a
            CROSS JOIN (VALUES ('SELECT'),('INSERT'),('UPDATE'),('REFERENCES')) p(privilege)
            WHERE a.attrelid IN (participation,requests,events) AND a.attnum>0 AND NOT a.attisdropped
              AND (has_column_privilege('raktsetu',a.attrelid,a.attnum,privilege) IS DISTINCT FROM (
                  (privilege='SELECT' AND a.attrelid<>events)
                  OR (privilege='INSERT' AND (a.attrelid<>requests OR a.attname IN
                     ('id','hospital_id','city','blood_group','component','units','reported_urgency','encrypted_contact',
                      'submission_digest','payload_fingerprint','tracking_digest','tracking_key_version',
                      'tracking_expires_at','submitted_at')))
                  OR (privilege='UPDATE' AND ((a.attrelid=participation AND a.attname='participating')
                    OR (a.attrelid=requests AND a.attname IN
                       ('state','revision','official_request_id','decided_by','decided_at','rejection_reason')))))
                OR has_column_privilege('raktsetu',a.attrelid,a.attnum,privilege || ' WITH GRANT OPTION'))
       ) THEN
        RAISE EXCEPTION 'Unexpected assistance ACL';
    END IF;
END;
$verify$;
