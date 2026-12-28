"""Windows supervisor for the permanent local RaktSetu database."""
import argparse
import base64
from contextlib import ExitStack, contextmanager
import ctypes
from ctypes import wintypes
import hashlib
import importlib.util
import json
import msvcrt
import os
from pathlib import Path
import re
import secrets
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import uuid
import webbrowser

spec = importlib.util.spec_from_file_location("fresh_helpers", Path(__file__).with_name("raktsetu-fresh.py"))
tools = importlib.util.module_from_spec(spec)
spec.loader.exec_module(tools)
ROOT, BACKEND, FRONTEND, AI, PG = tools.ROOT, tools.BACKEND, tools.FRONTEND, tools.AI, tools.PG
DATABASE = "raktsetu_persistent"
APP_ROLE = "raktsetu_persistent_app"
DEFAULT_HOME = Path(os.environ["LOCALAPPDATA"]) / "RaktSetu" / "Persistent"
kernel = ctypes.WinDLL("kernel32", use_last_error=True)


class DataBlob(ctypes.Structure):
    _fields_ = [("size", wintypes.DWORD), ("data", ctypes.POINTER(ctypes.c_ubyte))]


def dpapi(data, decrypt=False):
    buffer = (ctypes.c_ubyte * len(data)).from_buffer_copy(data)
    source, output = DataBlob(len(data), buffer), DataBlob()
    crypto = ctypes.WinDLL("crypt32", use_last_error=True)
    operation = crypto.CryptUnprotectData if decrypt else crypto.CryptProtectData
    operation.argtypes = [ctypes.POINTER(DataBlob), ctypes.c_void_p, ctypes.c_void_p,
                          ctypes.c_void_p, ctypes.c_void_p, wintypes.DWORD, ctypes.POINTER(DataBlob)]
    operation.restype = wintypes.BOOL
    if not operation(ctypes.byref(source), None, None, None, None, 1, ctypes.byref(output)):
        raise ctypes.WinError(ctypes.get_last_error())
    try:
        return ctypes.string_at(output.data, output.size)
    finally:
        kernel.LocalFree.argtypes = [ctypes.c_void_p]
        kernel.LocalFree(output.data)


class BasicLimits(ctypes.Structure):
    _fields_ = [("process_time", ctypes.c_int64), ("job_time", ctypes.c_int64),
                ("flags", wintypes.DWORD), ("min_working", ctypes.c_size_t), ("max_working", ctypes.c_size_t),
                ("active_limit", wintypes.DWORD), ("affinity", ctypes.c_size_t),
                ("priority", wintypes.DWORD), ("scheduling", wintypes.DWORD)]


class JobLimits(ctypes.Structure):
    _fields_ = [("basic", BasicLimits), ("io", ctypes.c_uint64 * 6),
                ("process_memory", ctypes.c_size_t), ("job_memory", ctypes.c_size_t),
                ("peak_process_memory", ctypes.c_size_t), ("peak_job_memory", ctypes.c_size_t)]


@contextmanager
def owned_job():
    """The OS reaps only this supervisor's service descendants if the supervisor is lost."""
    kernel.CreateJobObjectW.restype = wintypes.HANDLE
    kernel.CloseHandle.argtypes = [wintypes.HANDLE]
    kernel.SetInformationJobObject.argtypes = [wintypes.HANDLE, ctypes.c_int, ctypes.c_void_p, wintypes.DWORD]
    kernel.AssignProcessToJobObject.argtypes = [wintypes.HANDLE, wintypes.HANDLE]
    job = kernel.CreateJobObjectW(None, None)
    if not job:
        raise ctypes.WinError(ctypes.get_last_error())
    try:
        limits = JobLimits()
        limits.basic.flags = 0x2000  # JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE
        if not kernel.SetInformationJobObject(job, 9, ctypes.byref(limits), ctypes.sizeof(limits)):
            raise ctypes.WinError(ctypes.get_last_error())
        yield job
    finally:
        kernel.CloseHandle(job)


@contextmanager
def exclusive(home):
    home.mkdir(parents=True, exist_ok=True)
    with (home / "supervisor.lock").open("a+b") as lock:
        lock.seek(0)
        try:
            msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        except OSError as error:
            raise RuntimeError("Persistent Mode is in use. Stop the existing supervisor before retrying.") from error
        try:
            yield
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


def atomic(path, data):
    temporary = path.with_name(f".{path.name}.{uuid.uuid4().hex}.new")
    with temporary.open("xb") as file:
        file.write(data)
        file.flush()
        os.fsync(file.fileno())
    os.replace(temporary, path)


def read_state(home):
    path = home / "session.json"
    return json.loads(path.read_text(encoding="utf-8")) if path.exists() else None


def request_stop(home):
    if not home.is_dir():
        print("Persistent Mode is stopped.")
        return
    try:
        with exclusive(home):
            print("Persistent Mode is stopped.")
            return
    except RuntimeError:
        state = read_state(home)
        if state is None:
            raise RuntimeError("Persistent Mode is starting. Retry stop when the supervisor marker is available.")
        atomic(home / "stop.signal", state["session"].encode("ascii"))
        print("Persistent Mode shutdown requested.")
        deadline = time.monotonic() + 60
        while time.monotonic() < deadline:
            try:
                with exclusive(home):
                    print("Persistent Mode stopped.")
                    return
            except RuntimeError:
                time.sleep(.25)
        raise RuntimeError("Persistent Mode is still stopping. Check its startup console and logs.")


def configuration(home):
    path = home / "secrets.dpapi"
    if path.exists():
        return json.loads(dpapi(path.read_bytes(), decrypt=True))
    if (home / "postgres").exists():
        raise RuntimeError("Persistent PostgreSQL exists without its secrets file. Restore the original credentials.")
    ports = set()
    while len(ports) < 4:
        ports.add(tools.port())
    values = {"ports": sorted(ports), "pg_password": secrets.token_urlsafe(36),
              "app_password": secrets.token_urlsafe(36), "ai_token": secrets.token_urlsafe(36)}
    for name in ("jwt", "contact", "tracking"):
        values[name] = base64.b64encode(secrets.token_bytes(48 if name == "jwt" else 32)).decode("ascii")
    atomic(path, dpapi(json.dumps(values).encode("utf-8")))
    return values


def shutdown(process, graceful=None):
    if process.poll() is not None:
        return
    try:
        if graceful:
            graceful.touch()
        else:
            process.send_signal(signal.CTRL_BREAK_EVENT)
        process.wait(timeout=8)
    except (OSError, subprocess.TimeoutExpired):
        tools.stop(process)


def launch(stack, job, workspace, label, args, cwd, env, graceful=None):
    log = stack.enter_context((workspace / (label + ".log")).open("wb"))
    process = subprocess.Popen(args, cwd=cwd, env=env, stdin=subprocess.DEVNULL,
                               stdout=log, stderr=subprocess.STDOUT, creationflags=subprocess.CREATE_NEW_PROCESS_GROUP)
    if not kernel.AssignProcessToJobObject(job, process._handle):
        tools.stop(process)
        raise ctypes.WinError(ctypes.get_last_error())
    stack.callback(shutdown, process, graceful)
    return process


def run_logged(workspace, label, command, cwd, env, timeout):
    with (workspace / (label + ".log")).open("wb") as log:
        subprocess.run(command, cwd=cwd, env=env, stdout=log, stderr=subprocess.STDOUT,
                       check=True, timeout=timeout)


def prepare_cluster(home, workspace, values, env):
    directory = home / "postgres"
    if directory.exists():
        if not (directory / "PG_VERSION").is_file() or (directory / "PG_VERSION").read_text().strip() != "18":
            raise RuntimeError("The persistent cluster is missing its PostgreSQL 18 version marker.")
        return directory
    if (home / "initialized").exists() or (home / "cluster-created").exists():
        raise RuntimeError("The persistent cluster directory is missing. Restore a backup before starting.")
    # A failed init leaves a separate, unused staging directory for diagnosis.
    staging = home / ("postgres-init-" + uuid.uuid4().hex)
    with tools.init_security.initdb_password_file(home, values["pg_password"]) as password_file:
        run_logged(workspace, "initdb", [PG / "initdb.exe", "-D", staging, "-U", "postgres",
                   "--auth=scram-sha-256", "--encoding=UTF8", "--locale=C", f"--pwfile={password_file}"],
                   ROOT, env, 120)
    staging.rename(directory)
    atomic(home / "cluster-created", b"18\n")
    return directory


def same_server(directory, process, sql):
    if process.poll() is not None:
        return False
    try:
        pid = int((directory / "postmaster.pid").read_text().splitlines()[0])
        if pid != process.pid:
            return False
        actual = sql("postgres", "SHOW data_directory;").strip()
        return bool(actual) and Path(actual).resolve() == directory.resolve()
    except (OSError, subprocess.SubprocessError, ValueError, IndexError):
        return False


def stop_postgres(directory, process, sql, env):
    if same_server(directory, process, sql):
        subprocess.run([PG / "pg_ctl.exe", "-D", directory, "-m", "fast", "-w", "stop"],
                       env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=True, timeout=30)


def migrate(sql):
    sql(DATABASE, """CREATE SCHEMA IF NOT EXISTS raktsetu_meta;
CREATE TABLE IF NOT EXISTS raktsetu_meta.migrations (
    version integer PRIMARY KEY, sha256 text NOT NULL, applied_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS raktsetu_meta.initial_setup (
    singleton boolean PRIMARY KEY CHECK (singleton), completed_at timestamptz NOT NULL DEFAULT now()
);
""")
    have = {int(version): digest for version, digest in
            (row.split("|") for row in sql(DATABASE, "SELECT version,sha256 FROM raktsetu_meta.migrations ORDER BY version;").splitlines())}
    files = sorted((ROOT / "database/migrations").glob("V[0-9][0-9][0-9]__*.sql"))
    versions = [int(file.name[1:4]) for file in files]
    if not files or versions != list(range(1, len(files) + 1)) or list(have) != versions[:len(have)]:
        raise RuntimeError("Persistent migration history or source version is incompatible.")
    for version, file in zip(versions, files):
        text = file.read_text(encoding="utf-8")
        digest = hashlib.sha256(text.encode("utf-8")).hexdigest()
        if version in have:
            if have[version] != digest:
                raise RuntimeError(f"Persistent migration V{version:03d} has changed since it was applied.")
            continue
        sql(DATABASE, f"BEGIN;\n{text}\nINSERT INTO raktsetu_meta.migrations(version,sha256) VALUES ({version},'{digest}');\nCOMMIT;")
        print(f"Applied persistent migration V{version:03d}.", flush=True)


def setup_admin(sql, credentials):
    if sql(DATABASE, "SELECT count(*) FROM raktsetu_meta.initial_setup;").strip() == "1":
        return
    if sql(DATABASE, "SELECT count(*) FROM public.users;").strip() != "0":
        raise RuntimeError("Initial setup is incomplete and accounts already exist. No administrator was changed.")
    email, phone, password = credentials()
    email = email.strip().lower()
    phone = phone.strip()
    if len(email) > 254 or not re.fullmatch(r"[^@\s]+@[^@\s]+\.[^@\s]+", email):
        raise RuntimeError("Enter a valid administrator email address.")
    if not re.fullmatch(r"\+?[0-9() -]{7,20}", phone):
        raise RuntimeError("Enter a valid administrator phone number.")
    if not 12 <= len(password.encode("utf-8")) <= 72:
        raise RuntimeError("Use a password of 12–72 UTF-8 bytes.")
    sql(DATABASE, r"""\getenv admin_email PERSISTENT_ADMIN_EMAIL
\getenv admin_phone PERSISTENT_ADMIN_PHONE
\getenv admin_password PERSISTENT_ADMIN_PASSWORD
BEGIN;
LOCK TABLE public.users IN SHARE ROW EXCLUSIVE MODE;
INSERT INTO public.users(id,name,email,phone,password_hash,role,verified,enabled,created_at,updated_at)
SELECT gen_random_uuid(),'Local Administrator',:'admin_email',:'admin_phone',
       public.crypt(:'admin_password', public.gen_salt('bf', 12)), 'ADMIN',true,true,now(),now()
WHERE NOT EXISTS (SELECT FROM public.users)
  AND NOT EXISTS (SELECT FROM raktsetu_meta.initial_setup);
INSERT INTO raktsetu_meta.initial_setup(singleton)
SELECT true WHERE EXISTS (SELECT FROM public.users WHERE email=:'admin_email' AND role='ADMIN');
COMMIT;
""", {"PERSISTENT_ADMIN_EMAIL": email, "PERSISTENT_ADMIN_PHONE": phone, "PERSISTENT_ADMIN_PASSWORD": password})
    if sql(DATABASE, "SELECT count(*) FROM raktsetu_meta.initial_setup;").strip() != "1":
        raise RuntimeError("Administrator setup did not commit.")
    print("Initial administrator created.", flush=True)


def build_backend(workspace, env):
    source = workspace / "backend-build"
    shutil.copytree(BACKEND / "src", source / "src")
    shutil.copytree(BACKEND / ".mvn", source / ".mvn")
    for name in ("pom.xml", "mvnw.cmd"):
        shutil.copy2(BACKEND / name, source / name)
    run_logged(workspace, "build", ["cmd.exe", "/d", "/c", "mvnw.cmd", "-DskipTests", "package"], source, env, 360)
    return next((source / "target").glob("*.jar"))


@contextmanager
def running(home, credentials):
    tools.requirements()
    with exclusive(home), owned_job() as job, ExitStack() as stack:
        tools.init_security.remove_stale_password_files(home)
        session = uuid.uuid4().hex
        state_path = home / "session.json"
        if state_path.exists():
            print("Recovered a stale Persistent Mode supervisor marker.", flush=True)
        atomic(state_path, json.dumps({"session": session}).encode())
        stack.callback(state_path.unlink, missing_ok=True)
        marker = home / "stop.signal"
        marker.unlink(missing_ok=True)
        stack.callback(marker.unlink, missing_ok=True)
        target = BACKEND / "target"
        target.mkdir(exist_ok=True)
        workspace = Path(tempfile.mkdtemp(prefix="raktsetu-persistent-build-", dir=target))
        values = configuration(home)
        pg_port, api_port, ai_port, web_port = values["ports"]
        env = tools.local_env()
        directory = prepare_cluster(home, workspace, values, env)
        pg_env = env | {"PGPASSWORD": values["pg_password"], "PGCONNECT_TIMEOUT": "3",
                        "PGCLIENTENCODING": "UTF8", "PGOPTIONS": "-c log_min_error_statement=panic",
                        "PERSISTENT_APP_PASSWORD": values["app_password"]}

        def sql(database, statement, overrides=None):
            result = subprocess.run([PG / "psql.exe", "-X", "-w", "-qAt", "-h", "127.0.0.1",
                       "-p", str(pg_port), "-U", "postgres", "-d", database, "-v", "ON_ERROR_STOP=1"],
                       input=statement, encoding="utf-8", env=pg_env | (overrides or {}),
                       check=True, timeout=45, stdout=subprocess.PIPE)
            return result.stdout

        pg = launch(stack, job, workspace, "postgres", [PG / "postgres.exe", "-D", directory,
                    "-h", "127.0.0.1", "-p", str(pg_port)], ROOT, env)
        stack.callback(stop_postgres, directory, pg, sql, env)
        tools.wait_for(pg, lambda: same_server(directory, pg, sql),
                       "Persistent PostgreSQL did not start or its ownership could not be verified. See postgres.log.")
        if (home / "initialized").exists():
            existing = sql("postgres", """SELECT EXISTS (SELECT FROM pg_database WHERE datname='raktsetu_persistent')
AND EXISTS (SELECT FROM pg_roles WHERE rolname='raktsetu_persistent_app');""").strip()
            if existing != "t":
                raise RuntimeError("The existing database or runtime role is missing. Restore a backup before starting.")
        else:
            sql("postgres", r"""\getenv app_password PERSISTENT_APP_PASSWORD
SELECT format('CREATE ROLE raktsetu_persistent_app LOGIN PASSWORD %L', :'app_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname='raktsetu_persistent_app') \gexec
SELECT 'CREATE DATABASE raktsetu_persistent'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname='raktsetu_persistent') \gexec
REVOKE ALL ON DATABASE raktsetu_persistent FROM PUBLIC;
GRANT CONNECT ON DATABASE raktsetu_persistent TO raktsetu_persistent_app;
""")
        migrate(sql)
        if (home / "initialized").exists() and sql(DATABASE, "SELECT count(*) FROM raktsetu_meta.initial_setup;").strip() != "1":
            raise RuntimeError("The existing administrator setup marker is missing. No account was changed.")
        setup_admin(sql, credentials)
        if not (home / "initialized").exists():
            atomic(home / "initialized", b"1\n")
        jar = build_backend(workspace, env)
        base, ai, web = (f"http://127.0.0.1:{p}" for p in (api_port, ai_port, web_port))
        service_stop = workspace / "stop-services"
        ai_process = launch(stack, job, workspace, "ai", [AI / ".venv/Scripts/python.exe", "-m", "app.persistent"],
                            AI, env | {"RAKTSETU_AI_SERVICE_TOKEN": values["ai_token"],
                                       "RAKTSETU_PERSISTENT_AI_PORT": str(ai_port),
                                       "RAKTSETU_PERSISTENT_STOP_FILE": str(service_stop)}, service_stop)
        tools.wait_for(ai_process, lambda: tools.http_ok(ai + "/healthz"), "Persistent FastAPI failed to start.")
        tools.check_fixture(ai, values["ai_token"])
        api_env = env | {"DB_URL": f"jdbc:postgresql://127.0.0.1:{pg_port}/{DATABASE}", "DB_USERNAME": APP_ROLE,
                         "DB_PASSWORD": values["app_password"], "JWT_SECRET_BASE64": values["jwt"],
                         "APP_CORS_ALLOWED_ORIGINS": web, "RAKTSETU_AI_SERVICE_TOKEN": values["ai_token"],
                         "APP_ASSISTANCE_CONTACT_KEY": values["contact"],
                         "APP_ASSISTANCE_TRACKING_KEYS": "1:" + values["tracking"]}
        api = launch(stack, job, workspace, "api", ["java", "-jar", jar, "--spring.profiles.active=dev",
                     "--server.address=127.0.0.1", f"--server.port={api_port}", "--server.shutdown=graceful",
                     "--spring.lifecycle.timeout-per-shutdown-phase=5s", f"--raktsetu.ai.service.base-url={ai}",
                     f"--raktsetu.local-stop-file={service_stop}", "--raktsetu.experimental-ai.enabled=true",
                     "--app.assistance.enabled=true", "--app.assistance.tracking-version=1",
                     "--app.rewards.certificates=true"], BACKEND, api_env, service_stop)
        tools.wait_for(api, lambda: tools.http_ok(base + "/api/health"), "Persistent Spring Boot failed to start. See api.log.")
        vite = FRONTEND / "node_modules/vite/bin/vite.js"
        ui_env = env | {"VITE_API_BASE_URL": base + "/api", "VITE_USE_MOCKS": "false"}
        dist = workspace / "frontend"
        run_logged(workspace, "frontend-build", ["node", vite, "build", "--outDir", dist], FRONTEND, ui_env, 120)
        ui = launch(stack, job, workspace, "frontend", ["node", FRONTEND / "scripts/persistent-preview.mjs",
                    dist, str(web_port), service_stop], FRONTEND, ui_env, service_stop)
        tools.wait_for(ui, lambda: tools.http_ok(web + "/login"), "Persistent frontend failed to start.")
        yield base, web, workspace, lambda statement: sql(DATABASE, statement), (pg, api, ai_process, ui), marker, session


def validate_location(path):
    path = path.resolve()
    for parent in (ROOT.resolve(), Path(tempfile.gettempdir()).resolve()):
        if path == parent or parent in path.parents:
            raise RuntimeError("Persistent storage and backups must be outside source and temporary directories.")
    if any((parent / ".git").exists() for parent in (path, *path.parents)):
        raise RuntimeError("Persistent storage and backups must be outside Git working trees.")
    return path


def offline_copy(home, destination, restore=False):
    source, target = (destination, home) if restore else (home, destination)
    if not all((source / item).is_file() for item in ("secrets.dpapi", "postgres/PG_VERSION", "initialized")):
        raise RuntimeError("The backup source is not a complete Persistent Mode directory.")
    if source.resolve() in target.resolve().parents:
        raise RuntimeError("The backup destination must be outside the source directory.")
    with exclusive(source):
        if (source / "postgres/postmaster.pid").exists():
            raise RuntimeError("Only a cleanly stopped cluster can be copied. Start and stop Persistent Mode after crash recovery.")
        if target.exists():
            raise RuntimeError("The destination already exists. No files were overwritten.")
        target.parent.mkdir(parents=True, exist_ok=True)
        staging = target.with_name(target.name + ".incomplete-" + uuid.uuid4().hex)
        staging.mkdir()
        shutil.copytree(source / "postgres", staging / "postgres")
        for item in ("secrets.dpapi", "initialized"):
            shutil.copy2(source / item, staging / item)
        staging.rename(target)
    print(f"{'Restored' if restore else 'Backed up'} Persistent Mode at {target}.")


def prompt(email=None):
    if not sys.stdin.isatty():
        raise RuntimeError("Run first-time administrator setup in an interactive terminal.")
    email = email or input("Initial administrator email: ")
    phone = input("Administrator phone: ")
    password = tools.init_security.read_hidden_password("Initial administrator password: ")
    if password != tools.init_security.read_hidden_password("Confirm administrator password: "):
        raise RuntimeError("The two passwords differ. No administrator was created.")
    return email, phone, password


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--home", type=Path, default=DEFAULT_HOME)
    parser.add_argument("--admin-email")
    action = parser.add_mutually_exclusive_group()
    action.add_argument("--check", action="store_true")
    parser.add_argument("--no-browser", action="store_true")
    action.add_argument("--stop", action="store_true")
    action.add_argument("--backup", type=Path)
    action.add_argument("--restore", type=Path)
    args = parser.parse_args()
    home = validate_location(args.home)
    if args.check:
        tools.requirements()
        assert dpapi(dpapi(b"test"), decrypt=True) == b"test"
        print(f"Persistent Mode dependencies available. Data directory: {home}")
        return
    if args.stop:
        request_stop(home)
        return
    if args.backup or args.restore:
        offline_copy(home, validate_location(args.backup or args.restore), restore=bool(args.restore))
        return
    with running(home, lambda: prompt(args.admin_email)) as (_, web, workspace, _, processes, marker, session):
        print(f"Persistent Mode: {web}/login\nData: {home}\nLogs: {workspace}", flush=True)
        if not args.no_browser:
            webbrowser.open(web + "/login", new=2)
        while not marker.exists() or marker.read_text(encoding="ascii") != session:
            if any(process.poll() is not None for process in processes):
                raise RuntimeError("An owned service stopped. See the Persistent Mode logs.")
            time.sleep(.25)
    print("Persistent Mode stopped.", flush=True)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("Persistent Mode stopped.", file=sys.stderr)
    except (RuntimeError, OSError, subprocess.SubprocessError) as error:
        print(str(error), file=sys.stderr)
        sys.exit(1)
