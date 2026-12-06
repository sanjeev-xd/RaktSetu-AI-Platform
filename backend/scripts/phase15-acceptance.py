"""Run the authenticated Phase F scenarios in the operator's local console."""

import base64
from datetime import date, timedelta
import getpass
import hashlib
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import sys
import time
from urllib.error import HTTPError
from urllib.request import Request, urlopen
import uuid
import warnings


ROOT = Path(__file__).resolve().parent.parent
API = "http://127.0.0.1:1482/api"
PUBLIC = "/public/blood-assistance"
QUEUE = "/hospitals/me/blood-assistance"
PSQL = Path(r"C:\Program Files\PostgreSQL\18\bin\psql.exe")
GUARD = """
DO $guard$ BEGIN
 IF current_database() <> 'raktsetu_phasef_manual'
 OR inet_server_addr() IS DISTINCT FROM '127.0.0.1'::inet
 OR inet_server_port() IS DISTINCT FROM 5435
 OR current_setting('server_version_num') <> '180006'
 OR lower(translate(current_setting('data_directory'),chr(92),'/')) <>
 lower('C:/Users/hp world/AppData/Local/RaktSetu/PostgreSQL18Rehearsal5435/data')
 OR session_user <> 'postgres'
 OR NOT EXISTS (SELECT FROM pg_database WHERE datname=current_database() AND datdba='postgres'::regrole)
 OR NOT EXISTS (SELECT FROM pg_stat_activity WHERE datname=current_database()
     AND usename='raktsetu' AND application_name='raktsetu-phasef-1482')
 OR to_regclass('public.public_blood_assistance_events') IS NULL
 THEN RAISE EXCEPTION 'Unexpected manual environment'; END IF;
END $guard$;
"""


def check(description, condition):
    if not condition:
        raise RuntimeError(description)
    print(f"PASS: {description}", flush=True)


def api(method, path, expected, body=None, token=None, headers=None):
    headers = dict(headers or {})
    if body is not None:
        headers["Content-Type"] = "application/json"
    if token:
        headers["Authorization"] = "Bearer " + token
    request = Request(API + path, method=method, headers=headers,
                      data=None if body is None else json.dumps(body).encode())
    try:
        response = urlopen(request, timeout=15)
    except HTTPError as error:
        response = error
    with response:
        statuses = expected if isinstance(expected, tuple) else (expected,)
        if response.status not in statuses:
            # Response bodies and resource identifiers can contain private test data.
            raise RuntimeError(f"{method} expected HTTP {statuses}, received {response.status}")
        raw = response.read()
        return json.loads(raw) if raw else None


def sql(password, statement, seed=False):
    child = os.environ.copy()
    for name in ("PGSERVICE", "PGSERVICEFILE", "PGPASSFILE", "PGOPTIONS"):
        child.pop(name, None)
    child["PGPASSWORD"] = password
    command = [str(PSQL), "-X", "-w", "-qAt", "-F", "|", "-h", "127.0.0.1",
               "-p", "5435", "-U", "postgres", "-d", "raktsetu_phasef_manual", "-v", "ON_ERROR_STOP=1"]
    mode = "BEGIN;" if seed else "BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;"
    result = subprocess.run(command, input=f"{mode}\n{GUARD}\n{statement}\nCOMMIT;",
                            text=True, capture_output=True, env=child, timeout=30)
    if result.returncode:
        raise RuntimeError(f"Guarded PostgreSQL operation exited {result.returncode}")
    return result.stdout.strip().splitlines()


def account(role, register=True):
    value = {"email": f"phasef-{secrets.token_hex(7)}@example.invalid",
             "password": secrets.token_urlsafe(32)}
    phone = "+1202" + str(secrets.randbelow(9000000) + 1000000)
    if register:
        api("POST", "/auth/register", 201,
            {**value, "name": "Synthetic Phase F account", "phone": phone, "role": role})
    return value, phone


def login(identity):
    return api("POST", "/auth/login", 200, identity)["accessToken"]


def seed_admin(password):
    identity, phone = account("ADMIN", register=False)
    dependency_root = Path.home() / ".m2" / "repository" / "org" / "springframework"
    jars = [dependency_root / "security/spring-security-crypto/6.5.5/spring-security-crypto-6.5.5.jar",
            dependency_root / "spring-jcl/6.2.11/spring-jcl-6.2.11.jar"]
    if not all(jar.is_file() for jar in jars):
        raise RuntimeError("Cached Spring BCrypt dependencies are unavailable")
    hashed = subprocess.run(["java.exe", "--class-path", os.pathsep.join(map(str, jars)),
                             str(ROOT / "scripts" / "Phase15FixtureHash.java")],
                            input=identity["password"] + "\n", text=True, capture_output=True, timeout=30)
    digest = hashed.stdout.strip()
    if hashed.returncode or not re.fullmatch(r"\$2[aby]\$\d{2}\$[./A-Za-z0-9]{53}", digest):
        raise RuntimeError("Synthetic administrator BCrypt generation failed")
    sql(password, f"""
        INSERT INTO public.users(id,name,email,phone,password_hash,role,verified,enabled,created_at,updated_at)
        VALUES ('{uuid.uuid4()}','Synthetic Phase F administrator','{identity['email']}','{phone}',
                '{digest}','ADMIN',true,true,current_timestamp,current_timestamp);
    """, seed=True)
    token = login(identity)
    check("Synthetic administrator provisioned only on the guarded manual database", bool(token))
    return token


def profile(role, token, city):
    location = {"city": city, "latitude": -88.0, "longitude": 0.0, "address": "Synthetic acceptance address"}
    if role == "DONOR":
        return api("POST", "/donors/me", 201, {**location, "bloodGroup": "O_POSITIVE",
                   "dateOfBirth": "1990-01-01", "availability": "UNAVAILABLE"}, token)
    hospital = role == "HOSPITAL"
    return api("POST", "/hospitals/me" if hospital else "/blood-banks/me", 201,
               {**location, "hospitalName" if hospital else "name": "Synthetic Phase F " + role,
                "registrationNumber": "PF-" + secrets.token_hex(6)}, token)


def counter(password):
    return sql(password, """
        SELECT (SELECT count(*) FROM public.blood_requests),
        (SELECT count(*) FROM public.donor_contact_requests),
        (SELECT count(*) FROM public.blood_bank_request_assignments),
        (SELECT count(*) FROM public.ai_blood_request_demand_snapshots),
        (SELECT coalesce(sum(available_units),0) FROM public.blood_bank_inventory),
        (SELECT count(*) FROM public.user_notifications WHERE type='EMERGENCY_BLOOD_REQUEST');
    """)


def backend_pid():
    result = subprocess.run(["powershell.exe", "-NoProfile", "-NonInteractive", "-Command",
                             "(Get-NetTCPConnection -State Listen -LocalAddress 127.0.0.1 -LocalPort 1482 "
                             "-ErrorAction SilentlyContinue).OwningProcess"],
                            text=True, capture_output=True, timeout=10)
    value = result.stdout.strip()
    return int(value) if result.returncode == 0 and value.isdecimal() else None


def run(password, restart):
    check("Guarded manual PostgreSQL identity and live backend matched", sql(password, "SELECT 'ready';") == ["ready"])
    admin = seed_admin(password)
    city = "Phase F " + secrets.token_hex(7)
    identities, tokens, profiles = {}, {}, {}
    for name, role, kind in (("hospital", "HOSPITAL", "hospitals"), ("other", "HOSPITAL", "hospitals"),
                             ("donor", "DONOR", "donors"), ("bank", "BLOOD_BANK", "blood-banks")):
        identity, _ = account(role)
        token = login(identity)
        item = profile(role, token, city)
        if role == "HOSPITAL":
            api("PUT", QUEUE + "/participation", 403, {"participating": True}, token)
        tail = "?expectedRevision=1" if role == "DONOR" else ""
        api("PUT", f"/admin/{kind}/{item['id']}/verify{tail}", 200, token=admin)
        identities[name], tokens[name], profiles[name] = identity, token, item

    ht, ot, dt, bt = (tokens[key] for key in ("hospital", "other", "donor", "bank"))
    hospital = str(uuid.UUID(profiles["hospital"]["id"]))
    api("PATCH", "/donors/me/availability", 200, {"availability": "AVAILABLE"}, dt)
    inventory = "/blood-banks/me/inventory"
    stock = api("POST", inventory, 201, {"bloodGroup": "O_POSITIVE", "component": "RBC",
                "availableUnits": 1, "expiryDate": (date.today() + timedelta(days=3)).isoformat()}, bt)
    check("Verified hospital participation defaults to off", api("GET", QUEUE + "/participation", 200, token=ht) == {"participating": False})
    api("PUT", QUEUE + "/participation", 200, {"participating": True}, ht)
    directory = api("GET", PUBLIC + "/hospitals?search=" + city.replace(" ", "%20"), 200)
    check("Public directory selects only the opted-in verified hospital", [row["id"] for row in directory] == [hospital])

    form = {"hospitalId": hospital, "representativeName": "Synthetic representative", "callbackNumber": "+12025550123",
            "bloodGroup": "O_POSITIVE", "component": "RBC", "units": 2, "reportedUrgency": "EMERGENCY"}
    def submit(key, expected=201, data=None):
        return api("POST", PUBLIC + "/requests", expected, form if data is None else data,
                   headers={"Idempotency-Key": key})

    def track(credential, expected=200):
        return api("POST", PUBLIC + "/tracking", expected, {"credential": credential})

    before = counter(password)
    key = secrets.token_urlsafe(32)
    result = submit(key)
    credential = result["trackingCredential"]
    check("Tracking credential format and pending status", bool(re.fullmatch(r"[A-Za-z0-9_-]{43}", credential))
          and track(credential) == {"state": "PENDING_VERIFICATION"})
    check("Identical retry returns the original tracking credential", submit(key, 200)["trackingCredential"] == credential)
    submit(key, 409, {**form, "units": 3})
    check("Intake has no official request, matching, assignment, snapshot, stock, or emergency side effects",
          counter(password) == before)
    queue = api("GET", QUEUE + "?state=PENDING_VERIFICATION&urgency=EMERGENCY&size=1&page=0", 200, token=ht)
    item = queue["content"][0]
    request_id = str(uuid.UUID(item["id"]))
    review = f"{QUEUE}/{request_id}"
    check("Queue filters, hospital-derived city and private summary", queue["totalElements"] == 1
          and item["city"] == city and "callbackNumber" not in item and "representativeName" not in item)
    page = api("GET", f"{QUEUE}?reference={request_id}&page=1&size=1", 200, token=ht)
    check("Reference search and pagination", page["totalElements"] == 1 and page["content"] == [])
    detail = api("GET", review, 200, token=ht)
    check("Owning hospital decrypts the expected synthetic contact", detail["representativeName"] == form["representativeName"]
          and detail["callbackNumber"] == form["callbackNumber"])
    api("GET", review, 404, token=ot)
    api("POST", review + "/reject", 403, {"expectedRevision": 1, "reason": "Synthetic"}, dt)
    api("POST", review + "/reject", 400, {"expectedRevision": 1, "reason": " "}, ht)
    check("Cross-hospital detail and donor decision denied; rejection reason required", True)

    def digest(value):
        return base64.urlsafe_b64encode(hashlib.sha256(value.encode()).digest()).decode().rstrip("=")

    hashed = sql(password, f"""
        SELECT submission_digest,tracking_digest,
        encrypted_contact NOT LIKE '%Synthetic representative%' AND encrypted_contact NOT LIKE '%12025550123%',
        (tracking_expires_at-submitted_at)=interval '30 days'
        FROM public.public_blood_assistance_requests WHERE id='{request_id}';
    """)
    check("Database stores ciphertext, exact digests and 30-day expiry",
          hashed == [f"{digest(key)}|{digest(credential)}|t|t"])
    decision = {"expectedRevision": 1, "bloodGroup": "O_POSITIVE", "component": "RBC", "units": 1, "urgency": "ROUTINE"}
    api("PUT", QUEUE + "/participation", 200, {"participating": False}, ht)
    api("POST", review + "/approve", 403, decision, ht)
    api("PUT", QUEUE + "/participation", 200, {"participating": True}, ht)
    official = api("POST", review + "/approve", 200, decision, ht)
    code = official["id"]
    check("Official request uses hospital-confirmed units and urgency", official["units"] == 1 and official["urgency"] == "ROUTINE")
    api("POST", review + "/approve", 409, decision, ht)
    check("Repeated approval conflicts and public status is minimal", track(credential) == {"state": "APPROVED"})
    matches = api("GET", f"/requests/{code}/donor-matches", 200, token=ht)
    check("Synthetic donor appears in official matching", any(row["donorProfileId"] == profiles["donor"]["id"] for row in matches))
    contact = api("POST", f"/requests/{code}/donor-requests", 201, {"donorProfileId": profiles["donor"]["id"]}, ht)["id"]
    api("PUT", f"/donors/me/requests/{contact}/decision", 200, {"status": "ACCEPTED"}, dt)
    api("POST", f"/requests/{code}/donor-requests/{contact}/complete", 200, token=ht)
    bank = "/blood-banks/me/requests"
    assignment = next(row for row in api("GET", bank, 200, token=bt) if row["requestCode"] == code)["assignmentId"]
    api("PUT", f"{bank}/{assignment}/decision", 200, {"decision": "ACCEPTED"}, bt)
    api("POST", f"{bank}/{assignment}/release", 200, token=bt)
    releases = api("GET", "/blood-banks/me/releases", 200, token=bt)
    check("Bank fulfilment persists with stock deducted", bool(releases) and
          next(row for row in api("GET", inventory, 200, token=bt) if row["id"] == stock["id"])["availableUnits"] == 0)

    rejected = submit(secrets.token_urlsafe(32))["trackingCredential"]
    items = api("GET", QUEUE + "?state=PENDING_VERIFICATION", 200, token=ht)["content"]
    reject_id = str(uuid.UUID(items[0]["id"]))
    count = counter(password)
    api("POST", f"{QUEUE}/{reject_id}/reject", 200, {"expectedRevision": 1, "reason": "Synthetic intake rejection"}, ht)
    api("POST", f"{QUEUE}/{reject_id}/reject", 409, {"expectedRevision": 1, "reason": "Synthetic stale rejection"}, ht)
    check("Rejection and stale rejection create no official side effects", counter(password) == count and
          track(rejected) == {"state": "REJECTED"})
    pending_key = secrets.token_urlsafe(32)
    pending = submit(pending_key)["trackingCredential"]
    other_id = str(uuid.UUID(profiles["other"]["id"]))
    api("PUT", QUEUE + "/participation", 200, {"participating": True}, ot)
    retained = submit(secrets.token_urlsafe(32), data={**form, "hospitalId": other_id})["trackingCredential"]
    other_request = api("GET", QUEUE + "?state=PENDING_VERIFICATION", 200, token=ot)["content"][0]["id"]
    lifecycle = api("POST", "/users/me/account-deletion", 200,
                    {"password": identities["other"]["password"], "acknowledged": True}, ot)
    admin_action = f"/admin/account-deletion-requests/{lifecycle['id']}/approve"
    api("POST", admin_action, 200, {"expectedRevision": lifecycle["revision"]}, admin)
    api("POST", f"{QUEUE}/{other_request}/approve", 401, decision, ot)
    submit(secrets.token_urlsafe(32), 403, {**form, "hospitalId": other_id})
    check("Pending assistance survives Phase E deactivation and does not block it",
          track(retained) == {"state": "PENDING_VERIFICATION"})
    proof = f"""
        SELECT a.state,a.revision,b.request_code,(SELECT count(*) FROM public.public_blood_assistance_events e WHERE e.request_id=a.id)
        FROM public.public_blood_assistance_requests a JOIN public.blood_requests b ON b.id=a.official_request_id
        WHERE a.id='{request_id}';
    """
    check("One official linkage and exactly two audit events persisted", sql(password, proof) == [f"APPROVED|2|{code}|2"])
    previous_pid = backend_pid()
    if previous_pid is None:
        raise RuntimeError("Could not identify the isolated backend listener before restart")
    restart.touch(exist_ok=False)
    deadline = time.monotonic() + 120
    while time.monotonic() < deadline:
        try:
            current_pid = backend_pid()
            if current_pid is None or current_pid == previous_pid:
                time.sleep(1)
                continue
            sql(password, "SELECT 'ready';")
            if (track(credential) == {"state": "APPROVED"} and track(rejected) == {"state": "REJECTED"}
                    and track(pending) == {"state": "PENDING_VERIFICATION"} and
                    submit(pending_key, 200)["trackingCredential"] == pending):
                break
        except (RuntimeError, OSError):
            pass
        time.sleep(1)
    else:
        raise RuntimeError("Isolated backend did not return with the original credentials")
    track("invalid", 404)
    check("Tracking, opt-in, contact decryption, audit linkage and releases survive restart",
          api("GET", QUEUE + "/participation", 200, token=ht) == {"participating": True}
          and api("GET", review, 200, token=ht)["callbackNumber"] == form["callbackNumber"]
          and sql(password, proof) == [f"APPROVED|2|{code}|2"]
          and api("GET", "/blood-banks/me/releases", 200, token=bt) == releases)


def main():
    if not sys.stdin.isatty():
        raise RuntimeError("Use a local interactive console for private input")
    if sys.argv[1:] == ["--prepare-existing-browser"]:
        prepare_existing_browser()
        return
    name = input("Launcher restart signal path (shown in the READY line): ").strip().strip('"')
    signal = Path(name).resolve()
    if (signal.parent != (ROOT / "target").resolve()
            or not re.fullmatch(r"phase-f-restart-[0-9a-f]{32}\.signal", signal.name) or signal.exists()):
        raise RuntimeError("Enter the unused Phase F restart signal path printed by the running launcher")
    with warnings.catch_warnings():
        warnings.simplefilter("error", getpass.GetPassWarning)
        password = getpass.getpass("Rehearsal postgres password (hidden): ")
    if not password:
        raise RuntimeError("A private password is required")
    run(password, signal)
    print("PASS: authenticated API, database and restart subset completed. Review outstanding acceptance scenarios.")


def prepare_existing_browser():
    marker = "957b691bccf5"
    with warnings.catch_warnings():
        warnings.simplefilter("error", getpass.GetPassWarning)
        password = getpass.getpass("Rehearsal postgres password (hidden): ")
    if not password:
        raise RuntimeError("A private password is required")
    rows = sql(password, f"""
        SELECT h.id,h.verified FROM public.hospital_profiles h JOIN public.users u ON u.id=h.user_id
        WHERE u.email='phasef-browser-{marker}@example.invalid' AND u.role='HOSPITAL' AND u.enabled
          AND h.city='Phase F {marker}';
    """)
    if len(rows) != 1:
        raise RuntimeError("The existing synthetic browser profile must be prepared first")
    identifier, verified = rows[0].split("|")
    hospital = str(uuid.UUID(identifier))
    if verified != "t":
        administrator = seed_admin(password)
        api("PUT", f"/admin/hospitals/{hospital}/verify", 200, token=administrator)
    check("Existing synthetic hospital verified through the administrator workflow", True)
    for _ in range(50):
        directory = api("GET", PUBLIC + "/hospitals?search=Phase%20F%20" + marker, 200)
        if any(item["id"] == hospital for item in directory):
            break
        time.sleep(5)
    else:
        raise RuntimeError("The hospital browser did not enable participation before timeout")
    pending = sql(password, f"""
        SELECT count(*) FROM public.public_blood_assistance_requests
        WHERE hospital_id='{hospital}' AND state='PENDING_VERIFICATION';
    """)
    if pending == ["0"]:
        api("POST", PUBLIC + "/requests", 201, {
            "hospitalId": hospital, "representativeName": "Synthetic browser representative",
            "callbackNumber": "+12025550182", "bloodGroup": "O_POSITIVE", "component": "RBC",
            "units": 1, "reportedUrgency": "ROUTINE",
        }, headers={"Idempotency-Key": secrets.token_urlsafe(32)})
    elif pending != ["1"]:
        raise RuntimeError("Unexpected number of pending requests on the browser fixture")
    print("PASS: existing hospital opted in and one synthetic request is pending for browser review.")


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, OSError, ValueError, KeyError, StopIteration, getpass.GetPassWarning) as problem:
        message = str(problem) if type(problem) is RuntimeError else type(problem).__name__
        print(f"STOP: {message}", file=sys.stderr)
        sys.exit(1)
