"""Own a local demonstration stack and accept only a session-scoped stop signal."""
import argparse
import getpass
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import socket
import subprocess
import sys
import time
from contextlib import ExitStack, contextmanager
from urllib.request import Request, urlopen
import uuid
import warnings
import webbrowser

ROOT = Path(__file__).resolve().parents[1]
ACTIVE = ROOT / "target/raktsetu-demo-active"
spec = importlib.util.spec_from_file_location("p5", ROOT / "scripts/priority5-rehearsal.py")
p5 = importlib.util.module_from_spec(spec)
spec.loader.exec_module(p5)
p4 = p5.p4
DEMO_PREFIX = "raktsetu_demo_"


def direct_fastapi_command():
    # The Windows venv redirector starts a child that survives termination of the redirector.
    venv = p4.PYTHON / ".venv"
    result = subprocess.run([str(venv / "Scripts/python.exe"), "-I", "-c",
                             "import sys; print(sys._base_executable)"],
                            capture_output=True, text=True, check=True, timeout=10)
    executable = Path(result.stdout.strip())
    packages = venv / "Lib/site-packages"
    if not executable.is_absolute() or not executable.is_file() or not packages.is_dir():
        raise RuntimeError("Direct FastAPI runtime could not be verified")
    bootstrap = ("import sys, runpy; sys.path.insert(0, sys.argv.pop(1)); "
                 "runpy.run_module('uvicorn', run_name='__main__')")
    return [str(executable), "-B", "-c", bootstrap, str(packages)]


def check_tools():
    for program in ("java", "node"):
        if not shutil.which(program):
            raise RuntimeError(f"Missing required tool on PATH: {program}")
    for path in (p4.phase_g.PSQL, p4.PYTHON / ".venv/Scripts/python.exe",
                 p4.FRONTEND / "node_modules/vite/bin/vite.js", p4.phase_g.maven_path()):
        if not path.is_file():
            raise RuntimeError(f"Missing local launcher dependency: {path.name}")
    print("Local Java, Maven, PostgreSQL tools, FastAPI Python and Vite are available.", flush=True)


@contextmanager
def owned_session(session):
    if ACTIVE.is_symlink() or ACTIVE.is_junction():
        raise RuntimeError("Demo marker path is a link; refusing to use it")
    try:
        ACTIVE.mkdir()
    except FileExistsError:
        raise RuntimeError("A demo session marker exists. Use Stop-RaktSetu.ps1 or inspect the existing session.") from None
    state = ACTIVE / "session.json"
    signal = ACTIVE / f"stop-{session}.request"
    try:
        state.write_text(json.dumps({"session": session, "supervisor_pid": os.getpid()}), encoding="utf-8")
        yield signal
    finally:
        signal.unlink(missing_ok=True)
        state.unlink(missing_ok=True)
        try:
            ACTIVE.rmdir()
        except OSError:
            print("Demo marker directory contains an unexpected file and was retained.", flush=True)


def credentials():
    if not sys.stdin.isatty():
        raise RuntimeError("Start from an interactive PowerShell terminal for hidden input")
    with warnings.catch_warnings():
        warnings.simplefilter("error", getpass.GetPassWarning)
        admin = getpass.getpass("Rehearsal postgres password: ")
        runtime = getpass.getpass("Rehearsal raktsetu application password: ")
        demo = getpass.getpass("Choose a synthetic demo admin password (12–72 ASCII characters): ")
    if not admin or not runtime:
        raise RuntimeError("Both rehearsal database credentials are required")
    if not 12 <= len(demo) <= 72 or not demo.isascii() or not demo.isprintable():
        raise RuntimeError("Demo password must be 12–72 printable ASCII characters")
    return admin, runtime, demo


def provision_admin(target, admin, password):
    if target != p4.phase_g.TARGET or not re.fullmatch(r"raktsetu_demo_[0-9a-f]{32}", target):
        raise RuntimeError("Demo fixture destination rejected")
    repository = Path.home() / ".m2/repository/org/springframework"
    jars = [repository / "security/spring-security-crypto/6.5.11/spring-security-crypto-6.5.11.jar"]
    jars.extend(sorted((repository / "spring-jcl").glob("*/*.jar"))[-1:])
    if len(jars) != 2 or not all(path.is_file() for path in jars):
        raise RuntimeError("Cached Spring BCrypt tools unavailable")
    hashed = subprocess.run(["java", "--class-path", os.pathsep.join(map(str, jars)),
                             str(ROOT / "scripts/Phase15FixtureHash.java")],
                            input=password + "\n", text=True, capture_output=True, timeout=30)
    digest = hashed.stdout.strip()
    if hashed.returncode or not re.fullmatch(r"\$2[aby]\$\d{2}\$[./A-Za-z0-9]{53}", digest):
        raise RuntimeError("Could not hash the synthetic demo password")
    account = p5.identity()
    env = p4.clean_env()
    env.update(PGPASSWORD=admin, PGCONNECT_TIMEOUT="5")
    try:
        result = subprocess.run([str(p4.phase_g.PSQL), "-X", "-w", "-qAt", "-h", "127.0.0.1",
            "-p", "5435", "-U", "postgres", "-d", target, "-v", "ON_ERROR_STOP=1"],
            env=env, text=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=20, input=f"""
            BEGIN;
            {p4.phase_g.IDENTITY}
            DO $$ BEGIN
              IF current_database() <> '{target}' THEN RAISE EXCEPTION 'Unexpected fixture target'; END IF;
            END $$;
            INSERT INTO public.users(id,name,email,phone,password_hash,role,verified,enabled,created_at,updated_at)
            VALUES ('{uuid.uuid4()}','Synthetic Demonstration Admin','{account['email']}','{account['phone']}',
                    '{digest}','ADMIN',true,true,current_timestamp,current_timestamp);
            COMMIT;
            """)
        if result.returncode:
            raise RuntimeError("Synthetic demonstration administrator could not be provisioned")
    finally:
        env.clear()
    return account["email"]


def create_demo(target, workspace, admin, runtime, before):
    if target != p4.phase_g.TARGET or not re.fullmatch(r"raktsetu_demo_[0-9a-f]{32}", target):
        raise RuntimeError("Demo database destination rejected")
    existing = p4.sql("postgres", "postgres", admin,
                      f"SELECT datname FROM pg_database WHERE datname IN ('{p4.SOURCE}','{target}')")
    if existing != [p4.SOURCE]:
        raise RuntimeError("Verified source missing or generated demo name already exists")
    if p4.sql(p4.SOURCE, "raktsetu", runtime, p4.CONNECTION_PROBE) != [f"{p4.SOURCE}|raktsetu|127.0.0.1|5435"]:
        raise RuntimeError("Rehearsal application credentials or database identity did not match")
    print("Creating a dedicated restricted demo database on 127.0.0.1:5435.", flush=True)
    p4.sql("postgres", "postgres", admin, p4.phase_g.IDENTITY,
           f"CREATE DATABASE {target} WITH TEMPLATE {p4.SOURCE} OWNER postgres ALLOW_CONNECTIONS false")
    p4.sql("postgres", "postgres", admin, p4.phase_g.IDENTITY, f"""
        BEGIN;
        REVOKE ALL ON DATABASE {target} FROM PUBLIC;
        GRANT CONNECT ON DATABASE {target} TO raktsetu,raktsetu_migrator;
        ALTER DATABASE {target} ALLOW_CONNECTIONS true;
        COMMIT;
    """)
    p4.catalog(target, admin, workspace)
    if p4.snapshot(target, admin) != before:
        raise RuntimeError("Dedicated demo clone did not match the verified source baseline")
    if p4.sql(target, "raktsetu", runtime, p4.CONNECTION_PROBE) != [f"{target}|raktsetu|127.0.0.1|5435"]:
        raise RuntimeError("Dedicated demo application datasource verification failed")


def install_demo_intake(target, admin):
    if target != p4.phase_g.TARGET or not re.fullmatch(r"raktsetu_demo_[0-9a-f]{32}", target):
        raise RuntimeError("Demo intake migration destination rejected")
    env = p4.clean_env() | {"PGPASSWORD": admin, "PGCONNECT_TIMEOUT": "5"}
    subprocess.run([str(p4.phase_g.PSQL), "-X", "-w", "-q", "-h", "127.0.0.1", "-p", "5435",
                    "-U", "postgres", "-d", target, "-v", "app_role=raktsetu",
                    "-f", str(ROOT / "scripts/phase16-bank-donation-intake.sql")],
                   env=env, stdout=subprocess.DEVNULL, check=True, timeout=30)


def app_ready(ai, base, web, token, email, password):
    request = Request(ai + "/api/v1/readyz", headers={"X-Service-Token": token})
    with urlopen(request, timeout=5) as response:
        readiness = json.load(response)
    if (readiness.get("fixture_ready") is not True or readiness.get("is_synthetic") is not True
            or readiness.get("model_activated") is not False or readiness.get("production_ready") is not False):
        raise RuntimeError("FastAPI synthetic readiness/safety flags did not match")
    login = p5.api(base, "POST", "/auth/login", 200, {"email": email, "password": password})
    if login.get("role") != "ADMIN" or not login.get("accessToken"):
        raise RuntimeError("Demo administrator authentication did not pass")
    capability = p5.api(base, "GET", "/admin/ai/intelligence/capabilities", 200, token=login["accessToken"])
    if (capability.get("synthetic") is not True or capability.get("productionReady") is not False
            or capability.get("data", {}).get("modelActivated") is not False):
        raise RuntimeError("Spring-to-FastAPI experimental capability check failed")
    with urlopen(web + "/login", timeout=5) as response:
        if response.status != 200 or response.headers.get_content_type() != "text/html":
            raise RuntimeError("Frontend login route did not serve HTML")
    print("PostgreSQL, FastAPI, Spring Boot and frontend passed readiness checks.", flush=True)


def shutdown_evidence(workspace, target, before, after, origins):
    listeners = []
    for url in origins:
        port = int(url.rsplit(":", 1)[1])
        with socket.socket() as socket_probe:
            socket_probe.settimeout(1)
            if socket_probe.connect_ex(("127.0.0.1", port)) == 0:
                listeners.append(port)
    payload = {"database": target, "source_preserved": before == after,
               "remaining_application_listeners": listeners}
    (workspace / "demo-shutdown.json").write_text(json.dumps(payload, indent=2), encoding="utf-8")
    if before != after or listeners:
        raise RuntimeError("Source preservation or application shutdown did not verify")
    print("Verified source preservation and demo application shutdown. Demo clone retained.", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="check local dependencies without starting services")
    parser.add_argument("--no-browser", action="store_true", help="print the local URL without opening a browser")
    args = parser.parse_args()
    check_tools()
    python_command = direct_fastapi_command()
    if args.check:
        return
    session = uuid.uuid4().hex
    target = DEMO_PREFIX + session
    p4.phase_g.TARGET = target
    with owned_session(session) as stop_signal:
        admin, runtime, demo_password = credentials()
        workspace = p4.phase_g.stage_sources()
        print(f"Preparing isolated demo workspace: {workspace}", flush=True)
        origins = ()
        with ExitStack() as postgres:
            p4.ensure_postgres(postgres, workspace)
            p4.sql("postgres", "postgres", admin, p4.phase_g.IDENTITY)
            p4.catalog(p4.SOURCE, admin, workspace)
            before = p4.snapshot(p4.SOURCE, admin)
            if (len(before) != len(p4.phase_g.TABLES) + 1
                    or not re.fullmatch(r"synthetic_marker\|[1-9][0-9]*", before[-1])
                    or hashlib.sha256("\n".join(before).encode()).hexdigest()
                       != "4e6156e555d82fa66cac6f73cc3f252b652a1aeb8a2a0d6af742b430f5d9c9d0"):
                raise RuntimeError("Rehearsal source did not match the accepted synthetic fingerprint")
            try:
                create_demo(target, workspace, admin, runtime, before)
                install_demo_intake(target, admin)
                email = provision_admin(target, admin, demo_password)
                if stop_signal.exists():
                    return
                token = secrets.token_urlsafe(32)
                with ExitStack() as apps:
                    print("Starting FastAPI, Spring Boot and frontend on separate loopback ports.", flush=True)
                    origins = p5.start_stack(apps, workspace, target, runtime, token, extended=True,
                                             sanitized=True, python_command=python_command)
                    ai, base, web = origins
                    app_ready(ai, base, web, token, email, demo_password)
                    runtime = demo_password = token = None
                    print(f"Demo URL: {web}/login\nSynthetic admin email: {email}", flush=True)
                    if not args.no_browser and not stop_signal.exists():
                        try:
                            webbrowser.open(web + "/login", new=2)
                        except (OSError, webbrowser.Error):
                            print("Open the printed demo URL in your browser.", flush=True)
                    print("Run Stop-RaktSetu.ps1 in a second terminal to stop this session.", flush=True)
                    while not stop_signal.exists():
                        time.sleep(.5)
            finally:
                try:
                    p4.catalog(p4.SOURCE, admin, workspace)
                    shutdown_evidence(workspace, target, before, p4.snapshot(p4.SOURCE, admin), origins)
                finally:
                    admin = runtime = demo_password = None


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("Demo interrupted; owned services cleaned up.", file=sys.stderr)
        sys.exit(130)
    except Exception as error:
        # Never print subprocess output, request bodies, or exception data from third-party tools.
        detail = str(error) if type(error) is RuntimeError else type(error).__name__
        print(f"STOP: {detail}", file=sys.stderr)
        sys.exit(1)
