"""Local-only PostgreSQL 18 rehearsal. No target, DSN or credentials accepted."""
import os
from pathlib import Path
import runpy
import secrets
import socket
import subprocess
import tempfile

from migrate import HERE, generate

ROOT = HERE.parents[1]
PG = Path(os.environ.get('ProgramFiles', r'C:\Program Files')) / 'PostgreSQL/18/bin'
ENV = {k:v for k,v in os.environ.items() if k.upper() in
       {'WINDIR','SYSTEMROOT','SYSTEMDRIVE','PATH','PATHEXT','COMSPEC','USERPROFILE','TEMP','TMP','APPDATA','LOCALAPPDATA','PROGRAMFILES'}}
ENV.update(PGCLIENTENCODING='UTF8', PGCONNECT_TIMEOUT='4', PGSSLMODE='disable')
ADMIN = 'lab_' + secrets.token_hex(8)
APP = 'raktsetu_persistent_app'
MIG = 'raktsetu_migrator'
DB = 'raktsetu_demo'
PASSWORDS = {name: secrets.token_urlsafe(32) for name in (ADMIN,APP,MIG)}


def require(ok, label):
    if not ok:
        raise RuntimeError(label)


def exercise(root, port, jar):
    addr = ['-h','127.0.0.1','-p',str(port)]
    def sql(statement, role=MIG, db=DB, fail=None, extra=None):
        proc = subprocess.run([PG/'psql.exe','-X','-qAt','-w','-v','ON_ERROR_STOP=1',
                               '-v','VERBOSITY=verbose',*addr,'-U',role,'-d',db],
                              input=statement, env=ENV | {'PGPASSWORD': PASSWORDS[role]} | (extra or {}),
                              capture_output=True, text=True, encoding='utf8', timeout=90)
        if fail:
            require(proc.returncode != 0 and fail in proc.stderr, 'unexpected rejection status: '+fail)
        elif proc.returncode:
            import re
            errors = re.findall(r'ERROR:\s+([0-9A-Z]{5})',proc.stderr)
            raise RuntimeError('psql failure, SQLSTATE '+str(errors))
        return proc.stdout.strip()

    require(Path(sql('SHOW data_directory;',ADMIN,'postgres')).resolve()==(root/'data').resolve(),'wrong cluster')
    sql('CREATE DATABASE raktsetu_demo;',ADMIN,'postgres')
    sql((HERE/'provision.sql').read_text(), ADMIN)
    for name in (APP,MIG):
        sql(f"ALTER ROLE {name} PASSWORD '{PASSWORDS[name]}';",ADMIN)
    plan=generate()
    sql(plan.replace('INSERT INTO raktsetu_meta.migrations(version,sha256) VALUES (2,',
                     'SELECT 1/0; INSERT INTO raktsetu_meta.migrations(version,sha256) VALUES (2,'),fail='22012')
    require(sql("SELECT count(*) FROM pg_tables WHERE schemaname='public';")=='0','rollback')
    sql(plan)
    sql(plan)
    sql(generate(True))
    sql(plan.replace("AND sha256 <> '","AND sha256 <> 'changed"),fail='checksum mismatch')
    sql(plan,APP,fail='42501')
    print('PASS migrations: rollback, rerun, checksums, role and catalog verification',flush=True)
    bootstrap=(HERE/'initialize.sql').read_text()
    password,digest=sql("""WITH secret AS (SELECT encode(public.gen_random_bytes(24),'hex') AS value)
        SELECT value,public.crypt(value,public.gen_salt('bf',12)) FROM secret;""").split('|')
    admin={'RAKTSETU_DEMO_ADMIN_BCRYPT':digest}
    sql(bootstrap,extra={'RAKTSETU_DEMO_ADMIN_BCRYPT':'invalid'},fail='valid cost-12')
    sql(bootstrap,extra=admin)
    sql(bootstrap,extra=admin,fail='Refusing to replace')
    require(sql('SELECT count(*) FROM public.users;',APP)=='1','admin count')
    print('PASS one-time synthetic administrator',flush=True)


    seed=(HERE/'seed.sql').read_text()
    sql(seed)
    sql(seed,fail='freshly initialized')
    sql('CREATE TABLE public.forbidden(id int);',APP,fail='42501')
    sql('DELETE FROM public.admin_audit_logs;',APP,fail='42501')
    sql('UPDATE public.donor_reward_events SET reward_key=reward_key;',APP,fail='42501')
    sql('DELETE FROM public.donor_reward_events;',MIG,fail='append-only')
    sql("UPDATE public.public_blood_assistance_requests SET encrypted_contact='invalid';",APP,fail='42501')
    sql("""INSERT INTO public.public_blood_assistance_requests
           (id,hospital_id,city,blood_group,component,units,reported_urgency,encrypted_contact,
           submission_digest,payload_fingerprint,tracking_digest,tracking_key_version,tracking_expires_at,submitted_at)
           SELECT gen_random_uuid(),id,'Demo City','O_POSITIVE','RBC',1,'ROUTINE',repeat('A',40),
           repeat('A',43),repeat('B',42)||'A',repeat('C',42)||'A',1,now()+interval '1 day',now()
           FROM public.hospital_profiles;""",APP)
    sql("UPDATE public.public_blood_assistance_requests SET revision=9;",APP,fail='Invalid assistance decision')
    sql("UPDATE public.blood_bank_inventory SET blood_bank_profile_id=gen_random_uuid();",APP,fail='23503')
    sql("UPDATE public.users SET email='admin@example.invalid' WHERE role='DONOR';",APP,fail='23505')
    from concurrent.futures import ThreadPoolExecutor
    update="""UPDATE public.blood_bank_inventory SET available_units=available_units-1,
              version=version+1 WHERE version=0 RETURNING available_units;"""
    with ThreadPoolExecutor(2) as jobs:
        results=list(jobs.map(lambda _: sql(update,APP),range(2)))
    require(sorted(results)==['','2'],'only one optimistic update may win')
    require(sql("SELECT available_units FROM public.blood_bank_inventory;",APP)=='2','stale inventory update')
    print('PASS seed, ACLs, reward/assistance guards, unique, FK and stale version',flush=True)

    archive=root/'synthetic.dump'
    restore='raktsetu_restore'
    auth=ENV | {'PGPASSWORD':PASSWORDS[ADMIN]}
    subprocess.run([PG/'pg_dump.exe',*addr,'-U',ADMIN,'-w','-Fc','-f',archive,DB],
                   env=auth,check=True,timeout=90)
    sql('CREATE DATABASE raktsetu_restore;',ADMIN,'postgres')
    sql("""REVOKE ALL ON DATABASE raktsetu_restore FROM PUBLIC;
           GRANT CONNECT ON DATABASE raktsetu_restore TO raktsetu_migrator, raktsetu_persistent_app;""",ADMIN,restore)
    subprocess.run([PG/'pg_restore.exe',*addr,'-U',ADMIN,'-w','--single-transaction','-d',restore,archive],
                   env=auth,check=True,timeout=90)
    sql(generate(True),MIG,restore)
    sql('DELETE FROM public.admin_audit_logs;',APP,restore,fail='42501')
    sql('DELETE FROM public.donor_reward_events;',MIG,restore,fail='append-only')
    names=sql("SELECT schemaname||'.'||tablename FROM pg_tables WHERE schemaname IN ('public','raktsetu_meta') ORDER BY 1;",ADMIN).splitlines()
    import re
    require(len(names)==34 and all(re.fullmatch('[a-z_]+[.][a-z_]+',n) for n in names),'unexpected tables')
    fingerprint=' UNION ALL '.join(
        f"SELECT '{n}',count(*),md5(coalesce(string_agg(to_jsonb(t)::text,'|' ORDER BY to_jsonb(t)::text),'')) FROM {n} t"
        for n in names)+' ORDER BY 1;'
    require(sql(fingerprint,ADMIN)==sql(fingerprint,ADMIN,restore),'restored records mismatch')
    print('PASS backup/restore all 34 tables, checksums, privileges and triggers',flush=True)
    if jar:
        def disconnect_lab_pool():
            # Only idle connections to our disposable DB under its random SCRAM secret.
            require(Path(sql('SHOW data_directory;',ADMIN,'postgres')).resolve()==(root/'data').resolve(),
                    'cluster changed')
            closed=sql("""SELECT pg_terminate_backend(pid,5000) FROM pg_stat_activity
                          WHERE datname=current_database() AND usename='raktsetu_persistent_app'
                          AND application_name='phase3_lab' AND state='idle';""",ADMIN)
            require('t' in closed.splitlines(),'no idle lab connection')
        check_backend(root,port,jar,password,disconnect_lab_pool)


def check_backend(root,port,jar,password,disconnect_lab_pool):
    import base64
    import time
    import json
    from urllib.request import build_opener, ProxyHandler, Request
    with socket.socket() as sock:
        sock.bind(('127.0.0.1',0))
        http_port=sock.getsockname()[1]
    key=lambda: base64.b64encode(secrets.token_bytes(32)).decode()
    env=ENV | dict(SPRING_PROFILES_ACTIVE='prod',SERVER_ADDRESS='127.0.0.1',SERVER_PORT=str(http_port),
                    DB_URL=f'jdbc:postgresql://127.0.0.1:{port}/{DB}?sslmode=disable&ApplicationName=phase3_lab',
                    DB_USERNAME=APP,DB_PASSWORD=PASSWORDS[APP],JWT_SECRET_BASE64=key(),
                    APP_CORS_ALLOWED_ORIGINS='http://127.0.0.1:5173',
                    APP_ASSISTANCE_CONTACT_KEY=key(),APP_ASSISTANCE_TRACKING_KEYS='1:'+key(),
                    RAKTSETU_AI_SERVICE_TOKEN=secrets.token_urlsafe(32),
                    SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE='3',SPRING_DATASOURCE_HIKARI_MINIMUMIDLE='0')
    logfile=root/'java.log'
    with logfile.open('wb') as output:
        process=subprocess.Popen(['java','-jar',str(jar)],env=env,cwd=root,stdout=output,stderr=output)
        try:
            for _ in range(240):
                require(process.poll() is None,'backend validation failed')
                if b'Started RaktSetuApplication' in logfile.read_bytes():
                    with build_opener(ProxyHandler({})).open(f'http://127.0.0.1:{http_port}/api/health',timeout=10) as response:
                        require(response.status==200,'health check')
                    print('PASS prod Hibernate validate and loopback backend health',flush=True)
                    base=f'http://127.0.0.1:{http_port}/api'
                    client=build_opener(ProxyHandler({}))
                    body=json.dumps(dict(email='admin@example.invalid',password=password)).encode()
                    request=Request(base+'/auth/login',data=body,headers={'Content-Type':'application/json'})
                    with client.open(request,timeout=20) as response:
                        login=json.load(response)
                    require(login.get('role')=='ADMIN' and login.get('accessToken'),'admin login')
                    disconnect_lab_pool()
                    time.sleep(1)
                    me=Request(base+'/auth/me',headers={'Authorization':'Bearer '+login['accessToken']})
                    with client.open(me,timeout=35) as response:
                        require(response.status==200,'pool recovery')
                    print('PASS synthetic admin login and authenticated request after idle pool disconnect',flush=True)
                    return
                time.sleep(.5)
            raise RuntimeError('backend timeout')
        finally:
            if process.poll() is None:
                process.terminate()
            process.wait(timeout=20)

def main():
    import argparse
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar',type=Path,help='Trusted local Spring Boot JAR for optional Hibernate validation')
    args=parser.parse_args()
    isolated_cluster(lambda root,port: exercise(root,port,args.jar.resolve(strict=True) if args.jar else None))


def isolated_cluster(run):
    security=runpy.run_path(str(ROOT/'backend/scripts/raktsetu_init_security.py'))
    with tempfile.TemporaryDirectory(prefix='rs3-') as location:
        root=Path(location)
        data=root/'data'
        with socket.socket() as sock:
            sock.bind(('127.0.0.1',0))
            port=sock.getsockname()[1]
        require(port not in (5432,5434,5435),'unexpected port')
        with security['initdb_password_file'](root,PASSWORDS[ADMIN]) as password:
            subprocess.run([PG/'initdb.exe','-D',data,'-U',ADMIN,'--locale=C','--encoding=UTF8',
                            '--auth=scram-sha-256','--pwfile='+str(password)],env=ENV,
                           check=True,stdout=subprocess.DEVNULL,timeout=120)
        with (root/'server.log').open('wb') as log:
            server=subprocess.Popen([PG/'postgres.exe','-D',data,'-h','127.0.0.1','-p',str(port),
                '-c','log_min_error_statement=panic','-c','logging_collector=off'],env=ENV,
                stdout=log,stderr=log)
            try:
                import time
                for _ in range(120):
                    require(server.poll() is None,'temporary server startup failed')
                    if (data/'postmaster.pid').exists() and 'ready' in (data/'postmaster.pid').read_text():
                        break
                    time.sleep(.25)
                else:
                    raise RuntimeError('temporary server timeout')
                run(root,port)
            finally:
                if server.poll() is None:
                    require((data/'postmaster.pid').read_text().splitlines()[0]==str(server.pid),'PID mismatch')
                    subprocess.run([PG/'pg_ctl.exe','stop','-D',data,'-m','fast','-w'],env=ENV,check=True)
                    server.wait(timeout=30)


if __name__=='__main__':
    main()
