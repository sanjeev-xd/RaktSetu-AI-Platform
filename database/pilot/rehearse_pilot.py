"""Windows PostgreSQL 18 rehearsal with generated credentials and no external target."""
from pathlib import Path
import secrets
import subprocess
import sys
from plan import HERE, generate

sys.path.insert(0, str(HERE.parent/'cloud'))
from rehearse import ADMIN, PASSWORDS, PG, ENV, isolated_cluster, require

DB = 'raktsetu_pilot'
APP = 'raktsetu_pilot_app'
MIG = 'raktsetu_pilot_migrator'


def exercise(root, port, workflows=False):
    addr = ['-h','127.0.0.1','-p',str(port),'-w']
    passwords = {ADMIN:PASSWORDS[ADMIN],APP:secrets.token_urlsafe(32),MIG:secrets.token_urlsafe(32)}

    def sql(statement, role=ADMIN, database=DB, expected=None, extra=None):
        proc = subprocess.run([PG/'psql.exe',*addr,'-XqAt','-v','ON_ERROR_STOP=1','-v','VERBOSITY=verbose',
                               '-U',role,'-d',database],input=statement,env=ENV | {'PGPASSWORD':passwords[role]} | (extra or {}),
                              capture_output=True,text=True,encoding='utf8',timeout=90)
        if expected:
            require(proc.returncode != 0 and expected in proc.stderr,'expected SQLSTATE '+expected)
        elif proc.returncode:
            raise RuntimeError(proc.stderr.replace(passwords[APP],'***').replace(passwords[MIG],'***')[:450])
        return proc.stdout.strip()

    require(Path(sql('SHOW data_directory;',database='postgres')).resolve()==(root/'data').resolve(),'wrong cluster')
    provision = (HERE/'provision.sql').read_text()
    sql(provision,database='postgres',expected='P0001')
    sql('CREATE DATABASE raktsetu_pilot;',database='postgres')
    sql(provision)
    sql(provision,expected='P0001')
    for role in (MIG,APP):
        sql(f"ALTER ROLE {role} LOGIN PASSWORD '{passwords[role]}';")
    plan = generate()
    sql(plan,APP,expected='P0001')
    sql(plan.replace('INSERT INTO pilot_meta.installation','SELECT 1/0; INSERT INTO pilot_meta.installation'),MIG,expected='22012')
    require(sql("SELECT to_regclass('public.users') IS NULL;")=='t','rollback')
    sql(plan,MIG)
    sql(plan,MIG,expected='P0001')
    sql(generate(True),MIG)
    sql((HERE/'direct_fulfillment.sql').read_text())
    sql("GRANT SELECT, INSERT, UPDATE, DELETE ON public.blood_request_direct_receipts TO raktsetu_pilot_app;")
    otp=(HERE/'signup_codes.sql').read_text()
    sql(otp,APP,expected='P0001')
    # Rehearse a schema owner with no membership in the migration role.
    # Roll back the disposable ownership fixture and new table together.
    owner_lab = """CREATE ROLE neondb_owner NOLOGIN;
        ALTER DATABASE raktsetu_pilot OWNER TO neondb_owner;
        ALTER SCHEMA pilot_meta OWNER TO neondb_owner;
        SET LOCAL ROLE neondb_owner;
    """
    owner_check = """SELECT current_user, count(*),
        has_column_privilege('raktsetu_pilot_app','pilot_meta.signup_codes','attempts','UPDATE'),
        has_table_privilege('raktsetu_pilot_app','pilot_meta.signup_codes','DELETE')
        FROM pilot_meta.signup_codes;
        ROLLBACK;"""
    trial = otp.replace('BEGIN;', 'BEGIN;\n' + owner_lab, 1).replace('COMMIT;', owner_check)
    require(sql(trial)=='neondb_owner|250|t|f','owner-only OTP installation')
    require(sql("SELECT to_regclass('pilot_meta.signup_codes') IS NULL;")=='t','owner rollback')
    sql(otp,MIG)
    require(sql("SELECT count(*) FROM pilot_meta.signup_codes;",APP)=='250','OTP capacity')
    sql("DELETE FROM pilot_meta.signup_codes;",APP,expected='42501')
    sql(otp,MIG,expected='42P07')
    bootstrap=(HERE/'bootstrap.sql').read_text()
    fixture={'PILOT_ADMIN_EMAIL':'operator@example.test','PILOT_ADMIN_PHONE':'+15550101111',
             'PILOT_ADMIN_BCRYPT':'$2a$12$'+'x'*53}
    sql(bootstrap,MIG,expected='P0001',extra=fixture | {'PILOT_ADMIN_BCRYPT':'invalid'})
    sql(bootstrap,MIG,extra=fixture)
    sql(bootstrap,MIG,expected='42P07',extra=fixture)
    require(sql("SELECT count(*) FROM users WHERE role='ADMIN';",APP)=='1','bootstrap')
    insert = """INSERT INTO public.users VALUES (true,true,now(),now(),gen_random_uuid(),
      '+15550101234','ADMIN','disabled-test-digest','Lab','lab@example.test');"""
    sql(insert,APP,expected='42501')
    sql(insert.replace("'ADMIN'","'DONOR'"),APP)
    sql("UPDATE public.users SET role='ADMIN';",APP,expected='42501')
    sql("INSERT INTO pilot_meta.privacy_receipt(user_id,notice_version) SELECT id,'pilot-privacy-v1' FROM users WHERE role='DONOR';",APP)
    for blocked in ('CREATE TABLE public.bad(id int);','DELETE FROM users;','DELETE FROM ai_models;',
                    'DELETE FROM ai_training_runs;','SELECT * FROM pilot_meta.privacy_receipt;',
                    'UPDATE pilot_invitation SET expires_at=now();','DELETE FROM admin_audit_logs;'):
        sql(blocked,APP,expected='42501')
    archive=root/'lab.dump'
    env=ENV | {'PGPASSWORD':passwords[ADMIN]}
    subprocess.run([PG/'pg_dump.exe',*addr,'-U',ADMIN,'-Fc','-f',archive,DB],env=env,check=True,timeout=90)
    sql('CREATE DATABASE pilot_restore;',database='postgres')
    subprocess.run([PG/'pg_restore.exe',*addr,'-U',ADMIN,'--single-transaction','-d','pilot_restore',archive],
                   env=env,check=True,timeout=90)
    require(sql('SELECT count(*) FROM pilot_meta.privacy_receipt;',database='pilot_restore')=='1','restore')
    sql("UPDATE public.users SET role='ADMIN';",APP,'pilot_restore','42501')
    print('Pilot isolation, rollback, grants, identity protection and synthetic restore passed')
    if workflows:
        marker=secrets.token_hex(24)
        sql(f"""CREATE TABLE pilot_meta.rehearsal(marker text NOT NULL);
                INSERT INTO pilot_meta.rehearsal VALUES ('{marker}');
                GRANT SELECT ON pilot_meta.rehearsal TO {APP};
                UPDATE public.users SET password_hash=crypt('test-only-password',gen_salt('bf',10))
                WHERE email='operator@example.test';""")
        lab=ENV | dict(PILOT_LAB_PASSWORD=passwords[APP],PILOT_LAB_PORT=str(port),PILOT_LAB_ID=marker)
        backend=HERE.parents[1]/'backend'
        subprocess.run([backend/'mvnw.cmd','-o','-Dtest=PilotPostgresIT','test'],
                       cwd=backend,env=lab,check=True,timeout=480)
        require(sql("SELECT count(*) FROM pilot_meta.privacy_receipt;")=='5','account consent receipts')


if __name__=='__main__':
    import argparse
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--workflows',action='store_true')
    args=parser.parse_args()
    isolated_cluster(lambda root,port: exercise(root,port,args.workflows))
