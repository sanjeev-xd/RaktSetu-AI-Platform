"""Windows-only legacy tests. No external database or connection options."""
from pathlib import Path
import secrets
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT/'database/cloud'))
from rehearse import ADMIN, PASSWORDS, PG, ENV, isolated_cluster, require


def exercise(root, port):
    require(port != 5435, 'reserved port')
    def sql(statement, db='postgres'):
        result = subprocess.run([PG/'psql.exe', '-XqAtw', '-v', 'ON_ERROR_STOP=1',
                                 '-h', '127.0.0.1', '-p', str(port), '-U', ADMIN, '-d', db],
                                env=ENV | {'PGPASSWORD': PASSWORDS[ADMIN]}, input=statement,
                                text=True, encoding='utf8', capture_output=True, timeout=90)
        require(result.returncode == 0, 'temporary schema setup failed in ' + db)
        return result.stdout.strip()

    require(Path(sql('SHOW data_directory;')).resolve() == (root/'data').resolve(), 'wrong cluster')
    password = secrets.token_urlsafe(32)
    sql(f"""CREATE ROLE raktsetu LOGIN PASSWORD '{password}';
            CREATE ROLE raktsetu_schema_owner;
            CREATE ROLE raktsetu_migrator;
            GRANT raktsetu_schema_owner TO raktsetu_migrator;""")
    migrations = ROOT/'database/migrations'
    schema = (migrations/'V001__baseline.sql').read_text(encoding='utf8')
    grants = (migrations/'V002__runtime_permissions.sql').read_text(encoding='utf8')
    security = (ROOT/'database/pilot/002_security.sql').read_text(encoding='utf8')
    # Legacy workflows write synthetic snapshots. Pilot-only AI revocations
    # are exercised separately by rehearse_pilot.py.
    common = security.split('REVOKE INSERT, UPDATE, DELETE ON public.ai_models', 1)[0]
    common += (ROOT/'database/pilot/003_integrity.sql').read_text(encoding='utf8')
    grants += '\n' + common.replace('raktsetu_pilot_app', 'raktsetu')
    for name in ('pg', 'phasec', 'phased', 'phasee', 'phasef'):
        db = 'raktsetu_' + name + '_test'
        sql(f'CREATE DATABASE {db} OWNER raktsetu_schema_owner;')
        sql('SET ROLE raktsetu_schema_owner;\n' + schema + '\n' +
            grants.replace('raktsetu_persistent_app', 'raktsetu'), db)
        sql('SET ROLE raktsetu_schema_owner;\n' +
            (ROOT/'database/pilot/direct_fulfillment.sql').read_text(encoding='utf8') +
            '\nGRANT SELECT, INSERT, UPDATE, DELETE ON public.blood_request_direct_receipts TO raktsetu;', db)

    work = root/'backend'
    work.mkdir()
    for folder in ('src', '.mvn'):
        shutil.copytree(ROOT/'backend'/folder, work/folder)
    for file in ('pom.xml', 'mvnw.cmd'):
        shutil.copyfile(ROOT/'backend'/file, work/file)
    tests = list((work/'src/test/java').rglob('PostgreSql*Test.java'))
    require(len(tests) == 7, 'review legacy suite inventory')
    # Only substitute the endpoint and corresponding port assertions in the lab copy.
    for file in tests + [work/'src/test/resources/application-pgtest.properties']:
        source = file.read_text(encoding='utf8')
        require('5435' in source, 'review endpoint binding')
        file.write_text(source.replace('5435', str(port)), encoding='utf8')
    env = ENV | dict(SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE='5', SPRING_DATASOURCE_HIKARI_MINIMUMIDLE='0',
                     SPRING_DATASOURCE_PASSWORD=password, RAKTSETU_PHASE_E_PG_TESTS='true',
                     RAKTSETU_PHASE_F_PG_TESTS='true')
    subprocess.run([work/'mvnw.cmd', '-o', '-Dspring.test.context.cache.maxSize=2', '-Dtest=PostgreSql*Test', 'test'],
                   cwd=work, env=env, check=True, timeout=600)


if __name__ == '__main__':
    isolated_cluster(exercise)
