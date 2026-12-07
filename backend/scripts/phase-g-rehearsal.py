"""One private authentication sequence for the disposable Phase G PostgreSQL rehearsal."""

from datetime import datetime, timezone
import getpass
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import uuid
import warnings
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parent.parent
SOURCE = "raktsetu_phasef_test"
TARGET = "raktsetu_phaseg_test"
PSQL = Path(os.environ.get("ProgramFiles", r"C:\Program Files")) / "PostgreSQL/18/bin/psql.exe"
REHEARSAL_DATA = Path.home() / "AppData/Local/RaktSetu/PostgreSQL18Rehearsal5435/data"
CATALOG = ROOT / "scripts" / "phase-g-catalog-audit.sql"
SUITES = (
    "PostgreSqlProfileConnectionTest", "PostgreSqlBloodReleaseIntegrationTest",
    "PostgreSqlDonorVerificationIntegrationTest", "PostgreSqlDonorRewardsIntegrationTest",
    "PostgreSqlNotificationPreferenceIntegrationTest", "PostgreSqlAccountLifecycleIntegrationTest",
    "PostgreSqlPublicBloodAssistanceIntegrationTest",
)
FAILED_SUITES = ("PostgreSqlDonorVerificationIntegrationTest", "PostgreSqlDonorRewardsIntegrationTest")
FAILED_WORKSPACE = ROOT / "target" / "phase-g-pg-bc6960e92a3d492dae25c8ab9c87292c"
LEGACY_NAMES = re.compile(r"\braktsetu_(?:pg_test|phase[cdef]_test)\b")
TABLES = (
    "users", "blood_requests", "donor_contact_requests", "blood_bank_request_assignments",
    "blood_request_releases", "blood_request_release_lines", "blood_bank_inventory", "user_notifications",
    "notification_preferences", "notification_delivery_receipts", "donor_reward_events",
    "donor_profile_donation_dates", "donor_profiles", "hospital_profiles", "blood_bank_profiles",
    "admin_audit_logs", "account_security_state", "account_deletion_requests", "account_lifecycle_events",
    "public_blood_assistance_requests", "public_blood_assistance_events", "public_blood_assistance_participation",
)
IDENTITY = """
DO $identity$
BEGIN
    IF inet_server_addr() IS DISTINCT FROM '127.0.0.1'::inet OR inet_server_port() IS DISTINCT FROM 5435
       OR current_setting('server_version_num') <> '180006' OR session_user <> 'postgres'
       OR lower(translate(current_setting('data_directory'),chr(92),'/')) <>
          lower('{rehearsal_data}') THEN
        RAISE EXCEPTION 'Unexpected rehearsal server';
    END IF;
END;
$identity$;
""".format(rehearsal_data=REHEARSAL_DATA.as_posix().replace(chr(39), chr(39) * 2))


def stage_sources():
    workspace = ROOT / "target" / f"phase-g-pg-{uuid.uuid4().hex}"
    workspace.mkdir(parents=True)
    shutil.copy2(ROOT / "pom.xml", workspace)
    shutil.copytree(ROOT / "src", workspace / "src")
    shutil.copytree(ROOT / "scripts", workspace / "scripts")
    tests = workspace / "src" / "test"
    config = tests / "resources" / "application-pgtest.properties"
    for path in [config, *(path for path in tests.rglob("PostgreSql*Test.java") if path.stem in SUITES)]:
        source = path.read_text(encoding="utf-8")
        updated, count = LEGACY_NAMES.subn(TARGET, source)
        if count == 0:
            raise RuntimeError(f"No existing target guard found in {path.name}")
        for url in re.findall(r"jdbc:postgresql:[^\s\"]+", updated):
            if not url.startswith(f"jdbc:postgresql://127.0.0.1:5435/{TARGET}"):
                raise RuntimeError(f"Unexpected JDBC destination in {path.name}")
        path.write_text(updated, encoding="utf-8")
    actual = {p.stem for p in tests.rglob("PostgreSql*Test.java")}
    if actual != set(SUITES):
        raise RuntimeError("PostgreSQL test inventory changed; review before running")
    return workspace


def maven_path():
    installed = shutil.which("mvn.cmd")
    if installed:
        return Path(installed)
    wrapper_cache = Path(os.environ.get("MAVEN_USER_HOME", str(Path.home() / ".m2"))) / "wrapper/dists"
    matches = sorted(wrapper_cache.glob("apache-maven-3.9.9/*/bin/mvn.cmd"))
    if not matches:
        raise RuntimeError("Maven 3.9.9 unavailable; run the backend Maven wrapper first or add Maven to PATH")
    return matches[0]


def db(database, role, password, arguments, stage, emit=False):
    if database not in (SOURCE, TARGET, "postgres") or role not in ("postgres", "raktsetu", "raktsetu_migrator"):
        raise RuntimeError("Unexpected connection target")
    if (database != TARGET and role != "postgres") or (database == "postgres" and role != "postgres"):
        raise RuntimeError("Unexpected role for database")
    env = os.environ.copy()
    for name in ("PGSERVICE", "PGSERVICEFILE", "PGPASSFILE", "PGOPTIONS", "PGAPPNAME"):
        env.pop(name, None)
    env["PGPASSWORD"] = password
    result = subprocess.run([str(PSQL), "-X", "-w", "-At", "-F", "|", "-h", "127.0.0.1", "-p", "5435",
                             "-U", role, "-d", database, "-v", "ON_ERROR_STOP=1", *arguments],
                            text=True, capture_output=True, env=env, cwd=ROOT, timeout=120)
    print(f"{stage}: psql exit {result.returncode}", flush=True)
    if result.returncode:
        if result.stderr:
            print(result.stderr.strip(), file=sys.stderr)
        raise RuntimeError(f"{stage} failed")
    output = result.stdout.strip()
    if emit and output:
        print(output, flush=True)
    return output.splitlines()


def catalog(database, password, mode):
    db(database, "postgres", password, ["-v", f"phase_g_mode={mode}", "-f", str(CATALOG)],
       f"{mode} read-only catalog audit", emit=True)


def snapshot(database, password):
    query = " UNION ALL ".join(f"SELECT '{table}', count(*) FROM public.{table}" for table in TABLES)
    return db(database, "postgres", password, ["-c", "BEGIN READ ONLY;", "-c", query + " ORDER BY 1;",
              "-c", "SELECT status,count(*) FROM public.donor_contact_requests GROUP BY status ORDER BY status;",
              "-c", "SELECT 'synthetic_reserved_domain',count(*) FROM public.users WHERE lower(email) LIKE '%@example.invalid';",
              "-c", "COMMIT;"], f"{database} count inventory", emit=True)


def plan(password):
    candidate = db(TARGET, "raktsetu", password, ["-c", """
        BEGIN READ ONLY;
        SELECT h.id FROM public.hospital_profiles h JOIN public.users u ON u.id=h.user_id
        WHERE lower(u.email) LIKE '%@example.invalid'
          AND EXISTS (SELECT FROM public.blood_requests b WHERE b.hospital_profile_id=h.id)
        ORDER BY h.id LIMIT 1;
        COMMIT;
    """], "Locate synthetic history fixture")
    identifiers = [value for value in candidate if re.fullmatch(r"[0-9a-f-]{36}", value)]
    if len(identifiers) != 1:
        raise RuntimeError("No synthetic hospital with request history was available for the query plan")
    hospital = str(uuid.UUID(identifiers[0]))
    query = f"""
    BEGIN READ ONLY;
    EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)
    SELECT r.request_code,r.blood_group,r.component,r.units,r.urgency,r.status,r.hospital_name,r.city,r.created_at
    FROM public.blood_requests r
    WHERE r.hospital_profile_id = '{hospital}'::uuid
    ORDER BY r.created_at DESC;
    COMMIT;
    """
    rows = db(TARGET, "raktsetu", password, ["-c", query], "Read-only synthetic history plan")
    for row in rows:
        print(re.sub(r"[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}", "<fixture>", row, flags=re.I))


def report_paths(workspace):
    reports = workspace / "target" / "surefire-reports"
    return {path.stem.rsplit(".", 1)[-1]: path for path in reports.glob("TEST-*.xml")}


def report_counts(path):
    suite = ET.parse(path).getroot()
    return tuple(int(suite.attrib[key]) for key in ("tests", "failures", "errors", "skipped"))


def corroborate_resume(reports):
    if set(reports) != set(SUITES):
        raise RuntimeError("Expected all seven original suite reports before resuming")
    counts = {name: report_counts(path) for name, path in reports.items()}
    if tuple(map(sum, zip(*counts.values()))) != (53, 2, 0, 0):
        raise RuntimeError("Original report totals differ from the approved resume state")
    if {name for name, (_, failed, _, _) in counts.items() if failed} != set(FAILED_SUITES):
        raise RuntimeError("Original failed suite names differ from the approved resume state")


def assert_retained_baseline(source, clone):
    def parse(rows):
        counts = {}
        for row in rows:
            name, separator, count = row.partition("|")
            if separator and (name in TABLES or name == "synthetic_reserved_domain") and count.isdecimal():
                counts[name] = int(count)
        return counts

    source_counts, clone_counts = map(parse, (source, clone))
    expected = set(TABLES) | {"synthetic_reserved_domain"}
    if set(source_counts) != expected or set(clone_counts) != expected:
        raise RuntimeError("Source or clone table-count inventory is incomplete")
    if any(clone_counts[name] < source_counts[name] for name in expected):
        raise RuntimeError("The retained clone has fewer rows than the current source baseline")
    print("PASS: retained clone has at least the source's table counts and synthetic marker. Test fixtures retained.")


def test(workspace, password, suites=SUITES):
    env = {key: value for key, value in os.environ.items()
           if not key.upper().startswith(("SPRING_", "RAKTSETU_PHASE_"))}
    for name in ("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS", "MAVEN_OPTS", "MAVEN_ARGS",
                 "PGPASSWORD", "DB_URL", "DB_USERNAME"):
        env.pop(name, None)
    env.update(DB_PASSWORD=password, RAKTSETU_PHASE_E_PG_TESTS="true", RAKTSETU_PHASE_F_PG_TESTS="true")
    command = [str(maven_path()), "-B", "-o", "-Dtest=" + ",".join(suites), "test"]
    with subprocess.Popen(command, cwd=workspace, env=env, text=True, stdout=subprocess.PIPE,
                          stderr=subprocess.STDOUT, errors="replace") as process:
        for line in process.stdout:
            if re.match(r"\[INFO\] (Running com\.raktsetu|Tests run:|BUILD )", line):
                print(line.rstrip(), flush=True)
            elif re.match(r"\[ERROR\] (Tests run:|[A-Za-z0-9.]+\.[A-Za-z0-9_]+ .* <<<)", line):
                print(line.rstrip(), flush=True)
        status = process.wait()
    print(f"Maven PostgreSQL suite exit: {status}", flush=True)
    reports_by_suite = report_paths(workspace)
    results = []
    for name in suites:
        if name in reports_by_suite:
            counts = report_counts(reports_by_suite[name])
            results.append(counts)
            print(f"{name}: tests={counts[0]} failures={counts[1]} errors={counts[2]} skipped={counts[3]}")
    totals = tuple(map(sum, zip(*results))) if results else (0, 0, 0, 0)
    print(f"Total tests={totals[0]} failures={totals[1]} errors={totals[2]} skipped={totals[3]}")
    print(f"Isolated test workspace: {workspace}")
    if status or len(results) != len(suites) or totals[0] == 0 or any(totals[1:]):
        raise RuntimeError("PostgreSQL verification incomplete. Preserve the existing target and inspect the named reports.")


def main():
    if sys.argv[1:] == ["--compile-only"]:
        workspace = stage_sources()
        result = subprocess.run([str(maven_path()), "-B", "-o", "test-compile"], cwd=workspace)
        print(f"Retargeted test compilation exit: {result.returncode}")
        return result.returncode
    resume = sys.argv[1:] == ["--resume"]
    if (sys.argv[1:] and not resume) or not sys.stdin.isatty():
        raise RuntimeError("Use an interactive local console for one private authentication sequence")
    if resume:
        corroborate_resume(report_paths(FAILED_WORKSPACE))
    print(f"Phase G rehearsal started {datetime.now(timezone.utc).isoformat()}")
    workspace = stage_sources()
    with warnings.catch_warnings():
        warnings.simplefilter("error", getpass.GetPassWarning)
        admin = getpass.getpass("Rehearsal postgres password: ")
        migrator = getpass.getpass("Rehearsal raktsetu_migrator password: ")
        runtime = getpass.getpass("Rehearsal raktsetu application password: ")
    if not all((admin, migrator, runtime)):
        raise RuntimeError("All three private credentials are required")

    existing = db("postgres", "postgres", admin, ["-c", IDENTITY, "-c",
        f"SELECT datname,pg_get_userbyid(datdba),datallowconn,datacl FROM pg_database WHERE datname='{TARGET}';"],
        "Server identity and target availability", emit=True)
    target_exists = any(row.startswith(TARGET + "|") for row in existing)
    if target_exists and not resume:
        raise RuntimeError("Phase G target already exists. Its catalog identity is shown above; no changes made.")
    if resume and not target_exists:
        raise RuntimeError("Existing Phase G target is missing; resume never creates it")
    catalog(SOURCE, admin, "source")
    before = snapshot(SOURCE, admin)
    if not resume:
        db("postgres", "postgres", admin, ["-c", IDENTITY, "-c",
            f"CREATE DATABASE {TARGET} WITH TEMPLATE {SOURCE} OWNER postgres ALLOW_CONNECTIONS false;"],
            "Create restricted Phase G clone")
        db("postgres", "postgres", admin, ["-1", "-c", IDENTITY, "-c", f"""
            REVOKE ALL ON DATABASE {TARGET} FROM PUBLIC;
            GRANT CONNECT ON DATABASE {TARGET} TO raktsetu,raktsetu_migrator;
            ALTER DATABASE {TARGET} ALLOW_CONNECTIONS true;
            """], "Apply CONNECT-only clone ACL")
    catalog(TARGET, admin, "target")
    retained = snapshot(TARGET, admin)
    if resume:
        assert_retained_baseline(before, retained)
    elif retained != before:
        raise RuntimeError("Clone baseline differs from the verified source")
    else:
        print(f"PASS: {len(TABLES)} table counts, contact status counts and the synthetic marker match the source")
    db(TARGET, "raktsetu_migrator", migrator, ["-c", """
        BEGIN READ ONLY; SET LOCAL ROLE raktsetu_schema_owner;
        DO $$ BEGIN
          IF current_user <> 'raktsetu_schema_owner' OR NOT has_schema_privilege(current_user,'public','CREATE')
          THEN RAISE EXCEPTION 'Unexpected schema owner permissions'; END IF;
        END $$; ROLLBACK;
        """], "Migration-role functionality")
    try:
        if resume:
            test(workspace, runtime, FAILED_SUITES)
            workspace = stage_sources()
        test(workspace, runtime)
        plan(runtime)
        catalog(TARGET, admin, "target")
    finally:
        catalog(SOURCE, admin, "source")
        if snapshot(SOURCE, admin) != before:
            raise RuntimeError("Source baseline changed while rehearsal ran; investigate before closure")
    print("PASS: Phase G catalog, clone isolation, upgraded PostgreSQL regressions and query plan verified.")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (RuntimeError, OSError, ValueError, subprocess.TimeoutExpired, getpass.GetPassWarning) as error:
        print(f"STOP: {error if type(error) is RuntimeError else type(error).__name__}", file=sys.stderr)
        sys.exit(1)
