"""Guarded Priority 4 rehearsal; run from an interactive local console."""
import argparse
import base64
from contextlib import ExitStack
from datetime import datetime, timezone
import getpass
import importlib.util
import json
import os
from pathlib import Path
import re
import secrets
import socket
import subprocess
import sys
import time
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen
import uuid
import warnings
import webbrowser

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("phase_g", ROOT / "scripts/phase-g-rehearsal.py")
phase_g = importlib.util.module_from_spec(spec)
spec.loader.exec_module(phase_g)
SOURCE = "raktsetu_phasef_test"
PREFIX = "raktsetu_p4_"
FRONTEND = ROOT.parent / "frontend"
PYTHON = ROOT.parent / "ai-service"
REHEARSAL_DATA = phase_g.REHEARSAL_DATA
LIVE_TEST = "Priority4LiveAiIntelligenceIT"
CONNECTION_PROBE = "SELECT current_database(), current_user, inet_server_addr(), inet_server_port()"


def clean_env():
    prefixes = ("PG", "DB_", "SPRING_", "RAKTSETU_", "VITE_", "APP_", "ADMIN_", "NEW_ADMIN_",
                "HOSPITAL_PASSWORD_", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS",
                "MAVEN_OPTS", "MAVEN_ARGS", "PYTHONPATH", "NODE_OPTIONS")
    return {key: value for key, value in os.environ.items() if not key.upper().startswith(prefixes)}


def sql(database, role, password, *queries):
    if database not in ("postgres", SOURCE, phase_g.TARGET):
        raise RuntimeError("Unapproved PostgreSQL target")
    if role not in ("postgres", "raktsetu", "raktsetu_migrator"):
        raise RuntimeError("Unapproved PostgreSQL role")
    if role != "postgres" and (database == "postgres" or
                               (database == SOURCE and queries != (CONNECTION_PROBE,))):
        raise RuntimeError("Unapproved operation for source or maintenance database")
    env = clean_env()
    env.update(PGPASSWORD=password, PGCONNECT_TIMEOUT="5")
    args = [str(phase_g.PSQL), "-X", "-w", "-qAt", "-F", "|", "-h", "127.0.0.1", "-p", "5435",
            "-U", role, "-d", database, "-v", "ON_ERROR_STOP=1"]
    for query in queries:
        args.extend(("-c", query))
    try:
        result = subprocess.run(args, env=env, capture_output=True, text=True, timeout=120)
        if result.returncode:
            raise RuntimeError(f"PostgreSQL preflight or action failed for {database} as {role}")
        return result.stdout.splitlines()
    finally:
        env.clear()


def catalog(database, password, workspace):
    audit = workspace / "scripts/priority4-catalog.sql"
    if not audit.exists():
        original = (ROOT / "scripts/phase-g-catalog-audit.sql").read_text(encoding="utf-8")
        audit.write_text(original.replace("raktsetu_phaseg_test", phase_g.TARGET), encoding="utf-8")
    mode = "source" if database == SOURCE else "target"
    env = clean_env()
    env.update(PGPASSWORD=password, PGCONNECT_TIMEOUT="5")
    try:
        result = subprocess.run([str(phase_g.PSQL), "-X", "-w", "-h", "127.0.0.1", "-p", "5435",
            "-U", "postgres", "-d", database, "-v", "ON_ERROR_STOP=1", "-v", f"phase_g_mode={mode}",
            "-f", str(audit)], env=env, capture_output=True, text=True, timeout=120)
        if result.returncode:
            raise RuntimeError(f"Catalog compatibility check failed for {database}")
    finally:
        env.clear()


def snapshot(database, password):
    # Hash sorted row hashes to include data changes without returning row contents.
    fingerprints = " UNION ALL ".join(
        f"SELECT '{table}', count(*), md5(coalesce(string_agg(digest, ',' ORDER BY digest), '')) "
        f"FROM (SELECT md5(to_jsonb(t)::text) AS digest FROM public.{table} t) row_fingerprints"
        for table in phase_g.TABLES)
    return sql(database, "postgres", password, "BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY",
               fingerprints + " ORDER BY 1",
               "SELECT 'synthetic_marker',count(*) FROM public.users WHERE lower(email) LIKE '%@example.invalid'", "COMMIT")


def free_port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def stop(process):
    if process.poll() is None:
        process.terminate()
        try:
            process.wait(timeout=10)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait(timeout=10)


def service(stack, command, cwd, env, probe, name="service", log=None):
    with ExitStack() as handles:
        output = handles.enter_context(log.open("xb")) if log else subprocess.DEVNULL
        process = subprocess.Popen(command, cwd=cwd, env=env, stdin=subprocess.DEVNULL,
                                   stdout=output, stderr=subprocess.STDOUT)
    stack.callback(stop, process)
    deadline = time.monotonic() + 45
    while process.poll() is None and time.monotonic() < deadline:
        try:
            with urlopen(probe, timeout=1) as response:
                if response.status == 200:
                    return
        except (URLError, TimeoutError):
            time.sleep(.2)
    raise RuntimeError(f"{name} did not become ready at {probe}; exit={process.poll()}; log={log}")


def maven(workspace, args, env, timeout=480):
    result = subprocess.run([str(phase_g.maven_path()), "-B", "-o", *args], cwd=workspace,
                            env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=timeout)
    if result.returncode:
        raise RuntimeError(f"Maven exited {result.returncode}. Inspect isolated Surefire summaries in {workspace}")


def run_suites(workspace, runtime, token, ai_url):
    env = clean_env()
    env.update(DB_PASSWORD=runtime, RAKTSETU_PHASE_E_PG_TESTS="true", RAKTSETU_PHASE_F_PG_TESTS="true",
               RAKTSETU_AI_SERVICE_TOKEN=token, RAKTSETU_PRIORITY4_AI_URL=ai_url)
    suites = (*phase_g.SUITES, LIVE_TEST)
    try:
        maven(workspace, ["-Dtest=" + ",".join(suites), "test"], env)
    finally:
        env.clear()
    reports = phase_g.report_paths(workspace)
    for name in suites:
        if name not in reports:
            raise RuntimeError(f"Missing test report for {name}")
        tests, failures, errors, skips = phase_g.report_counts(reports[name])
        print(f"{name}: tests={tests} failures={failures} errors={errors} skipped={skips}")
        if tests == 0 or failures or errors or skips:
            raise RuntimeError(f"Incomplete test suite: {name}")


def browser(stack, workspace, runtime, token, ai_url):
    java_port, web_port = free_port(), free_port()
    while web_port == java_port:
        web_port = free_port()
    origin = f"http://127.0.0.1:{web_port}"
    java_env = clean_env()
    base = f"http://127.0.0.1:{java_port}"
    java_env.update(SPRING_PROFILES_ACTIVE="dev", SERVER_ADDRESS="127.0.0.1", SERVER_PORT=str(java_port),
                    DB_URL=f"jdbc:postgresql://127.0.0.1:5435/{phase_g.TARGET}", DB_USERNAME="raktsetu",
                    DB_PASSWORD=runtime, APP_CORS_ALLOWED_ORIGINS=origin,
                    JWT_SECRET_BASE64=base64.b64encode(secrets.token_bytes(48)).decode("ascii"), RAKTSETU_AI_SERVICE_TOKEN=token,
                    SPRING_APPLICATION_JSON=json.dumps({"raktsetu": {"ai": {"service": {"base-url": ai_url}}}}))
    try:
        maven(workspace, ["-DskipTests", "package"], clean_env())
        jars = list((workspace / "target").glob("*.jar"))
        if len(jars) != 1:
            raise RuntimeError("Expected one packaged backend")
        service(stack, ["java", "-jar", str(jars[0])], workspace, java_env, base + "/api/health",
                "Spring Boot", workspace / "browser-java.log")
    finally:
        java_env.clear()
    web_env = clean_env()
    web_env.update(VITE_API_BASE_URL=base + "/api", VITE_USE_MOCKS="false")
    vite = FRONTEND / "node_modules/vite/bin/vite.js"
    output = workspace / "frontend-dist"
    result = subprocess.run(["node", str(vite), "build", "--configLoader", "runner", "--outDir", str(output)],
                            cwd=FRONTEND, env=web_env, check=False, timeout=180)
    if result.returncode:
        raise RuntimeError("Isolated frontend build failed")
    service(stack, ["node", str(vite), "preview", "--configLoader", "runner", "--host", "127.0.0.1",
                    "--port", str(web_port), "--strictPort", "--outDir", str(output)],
            FRONTEND, web_env, origin, "Frontend preview", workspace / "browser-frontend.log")
    page = origin + "/app/models"
    with urlopen(page, timeout=5) as response:
        if response.status != 200 or response.headers.get_content_type() != "text/html":
            raise RuntimeError("Frontend admin route did not serve valid HTML")
    assert_anonymous_denied(base)
    print(f"Browser acceptance URL: {page}", flush=True)
    try:
        if not webbrowser.open(page, new=2):
            print("Open the URL above in your browser.", flush=True)
    except (OSError, webbrowser.Error):
        print("Open the URL above in your browser.", flush=True)
    print("Sign in with an existing synthetic admin and open Experimental Intelligence.", flush=True)
    print("Check fixture demand and shortage, expiry and FEFO, simulated donors, experimental labels,"
          " model inactive status, and the layout at mobile and desktop widths.", flush=True)
    print("Check anonymous or non-admin access and verify an unavailable request clears results and allows retry.", flush=True)
    while True:
        result = input("Enter PASS, FAIL, or STOP when finished. Services remain running until then: ").strip().upper()
        if result == "PASS":
            receipt = workspace / "browser-acceptance.json"
            with receipt.open("x", encoding="utf-8") as output:
                json.dump({"result": "operator_confirmed_pass", "database": phase_g.TARGET,
                           "recorded_at": datetime.now(timezone.utc).isoformat()}, output, indent=2)
            print(f"Browser acceptance marked passed by the operator. Receipt: {receipt}", flush=True)
            return
        if result in {"FAIL", "STOP"}:
            raise RuntimeError(f"Browser acceptance ended with operator result {result}")


def assert_anonymous_denied(base):
    url = base + "/api/admin/ai/intelligence/capabilities"
    try:
        with urlopen(url, timeout=5):
            raise RuntimeError("Unauthenticated intelligence endpoint unexpectedly accepted a request")
    except HTTPError as error:
        if error.code != 401:
            raise RuntimeError(f"Expected unauthenticated HTTP 401, received {error.code}") from None
    print("Spring Boot rejected anonymous access with HTTP 401.", flush=True)


def verify_completed_reports(target):
    expected = set((*phase_g.SUITES, LIVE_TEST))
    url = f"spring.datasource.url=jdbc:postgresql://127.0.0.1:5435/{target}"
    candidates = []
    for workspace in (ROOT / "target").glob("phase-g-pg-*"):
        config = workspace / "src/test/resources/application-pgtest.properties"
        if config.is_file() and url in config.read_text(encoding="utf-8-sig").splitlines():
            reports = phase_g.report_paths(workspace)
            if set(reports) != expected:
                continue
            counts = [phase_g.report_counts(reports[name]) for name in expected]
            if all(row[0] > 0 and not any(row[1:]) for row in counts):
                candidates.append(sum(row[0] for row in counts))
    if not candidates:
        raise RuntimeError("No complete passing rehearsal reports tied to this clone")
    print(f"Verified {max(candidates)} saved passing tests for {target}. Reusing the clone.", flush=True)


def browser_only(workspace):
    verify_completed_reports(phase_g.TARGET)
    with warnings.catch_warnings():
        warnings.simplefilter("error", getpass.GetPassWarning)
        admin = getpass.getpass("Rehearsal postgres password: ")
        runtime = getpass.getpass("Rehearsal raktsetu application password: ")
    if not admin or not runtime:
        raise RuntimeError("Both rehearsal credentials are required")
    with ExitStack() as stack:
        ensure_postgres(stack, workspace)
        sql("postgres", "postgres", admin, phase_g.IDENTITY)
        catalog(phase_g.TARGET, admin, workspace)
        expected = [f"{phase_g.TARGET}|raktsetu|127.0.0.1|5435"]
        if sql(phase_g.TARGET, "raktsetu", runtime, CONNECTION_PROBE) != expected:
            raise RuntimeError("Verified clone runtime role or endpoint mismatch")
        admin = None
        token = secrets.token_urlsafe(32)
        port = free_port()
        url = f"http://127.0.0.1:{port}"
        ai_env = clean_env()
        ai_env.update(RAKTSETU_AI_SERVICE_TOKEN=token, PYTHONDONTWRITEBYTECODE="1")
        try:
            service(stack, [str(PYTHON / ".venv/Scripts/python.exe"), "-m", "uvicorn",
                            "app.phase_i:app", "--host", "127.0.0.1", "--port", str(port)],
                    PYTHON, ai_env, url + "/healthz", "FastAPI", workspace / "browser-python.log")
        finally:
            ai_env.clear()
        ready = Request(url + "/api/v1/readyz", headers={"X-Service-Token": token})
        with urlopen(ready, timeout=5) as response:
            readiness = json.load(response)
        if (readiness.get("fixture_ready") is not True or readiness.get("is_synthetic") is not True
                or readiness.get("model_activated") is not False or readiness.get("production_ready") is not False):
            raise RuntimeError("Experimental fixture readiness contract failed")
        print("FastAPI fixture is ready. Trained model activation is disabled.", flush=True)
        fixture_body = json.dumps({"fixture": "synthetic-v1", "is_synthetic": True,
                                   "real_training_eligible": False, "production_ready": False}).encode()
        for endpoint in ("shortage/assess", "inventory/assess", "donors/recommend"):
            request = Request(f"{url}/api/v1/{endpoint}", data=fixture_body,
                              headers={"X-Service-Token": token, "Content-Type": "application/json"})
            with urlopen(request, timeout=5) as response:
                result = json.load(response)
            if (result.get("is_synthetic") is not True or result.get("production_ready") is not False
                    or not result.get("assessments")):
                raise RuntimeError(f"FastAPI fixture check failed for {endpoint}")
        print("Demand and shortage, inventory and FEFO, and donor fixture API checks passed.", flush=True)
        try:
            browser(stack, workspace, runtime, token, url)
        finally:
            runtime = None

def ensure_postgres(stack, workspace):
    bin_dir = phase_g.PSQL.parent
    status = subprocess.run([str(bin_dir / "pg_isready.exe"), "-q", "-h", "127.0.0.1", "-p", "5435"],
                            env=clean_env(), timeout=8).returncode
    if status == 0:
        print("Existing listener accepts connections on 127.0.0.1:5435", flush=True)
        return
    if status != 2 or (REHEARSAL_DATA / "PG_VERSION").read_text().strip() != "18":
        raise RuntimeError("Rehearsal server is busy or the designated data directory is invalid")
    ctl = str(bin_dir / "pg_ctl.exe")
    check = subprocess.run([ctl, "status", "-D", str(REHEARSAL_DATA)], env=clean_env(),
                           capture_output=True, timeout=8)
    if check.returncode != 3:
        raise RuntimeError("Rehearsal cluster process state is ambiguous")
    log = workspace / "rehearsal-start.log"
    print(f"Starting designated rehearsal PostgreSQL on 127.0.0.1:5435. Log: {log}", flush=True)
    # PostgreSQL may inherit pg_ctl's handles on Windows. Pipe capture can
    # wait for EOF until the postmaster exits, including after a timeout.
    with (workspace / "pg-ctl-start.log").open("xb") as diagnostics:
        started = subprocess.run([ctl, "start", "-D", str(REHEARSAL_DATA),
                                  "-o", "-p 5435 -h 127.0.0.1", "-l", str(log),
                                  "-w", "-t", "60"],
                                 env=clean_env(), stdin=subprocess.DEVNULL,
                                 stdout=diagnostics, stderr=subprocess.STDOUT, timeout=70)
    if started.returncode:
        raise RuntimeError(f"Rehearsal startup did not complete. Inspect {log} before retrying")
    status = subprocess.run([ctl, "status", "-D", str(REHEARSAL_DATA)], env=clean_env(),
                            capture_output=True, text=True, timeout=8)
    match = re.search(r"PID: (\d+)", status.stdout)
    if status.returncode or not match:
        raise RuntimeError("Designated rehearsal cluster did not start")
    pid = match.group(1)

    def stop_started_cluster():
        result = subprocess.run([ctl, "status", "-D", str(REHEARSAL_DATA)], env=clean_env(),
                                capture_output=True, text=True, timeout=8)
        if result.returncode == 0 and f"PID: {pid})" in result.stdout:
            result = subprocess.run([ctl, "stop", "-D", str(REHEARSAL_DATA), "-m", "fast", "-w", "-t", "20"],
                                    env=clean_env(), capture_output=True, timeout=25)
            if result.returncode:
                raise RuntimeError("Could not stop the audit-started rehearsal cluster")

    stack.callback(stop_started_cluster)
    ready = subprocess.run([str(bin_dir / "pg_isready.exe"), "-q", "-h", "127.0.0.1", "-p", "5435"],
                           env=clean_env(), timeout=8)
    if ready.returncode:
        raise RuntimeError("Rehearsal server is still recovering")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--compile-only", action="store_true", help="check retargeted Java without database access")
    parser.add_argument("--preflight-only", action="store_true", help="verify an already-running cluster and source without database changes")
    parser.add_argument("--browser", action="store_true", help="launch isolated services after automated checks")
    parser.add_argument("--resume", metavar="TARGET", help="validate and resume an untouched Priority 4 clone")
    parser.add_argument("--browser-only", metavar="TARGET", help="reuse a verified Priority 4 clone for browser acceptance")
    args = parser.parse_args()
    if args.browser_only and (args.resume or args.preflight_only or args.compile_only or args.browser):
        parser.error("--browser-only must be used on its own")
    selected = args.browser_only or args.resume
    if selected and not re.fullmatch(r"raktsetu_p4_[0-9a-f]{32}", selected):
        raise RuntimeError("Target must be a generated Priority 4 database name")
    phase_g.TARGET = selected or PREFIX + uuid.uuid4().hex
    workspace = phase_g.stage_sources()
    if args.compile_only:
        maven(workspace, ["test-compile"], clean_env())
        print(f"Retargeted PostgreSQL tests compiled in {workspace}")
        return
    if not sys.stdin.isatty():
        raise RuntimeError("Run in an interactive local console for hidden prompts")
    if not phase_g.PSQL.is_file() or not (PYTHON / ".venv/Scripts/python.exe").is_file():
        raise RuntimeError("Required local PostgreSQL or AI service tools are missing")
    if args.browser_only:
        browser_only(workspace)
        return
    with warnings.catch_warnings():
        warnings.simplefilter("error", getpass.GetPassWarning)
        admin = getpass.getpass("Rehearsal postgres password: ")
        migrator = getpass.getpass("Rehearsal raktsetu_migrator password: ")
        runtime = getpass.getpass("Rehearsal raktsetu application password: ")
    if not all((admin, migrator, runtime)):
        raise RuntimeError("All three rehearsal credentials are required")
    with ExitStack() as postgres_stack:
        print("Credentials received. Checking rehearsal listener and server identity.", flush=True)
        if args.preflight_only:
            if subprocess.run([str(phase_g.PSQL.parent / "pg_isready.exe"), "-q", "-h",
                               "127.0.0.1", "-p", "5435", "-t", "3"],
                              env=clean_env(), timeout=8).returncode:
                raise RuntimeError("Start the designated rehearsal server before read-only preflight")
        else:
            ensure_postgres(postgres_stack, workspace)
        sql("postgres", "postgres", admin, phase_g.IDENTITY)
        existing = sql("postgres", "postgres", admin,
                       f"SELECT datname FROM pg_database WHERE datname IN ('{SOURCE}','{phase_g.TARGET}')")
        expected = {SOURCE, phase_g.TARGET} if args.resume else {SOURCE}
        if set(existing) != expected:
            raise RuntimeError("Verified source is absent or the generated target is already present")
        print("Checking source catalog, role credentials and baseline.", flush=True)
        catalog(SOURCE, admin, workspace)
        for role, password in (("raktsetu_migrator", migrator), ("raktsetu", runtime)):
            if sql(SOURCE, role, password, CONNECTION_PROBE) != [f"{SOURCE}|{role}|127.0.0.1|5435"]:
                raise RuntimeError("Source role credentials or destination mismatch")
        password = None
        before = snapshot(SOURCE, admin)
        if len(before) != len(phase_g.TABLES) + 1 or not re.fullmatch(r"synthetic_marker\|[1-9][0-9]*", before[-1]):
            raise RuntimeError("Source baseline does not contain the verified synthetic marker")
        print("Source preflight passed.", flush=True)
        if args.preflight_only:
            databases = sql("postgres", "postgres", admin,
                         "SELECT datname FROM pg_database WHERE starts_with(datname, 'raktsetu_p4_') ORDER BY 1")
            print("Existing Priority 4 databases: " + (", ".join(databases) if databases else "none"), flush=True)
            admin = migrator = runtime = None
            return
        try:
            if not args.resume:
                sql("postgres", "postgres", admin, phase_g.IDENTITY,
                    f"CREATE DATABASE {phase_g.TARGET} WITH TEMPLATE {SOURCE} OWNER postgres ALLOW_CONNECTIONS false")
                print(f"Disposable target: {phase_g.TARGET}", flush=True)
                sql("postgres", "postgres", admin, phase_g.IDENTITY, f"""
                    BEGIN;
                    REVOKE ALL ON DATABASE {phase_g.TARGET} FROM PUBLIC;
                    GRANT CONNECT ON DATABASE {phase_g.TARGET} TO raktsetu,raktsetu_migrator;
                    ALTER DATABASE {phase_g.TARGET} ALLOW_CONNECTIONS true;
                    COMMIT;
                """)
            print("Verifying disposable clone catalog and baseline.", flush=True)
            catalog(phase_g.TARGET, admin, workspace)
            if snapshot(phase_g.TARGET, admin) != before:
                raise RuntimeError("Clone baseline differed before testing")
            sql(phase_g.TARGET, "raktsetu_migrator", migrator,
                "BEGIN READ ONLY; SET LOCAL ROLE raktsetu_schema_owner; SELECT 1; ROLLBACK")
            verified = sql(phase_g.TARGET, "raktsetu", runtime,
                           CONNECTION_PROBE)
            if verified != [f"{phase_g.TARGET}|raktsetu|127.0.0.1|5435"]:
                raise RuntimeError("Runtime role or destination mismatch")
            # Priority 4 assessments require no schema changes. The catalog verifies inherited migrations.
            token = secrets.token_urlsafe(32)
            ai_port = free_port()
            ai_url = f"http://127.0.0.1:{ai_port}"
            ai_env = clean_env()
            ai_env.update(RAKTSETU_AI_SERVICE_TOKEN=token, PYTHONDONTWRITEBYTECODE="1")
            with ExitStack() as stack:
                try:
                    service(stack, [str(PYTHON / ".venv/Scripts/python.exe"), "-m", "uvicorn", "app.phase_i:app",
                                    "--host", "127.0.0.1", "--port", str(ai_port)], PYTHON, ai_env, ai_url + "/healthz")
                finally:
                    ai_env.clear()
                print("Running PostgreSQL and Java–FastAPI suites. Maven timeout is eight minutes.", flush=True)
                run_suites(workspace, runtime, token, ai_url)
                if args.browser:
                    browser(stack, workspace, runtime, token, ai_url)
            catalog(phase_g.TARGET, admin, workspace)
        finally:
            try:
                catalog(SOURCE, admin, workspace)
                if snapshot(SOURCE, admin) != before:
                    raise RuntimeError("Source baseline changed during rehearsal")
                print("Verified source baseline preservation")
            finally:
                admin = migrator = runtime = None
        print(f"Automated rehearsal passed. Disposable database retained at {phase_g.TARGET}.")

if __name__ == "__main__":
    try:
        main()
    except (EOFError, KeyboardInterrupt):
        print("STOP: Operator session ended before acceptance was recorded", file=sys.stderr)
        sys.exit(1)
    except (RuntimeError, OSError, ValueError, subprocess.TimeoutExpired, getpass.GetPassWarning) as error:
        print(f"STOP: {error if type(error) is RuntimeError else type(error).__name__}", file=sys.stderr)
        sys.exit(1)
