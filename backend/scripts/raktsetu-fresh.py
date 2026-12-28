"""Launch an empty, disposable PostgreSQL development stack on Windows loopback."""
import argparse
import base64
import contextlib
import importlib.util
import os
import json
import http.client
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
import sys
import tempfile
import time
from urllib.error import URLError
from urllib.request import ProxyHandler, build_opener
import webbrowser

BACKEND = Path(__file__).resolve().parents[1]
ROOT = BACKEND.parent
FRONTEND = ROOT / "frontend"
AI = ROOT / "ai-service"
PG = Path(os.environ.get("ProgramFiles", r"C:\Program Files")) / "PostgreSQL/18/bin"
HTTP = build_opener(ProxyHandler({}))
security_spec = importlib.util.spec_from_file_location("raktsetu_init_security",
                                                       Path(__file__).with_name("raktsetu_init_security.py"))
init_security = importlib.util.module_from_spec(security_spec)
security_spec.loader.exec_module(init_security)


def check_fixture(origin, token):
    """Check the loopback service without redirects or exposing its response."""
    connection = http.client.HTTPConnection(origin.removeprefix("http://"), timeout=5)
    try:
        connection.request("GET", "/api/v1/readyz", headers={"X-Service-Token": token})
        response = connection.getresponse()
        if response.status == 200:
            data = json.loads(response.read(4096))
            if (isinstance(data, dict) and data.get("fixture") == "synthetic-v1"
                    and data.get("fixture_ready") is True and data.get("is_synthetic") is True
                    and data.get("model_activated") is False and data.get("production_ready") is False):
                return True
    except (OSError, ValueError, http.client.HTTPException):
        pass
    finally:
        connection.close()
    print("Warning: synthetic AI readiness failed. Check the admin panel.", flush=True)
    return False


def local_env():
    excluded = ("PG", "DB_", "SPRING_", "VITE_", "RAKTSETU_", "APP_", "ADMIN_", "NEW_ADMIN_",
                "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "JWT_")
    return {key: value for key, value in os.environ.items() if not key.upper().startswith(excluded)}


def port():
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        result = listener.getsockname()[1]
    if result in (5432, 5434, 5435):
        return port()
    return result


def wait_for(process, probe, message, seconds=90):
    deadline = time.monotonic() + seconds
    while process.poll() is None and time.monotonic() < deadline:
        try:
            if probe():
                return
        except (URLError, OSError):
            pass
        time.sleep(.5)
    raise RuntimeError(message)


def http_ok(url):
    with HTTP.open(url, timeout=2) as response:
        return response.status == 200


def stop(process):
    if process.poll() is None:
        process.terminate()
        try:
            process.wait(timeout=10)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait()


def start(stack, workspace, name, args, cwd, env):
    log = stack.enter_context((workspace / f"{name}.log").open("wb"))
    process = subprocess.Popen(args, cwd=cwd, env=env, stdin=subprocess.DEVNULL,
                               stdout=log, stderr=subprocess.STDOUT)
    stack.callback(stop, process)
    return process


def requirements():
    files = [PG / f"{tool}.exe" for tool in ("postgres", "initdb", "pg_ctl", "psql", "pg_isready")]
    files += [AI / ".venv/Scripts/python.exe", FRONTEND / "node_modules/vite/bin/vite.js",
              BACKEND / "mvnw.cmd"]
    missing = [str(item) for item in files if not item.is_file()]
    missing += [tool for tool in ("java", "node") if not shutil.which(tool)]
    if missing:
        raise RuntimeError("Install PostgreSQL 18 and run the dependency installer. Missing: " + ", ".join(missing))


@contextlib.contextmanager
def fresh_stack(admin_password):
    requirements()
    target = BACKEND / "target"
    target.mkdir(exist_ok=True)
    legacy_file = next(target.glob("raktsetu-fresh-*/init-password"), None)
    if legacy_file is not None:
        raise RuntimeError(f"Legacy Fresh Mode credential file needs manual review: {legacy_file}")
    workspace = Path(tempfile.mkdtemp(prefix="raktsetu-fresh-", dir=target))
    print(f"Fresh Mode logs and database: {workspace}", flush=True)
    env = local_env()
    database_dir = workspace / "postgres"
    pg_port, api_port, ai_port, web_port = ports = [port() for _ in range(4)]
    if len(set(ports)) != len(ports):
        raise RuntimeError("Could not reserve distinct ports. Retry Fresh Mode.")
    pg_password = secrets.token_urlsafe(32)
    app_password = secrets.token_urlsafe(32)
    with init_security.initdb_password_file(target / "raktsetu-fresh-credentials", pg_password) as password_file:
        with (workspace / "initdb.log").open("wb") as log:
            subprocess.run([PG / "initdb.exe", "-D", database_dir, "-U", "postgres",
                            "--auth=scram-sha-256", "--encoding=UTF8", "--locale=C",
                            f"--pwfile={password_file}"], env=env, stdout=log, stderr=subprocess.STDOUT,
                           check=True, timeout=90)

    pg_options = ["-h", "127.0.0.1", "-p", str(pg_port), "-U", "postgres"]
    sql_env = env | {"PGPASSWORD": pg_password, "PGOPTIONS": "-c log_min_error_statement=panic",
                     "FRESH_APP_PASSWORD": app_password,
                     "FRESH_ADMIN_PASSWORD": admin_password, "PGCONNECT_TIMEOUT": "3"}

    def sql(database, *args, statement=None):
        subprocess.run([PG / "psql.exe", "-X", "-w", *pg_options, "-d", database,
                        "-v", "ON_ERROR_STOP=1", *args], input=statement, text=True, env=sql_env,
                       check=True, timeout=30, stdout=subprocess.DEVNULL)

    with contextlib.ExitStack() as stack:
        pg = start(stack, workspace, "postgres", [PG / "postgres.exe", "-D", database_dir,
                   "-h", "127.0.0.1", "-p", str(pg_port)], ROOT, env)
        stack.callback(subprocess.run, [PG / "pg_ctl.exe", "-D", database_dir, "-m", "fast", "-w", "stop"],
                       env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=20)
        wait_for(pg, lambda: subprocess.run([PG / "pg_isready.exe", *pg_options, "-q", "-t", "2"],
                 env=sql_env, timeout=5).returncode == 0, "Fresh PostgreSQL did not start. See postgres.log.")
        sql("postgres", statement=r"""\getenv app_password FRESH_APP_PASSWORD
CREATE ROLE raktsetu_fresh_app LOGIN PASSWORD :'app_password';
CREATE DATABASE raktsetu_fresh;
""")
        build_source = workspace / "backend-build"
        shutil.copytree(BACKEND / "src", build_source / "src")
        shutil.copytree(BACKEND / ".mvn", build_source / ".mvn")
        for filename in ("pom.xml", "mvnw.cmd"):
            shutil.copy2(BACKEND / filename, build_source / filename)
        with (workspace / "build.log").open("wb") as log:
            subprocess.run(["cmd.exe", "/d", "/c", "mvnw.cmd", "-DskipTests", "package"],
                           cwd=build_source, env=env, stdout=log, stderr=subprocess.STDOUT,
                           check=True, timeout=360)
        jar = next((build_source / "target").glob("*.jar"))
        base = f"http://127.0.0.1:{api_port}"
        web = f"http://127.0.0.1:{web_port}"
        ai_url = f"http://127.0.0.1:{ai_port}"
        token = secrets.token_urlsafe(32)
        app_env = env | {"DB_URL": f"jdbc:postgresql://127.0.0.1:{pg_port}/raktsetu_fresh",
                         "JWT_SECRET_BASE64": base64.b64encode(secrets.token_bytes(48)).decode("ascii"),
                         "APP_CORS_ALLOWED_ORIGINS": web, "RAKTSETU_AI_SERVICE_TOKEN": token,
                         "APP_ASSISTANCE_CONTACT_KEY": base64.b64encode(secrets.token_bytes(32)).decode("ascii"),
                         "APP_ASSISTANCE_TRACKING_KEYS": "1:" + base64.b64encode(secrets.token_bytes(32)).decode("ascii")}
        command = ["java", "-jar", jar, "--spring.profiles.active=dev",
                   "--server.address=127.0.0.1", f"--server.port={api_port}",
                   "--raktsetu.experimental-ai.enabled=true",
                   f"--raktsetu.ai.service.base-url={ai_url}", "--app.assistance.enabled=true",
                   "--app.assistance.tracking-days=30", "--app.assistance.tracking-version=1",
                   "--app.rewards.certificates=true", "--app.rewards.points=7",
                   "--app.rewards.reminders-enabled=false"]
        bootstrap = start(stack, workspace, "schema-bootstrap",
                          [*command, "--spring.jpa.hibernate.ddl-auto=create-only"],
                          BACKEND, app_env | {"DB_USERNAME": "postgres", "DB_PASSWORD": pg_password})
        wait_for(bootstrap, lambda: http_ok(base + "/api/health"), "Fresh schema bootstrap failed. See schema-bootstrap.log.")
        stop(bootstrap)
        sql("raktsetu_fresh", statement="""REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO raktsetu_fresh_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO raktsetu_fresh_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO raktsetu_fresh_app;
""")
        for name in ("phase12-donor-rewards-schema.sql", "phase15-public-blood-assistance-tables.sql",
                     "phase15-public-blood-assistance-guard.sql"):
            sql("raktsetu_fresh", "-1", "-f", str(BACKEND / "scripts" / name))
        sql("raktsetu_fresh", statement="""GRANT SELECT, INSERT ON public.donor_reward_events TO raktsetu_fresh_app;
GRANT SELECT, INSERT ON public.public_blood_assistance_participation TO raktsetu_fresh_app;
GRANT UPDATE (participating) ON public.public_blood_assistance_participation TO raktsetu_fresh_app;
GRANT SELECT ON public.public_blood_assistance_requests TO raktsetu_fresh_app;
GRANT INSERT (id, hospital_id, city, blood_group, component, units, reported_urgency, encrypted_contact,
    submission_digest, payload_fingerprint, tracking_digest, tracking_key_version, tracking_expires_at,
    submitted_at) ON public.public_blood_assistance_requests TO raktsetu_fresh_app;
GRANT UPDATE (state, revision, official_request_id, decided_by, decided_at, rejection_reason)
    ON public.public_blood_assistance_requests TO raktsetu_fresh_app;
GRANT INSERT ON public.public_blood_assistance_events TO raktsetu_fresh_app;
""")
        sql("raktsetu_fresh", "-v", "app_role=raktsetu_fresh_app",
            "-f", str(BACKEND / "scripts/phase16-bank-donation-intake.sql"))
        sql("raktsetu_fresh", statement=r"""\getenv fresh_admin_password FRESH_ADMIN_PASSWORD
CREATE EXTENSION IF NOT EXISTS pgcrypto;
INSERT INTO public.users (id,name,email,phone,password_hash,role,verified,enabled,created_at,updated_at)
VALUES (gen_random_uuid(),'Fresh Mode Admin','admin@fresh.example','+910000000001',
        crypt(:'fresh_admin_password', gen_salt('bf', 12)), 'ADMIN',true,true,now(),now());
""")
        ai = start(stack, workspace, "ai", [AI / ".venv/Scripts/python.exe", "-m", "uvicorn", "app.phase_i:app",
                   "--host", "127.0.0.1", "--port", str(ai_port), "--no-access-log"], AI,
                   env | {"RAKTSETU_AI_SERVICE_TOKEN": token})
        wait_for(ai, lambda: http_ok(ai_url + "/healthz"), "Fresh AI service did not start. See ai.log.")
        check_fixture(ai_url, token)
        api = start(stack, workspace, "api", command, BACKEND,
                    app_env | {"DB_USERNAME": "raktsetu_fresh_app", "DB_PASSWORD": app_password})
        wait_for(api, lambda: http_ok(base + "/api/health"), "Fresh API did not start. See api.log.")
        vite = FRONTEND / "node_modules/vite/bin/vite.js"
        ui_env = env | {"VITE_API_BASE_URL": base + "/api", "VITE_USE_MOCKS": "false"}
        frontend_build = workspace / "frontend"
        with (workspace / "frontend-build.log").open("wb") as log:
            subprocess.run(["node", vite, "build", "--outDir", frontend_build], cwd=FRONTEND,
                           env=ui_env, stdout=log, stderr=subprocess.STDOUT, check=True, timeout=120)
        ui = start(stack, workspace, "frontend", ["node", vite, "preview", "--outDir", frontend_build,
                   "--host", "127.0.0.1", "--port", str(web_port), "--strictPort", "--bypass-lock"], FRONTEND, ui_env)
        wait_for(ui, lambda: http_ok(web + "/login"), "Fresh frontend did not start. See frontend.log.")
        yield base, web, workspace


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--no-browser", action="store_true")
    args = parser.parse_args()
    if args.check:
        requirements()
        print("Fresh Mode dependency check passed.")
        return
    password = init_security.read_hidden_password("Choose a password for the synthetic Fresh Mode administrator: ")
    if not 12 <= len(password.encode("utf-8")) <= 72:
        parser.error("Choose an administrator password of 12–72 UTF-8 bytes.")
    with fresh_stack(password) as (_, web, _):
        print(f"Fresh Mode: {web}/login\nSynthetic administrator: admin@fresh.example\n"
              "Use Ctrl+C to stop the owned processes.", flush=True)
        if not args.no_browser:
            webbrowser.open(web + "/login", new=2)
        while True:
            time.sleep(.5)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("Fresh Mode stopped.", file=sys.stderr)
    except (RuntimeError, subprocess.SubprocessError) as failure:
        # Subprocess arguments contain paths and local ports only.
        print(str(failure), file=sys.stderr)
        sys.exit(1)
