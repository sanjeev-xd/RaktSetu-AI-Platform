"""Priority 5 guarded live tests. Run from an interactive local console."""
import argparse
import base64
from concurrent.futures import ThreadPoolExecutor
from contextlib import ExitStack
from datetime import date, timedelta
import getpass
import hashlib
import importlib.util
import inspect
import json
import math
import os
from pathlib import Path
import re
import secrets
import socket
import subprocess
import sys
import time
from statistics import median, quantiles
from urllib.error import HTTPError
from urllib.request import Request, urlopen
import uuid
import warnings

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("p4", ROOT / "scripts/priority4-rehearsal.py")
p4 = importlib.util.module_from_spec(spec)
spec.loader.exec_module(p4)
CHECKPOINT = Path.home() / "AppData/Local/RaktSetu/SourceCheckpoint-Priority4-20261205-145501Z-40c9da94"
CHECKSUM = "5bf85dc45934b0af5a2b17ec912be80e2b6e1e07d3818a382b943872580e1916"
DEPS = ROOT / "target/priority5-browser-deps"


def verify_checkpoint():
    archive = CHECKPOINT / "raktsetu-priority4-source.zip"
    if hashlib.sha256(archive.read_bytes()).hexdigest() != CHECKSUM:
        raise RuntimeError("Accepted source checkpoint checksum mismatch")
    manifest = json.loads((CHECKPOINT / "manifest.json").read_bytes())
    source = {"raktsetu backend": ROOT, "raktsetu-ai": p4.FRONTEND, "raktsetu-ai-service": p4.PYTHON}
    drift = []
    for row in manifest["files"]:
        project, relative = row["path"].split("/", 1)
        if project not in source:
            continue
        path = source[project] / relative
        expected = manifest["redactions"].get(row["path"], {}).get("source_sha256", row["sha256"])
        if not path.is_file() or hashlib.sha256(path.read_bytes()).hexdigest() != expected:
            drift.append(row["path"])
    if drift:
        raise RuntimeError("Accepted source changed; review and pin candidate first: " + ", ".join(drift))
    print("Checkpoint and all accepted project files verified.", flush=True)


def playwright():
    sys.path.insert(0, str(DEPS))
    from playwright.sync_api import sync_playwright
    return sync_playwright


def browser_tools():
    with playwright()() as driver:
        engine = driver.chromium.launch(channel="msedge", headless=True)
        try:
            page = engine.new_page()
            page.goto("data:text/html,<h1>Priority 5 browser tool check</h1>")
            page.get_by_role("heading", name="Priority 5 browser tool check").wait_for()
        finally:
            engine.close()
    print("Local Edge automation operational.", flush=True)


def api(base, method, path, status, body=None, token=None, extra_headers=None, binary=False):
    expected = (status,) if isinstance(status, int) else status
    request = Request(base + "/api" + path, method=method,
                      data=json.dumps(body).encode() if body is not None else None,
                      headers={"Content-Type": "application/json",
                               **({"Authorization": "Bearer " + token} if token else {}),
                               **(extra_headers or {})})
    try:
        with urlopen(request, timeout=6) as response:
            if response.status not in expected:
                raise RuntimeError(f"{method} {path}: expected {status}, got {response.status}")
            data = response.read()
            return data if binary else json.loads(data) if data else None
    except HTTPError as error:
        if error.code not in expected:
            raise RuntimeError(f"{method} {path}: expected {status}, got {error.code}") from None


def identity():
    return {"email": f"priority5-{secrets.token_hex(8)}@example.invalid",
            "phone": "+1202" + str(secrets.randbelow(9000000) + 1000000),
            "password": secrets.token_urlsafe(32)}


def seed_admin(target, admin):
    account = identity()
    repository = Path.home() / ".m2/repository/org/springframework"
    jars = [repository / "security/spring-security-crypto/6.5.11/spring-security-crypto-6.5.11.jar"]
    jars.extend(sorted((repository / "spring-jcl").glob("*/*.jar"))[-1:])
    if len(jars) != 2 or not all(jar.is_file() for jar in jars):
        raise RuntimeError("Cached Spring BCrypt tools unavailable")
    result = subprocess.run(["java", "--class-path", os.pathsep.join(map(str, jars)),
                             str(ROOT / "scripts/Phase15FixtureHash.java")],
                            input=account["password"] + "\n", text=True, capture_output=True, timeout=30)
    digest = result.stdout.strip()
    if result.returncode or not re.fullmatch(r"\$2[aby]\$\d{2}\$[./A-Za-z0-9]{53}", digest):
        raise RuntimeError("Could not create a synthetic administrator password hash")
    if target != p4.phase_g.TARGET or not re.fullmatch(r"raktsetu_p5_[0-9a-f]{32}", target):
        raise RuntimeError("Synthetic admin target rejected")
    # Use stdin so even the test password hash is absent from command-line arguments.
    command = [str(p4.phase_g.PSQL), "-X", "-w", "-qAt", "-h", "127.0.0.1", "-p", "5435",
               "-U", "postgres", "-d", target, "-v", "ON_ERROR_STOP=1"]
    env = p4.clean_env()
    env.update(PGPASSWORD=admin, PGCONNECT_TIMEOUT="5")
    try:
        result = subprocess.run(command, env=env, text=True, capture_output=True, timeout=20, input=f"""
            BEGIN;
            {p4.phase_g.IDENTITY}
            DO $$ BEGIN
              IF current_database() <> '{target}' THEN RAISE EXCEPTION 'Unexpected fixture target'; END IF;
            END $$;
            INSERT INTO public.users(id,name,email,phone,password_hash,role,verified,enabled,created_at,updated_at)
            VALUES ('{uuid.uuid4()}','Synthetic Priority 5 admin','{account['email']}','{account['phone']}',
                    '{digest}','ADMIN',true,true,current_timestamp,current_timestamp);
            COMMIT;
        """)
        if result.returncode:
            raise RuntimeError("Synthetic administrator provisioning failed on the disposable clone")
    finally:
        env.clear()
    return account


def available_ports():
    ports = set()
    while len(ports) < 3:
        ports.add(p4.free_port())
    return (f"http://127.0.0.1:{port}" for port in sorted(ports))


def preflight_assistance(base):
    try:
        api(base, "GET", "/public/blood-assistance/hospitals?search=Priority5Readiness", 200)
    except RuntimeError as error:
        raise RuntimeError(f"Assistance readiness failed before fixture writes: {error}") from None
    print("Assistance readiness passed with dedicated rehearsal keys.", flush=True)


def start_stack(stack, workspace, target, runtime, token, *, extended=False, sanitized=False, python_command=None):
    ai, base, web = available_ports()
    port = lambda url: url.rsplit(":", 1)[1]
    child = p4.clean_env()
    child.update(RAKTSETU_AI_SERVICE_TOKEN=token, PYTHONDONTWRITEBYTECODE="1")
    try:
        python = python_command or [str(p4.PYTHON / ".venv/Scripts/python.exe"), "-m", "uvicorn"]
        p4.service(stack, [*python, "app.phase_i:app",
                           "--host", "127.0.0.1", "--port", port(ai)], p4.PYTHON, child,
                   ai + "/healthz", "FastAPI", None if sanitized else workspace / "priority5-python.log")
        child.update(RAKTSETU_EXPERIMENTALAI_ENABLED="true",
                     SPRING_PROFILES_ACTIVE="dev", SERVER_ADDRESS="127.0.0.1", SERVER_PORT=port(base),
                     DB_URL=f"jdbc:postgresql://127.0.0.1:5435/{target}", DB_USERNAME="raktsetu",
                     DB_PASSWORD=runtime, APP_CORS_ALLOWED_ORIGINS=web,
                     JWT_SECRET_BASE64=base64.b64encode(secrets.token_bytes(48)).decode(),
                     APP_ASSISTANCE_CONTACT_KEY=base64.b64encode(secrets.token_bytes(32)).decode(),
                     APP_ASSISTANCE_TRACKING_KEYS="1:" + base64.b64encode(secrets.token_bytes(32)).decode(),
                     SPRING_APPLICATION_JSON=json.dumps({
                         "raktsetu": {"ai": {"service": {"base-url": ai}}},
                         "app": {"assistance": {"enabled": True, "tracking-days": 30, "tracking-version": 1},
                                 **({"rewards": {"certificates": True, "points": 7,
                                                "reminders-enabled": False}} if extended else {})}}))
        p4.maven(workspace, ["-DskipTests", "package"], p4.clean_env())
        jars = tuple((workspace / "target").glob("*.jar"))
        if len(jars) != 1:
            raise RuntimeError("Unexpected number of packaged backend artifacts")
        p4.service(stack, ["java", "-jar", str(jars[0])], workspace, child, base + "/api/health",
                   "Spring Boot", None if sanitized else workspace / "priority5-java.log")
        preflight_assistance(base)
    finally:
        child.clear()
    web_env = p4.clean_env()
    web_env.update(VITE_API_BASE_URL=base + "/api", VITE_USE_MOCKS="false")
    vite = ["node", str(p4.FRONTEND / "node_modules/vite/bin/vite.js")]
    output = workspace / "frontend-dist"
    subprocess.run(vite + ["build", "--configLoader", "runner", "--outDir", str(output)],
                   cwd=p4.FRONTEND, env=web_env, check=True, timeout=180)
    p4.service(stack, vite + ["preview", "--configLoader", "runner", "--host", "127.0.0.1",
               "--port", port(web), "--strictPort", "--outDir", str(output)], p4.FRONTEND, web_env,
               web, "Frontend", None if sanitized else workspace / "priority5-frontend.log")
    if sanitized:
        (workspace / "priority5-service-readiness.json").write_text(
            json.dumps({"fastapi": "ready", "spring": "ready", "assistance": "ready", "frontend": "ready",
                        "ports": [int(port(url)) for url in (ai, base, web)]}, indent=2), encoding="utf-8")
    return ai, base, web


def extended_cases(base, origin, admin, profiles, record, workspace):
    _, hospital, _ = profiles["HOSPITAL"]
    bank_account, bank, _ = profiles["BLOOD_BANK"]
    item, tracking, address = profiles["assistance"]
    administrator = auth_token(base, admin)
    donor = identity()
    api(base, "POST", "/auth/register", 201, {**donor, "name": "Synthetic Priority 5 rewards donor", "role": "DONOR"})
    dt = auth_token(base, donor)
    profile = api(base, "POST", "/donors/me", 201, {**address, "bloodGroup": "O_NEGATIVE",
                  "dateOfBirth": "1990-01-01", "availability": "UNAVAILABLE"}, dt)
    api(base, "PUT", f"/admin/donors/{profile['id']}/verify?expectedRevision=1", 200, token=administrator)
    api(base, "PATCH", "/donors/me/availability", 200, {"availability": "AVAILABLE"}, dt)

    settings = "/users/me/notification-preferences"
    before = api(base, "GET", settings, 200, token=dt)
    invitation = next(entry for entry in before["preferences"] if entry["category"] == "DONATION_INVITATIONS")
    update = {"expectedRevision": before["revision"], "changes": [
        {"category": invitation["category"], "channel": invitation["channel"], "enabled": False}]}
    api(base, "PUT", settings, 200, update, dt)
    api(base, "PUT", settings, 409, update, dt)
    current = api(base, "GET", settings, 200, token=auth_token(base, donor))
    if next(entry for entry in current["preferences"] if entry["category"] == invitation["category"])["enabled"]:
        raise RuntimeError("Invitation opt-out did not survive a fresh login")

    stock = api(base, "POST", "/blood-banks/me/inventory", 201,
                {"bloodGroup": "O_NEGATIVE", "component": "RBC", "availableUnits": 2,
                 "expiryDate": (date.today() + timedelta(days=14)).isoformat()}, bank)
    queue = f"/hospitals/me/blood-assistance/{item['id']}"
    decision = {"expectedRevision": item["revision"], "bloodGroup": "O_NEGATIVE",
                "component": "RBC", "units": 1, "urgency": "ROUTINE"}
    api(base, "POST", queue + "/approve", 403, decision, bank)
    with ThreadPoolExecutor(max_workers=2) as pool:
        attempts = [pool.submit(api, base, "POST", queue + "/approve", (200, 409), decision, hospital)
                    for _ in range(2)]
        approvals = [attempt.result() for attempt in attempts]
    winners = [value for value in approvals if value is not None]
    if len(winners) != 1:
        raise RuntimeError("Concurrent assistance approval did not produce exactly one committed success")
    official = winners[0]
    api(base, "POST", queue + "/approve", 409, decision, hospital)
    tracked = api(base, "POST", "/public/blood-assistance/tracking", 200, {"credential": tracking})
    if tracked != {"state": "APPROVED"} or official["units"] != 1:
        raise RuntimeError("Approved assistance public/official result inconsistent")
    record("P5-ASSIST-02", "Hospital approval creates one official request; wrong role and stale revision refused")

    request = f"/requests/{official['id']}"
    matches = api(base, "GET", request + "/donor-matches", 200, token=hospital)
    if not any(match["donorProfileId"] == profile["id"] for match in matches):
        raise RuntimeError("Approved eligible synthetic donor was missing from matching")
    contact = api(base, "POST", request + "/donor-requests", 201, {"donorProfileId": profile["id"]}, hospital)
    notifications = api(base, "GET", "/notifications", 200, token=dt)
    if any(row["type"] == "DONOR_CONSENT_REQUEST" and row["relatedRequestId"] == official["id"]
           for row in notifications):
        raise RuntimeError("Opted-out regular invitation appeared in the donor inbox")
    outstanding = api(base, "GET", "/donors/me/requests", 200, token=dt)
    if not any(row["id"] == contact["id"] and row["status"] == "PENDING" for row in outstanding):
        raise RuntimeError("Opt-out hid the invitation itself")
    record("P5-NOTIFY-02", "Donor inbox suppresses the opted-out notice while preserving the invitation")
    with playwright()() as driver:
        browser = driver.chromium.launch(channel="msedge", headless=True)
        try:
            donor_page = browser.new_page(viewport={"width": 390, "height": 844})
            login(donor_page, origin, donor)
            donor_page.goto(origin + "/app/emergency")
            invitation_card = donor_page.locator("article").filter(has_text=official["id"])
            decision_url = f"{base}/api/donors/me/requests/{contact['id']}/decision"
            with donor_page.expect_response(lambda response: response.url == decision_url) as event:
                invitation_card.get_by_role("button", name="Accept", exact=True).click()
            if event.value.status != 200:
                raise RuntimeError("Browser donor consent did not persist")
            current = api(base, "GET", "/donors/me/requests", 200, token=dt)
            if not any(row["id"] == contact["id"] and row["status"] == "ACCEPTED" for row in current):
                raise RuntimeError("Donor contact state did not reconcile after UI consent")
        finally:
            browser.close()
    api(base, "POST", request + f"/donor-requests/{contact['id']}/complete", 200, token=hospital)
    after = api(base, "GET", "/donors/me", 200, token=dt)
    if not after["lastDonationDate"] or after["donationIntervalPassed"]:
        raise RuntimeError("Completed donation did not establish the persisted cooldown")
    record("P5-DONOR-02", "Approved assistance to matching, mobile donor UI consent, completion and cooldown")
    assignments = api(base, "GET", "/blood-banks/me/requests", 200, token=bank)
    matching = [entry for entry in assignments if entry["requestCode"] == official["id"]]
    if len(matching) != 1:
        raise RuntimeError("Expected one real bank assignment for the assistance-linked request")
    with playwright()() as driver:
        browser = driver.chromium.launch(channel="msedge", headless=True)
        try:
            bank_page = browser.new_page()
            login(bank_page, origin, bank_account)
            bank_page.goto(origin + "/app/bank-requests")
            card = bank_page.locator("article").filter(has_text=official["id"])
            card.get_by_role("button", name="Accept willingness", exact=True).click()
            card.get_by_role("button", name="Confirm Blood Release", exact=True).click()
            url = f"{base}/api/blood-banks/me/requests/{matching[0]['assignmentId']}/release"
            with bank_page.expect_response(lambda response: response.url == url) as event:
                bank_page.get_by_role("button", name="Confirm release", exact=True).click()
            if event.value.status != 200:
                raise RuntimeError("Browser bank release was rejected")
        finally:
            browser.close()
    stock_after = api(base, "GET", "/blood-banks/me/inventory", 200, token=bank)
    hospital_after = api(base, "GET", "/requests", 200, token=hospital)
    if (not any(row["id"] == stock["id"] and row["availableUnits"] == 1 for row in stock_after)
            or not any(row["requestCode"] == official["id"] and row["status"] == "FULFILLED"
                       for row in hospital_after)):
        raise RuntimeError("Browser bank release did not persist consistent stock and hospital status")
    record("P5-RELEASE-02", "Bank accepts and confirms release in browser; hospital and stock reconcile")

    receipts = api(base, "GET", "/donors/me/rewards/events?kind=CERTIFICATE", 200, token=dt)
    if receipts["totalElements"] != 1:
        raise RuntimeError("Expected exactly one donor certificate")
    certificate = "/donors/me/rewards/certificates/" + receipts["content"][0]["id"] + "/pdf"
    pdf = api(base, "GET", certificate, 200, token=dt, binary=True)
    if not pdf.startswith(b"%PDF-"):
        raise RuntimeError("Owner certificate was not returned as a PDF")
    api(base, "GET", certificate, 403, token=bank)
    record("P5-REWARD-01", "Completed donation grants exactly one owner-only PDF certificate")

    with playwright()() as driver:
        browser = driver.chromium.launch(channel="msedge", headless=True)
        try:
            page = browser.new_page(viewport={"width": 390, "height": 844})
            login(page, origin, donor)
            page.goto(origin + "/app/settings")
            page.get_by_role("heading", name="Settings", exact=True).wait_for()
            preference = page.get_by_role("switch", name=invitation["label"])
            preference.wait_for()
            if preference.get_attribute("aria-checked") != "false":
                raise RuntimeError("Mobile settings did not show persisted preference")
            page.goto(origin + "/app/benefits")
            page.get_by_role("button", name="View certificate").first.click()
            page.get_by_role("region", name="Certificate preview").wait_for()
            record("P5-NOTIFY-01", "Preference persists across login, stale revision refused, and mobile settings reflect opt-out")
            record("P5-REWARD-02", "Mobile eligible donor can reach the issued certificate")
            pa = browser.new_page()
            login(pa, origin, admin)
            pa.goto(origin + "/app/requests")
            heading = pa.get_by_role("heading", name="Platform blood requests")
            heading.wait_for()
            # Capture the fixed heading only, excluding all account and request content.
            heading.screenshot(path=str(workspace / "priority5-admin-heading.png"))
            pa.set_viewport_size({"width": 390, "height": 844})
            if not heading.is_visible():
                raise RuntimeError("Admin requests heading is unavailable at mobile width")
            if not pa.evaluate("document.documentElement.scrollWidth <= window.innerWidth + 1"):
                raise RuntimeError("Authenticated admin content overflows the mobile viewport")
            pa.keyboard.press("Tab")
            if not pa.evaluate("""() => {
                const e = document.activeElement, r = e.getBoundingClientRect();
                return e !== document.body && r.width > 0 && r.height > 0
                  && r.bottom > 0 && r.top < innerHeight && r.right > 0 && r.left < innerWidth;
            }"""):
                raise RuntimeError("Authenticated mobile first keyboard focus is outside the viewport")
            contrast = heading.evaluate("""element => {
                const canvas = document.createElement('canvas');
                canvas.width = canvas.height = 1;
                const ctx = canvas.getContext('2d', {willReadFrequently: true});
                const rgba = value => {
                    ctx.clearRect(0, 0, 1, 1);
                    ctx.fillStyle = value;
                    ctx.fillRect(0, 0, 1, 1);
                    return [...ctx.getImageData(0, 0, 1, 1).data];
                };
                const stack = [];
                for (let node = element; node; node = node.parentElement) {
                    stack.push(rgba(getComputedStyle(node).backgroundColor));
                }
                const mix = (base, top) => base.map((value, i) =>
                    value * (1 - top[3] / 255) + top[i] * top[3] / 255);
                const bg = stack.reverse().reduce(mix, [255, 255, 255]);
                const fg = mix(bg, rgba(getComputedStyle(element).color));
                const l = color => color.map(x => x / 255)
                    .map(x => x <= .04045 ? x / 12.92 : ((x + .055) / 1.055) ** 2.4)
                    .reduce((total, x, i) => total + x * [.2126, .7152, .0722][i], 0);
                return (Math.max(l(fg), l(bg)) + .05) / (Math.min(l(fg), l(bg)) + .05);
            }""")
            if contrast < 4.5:
                raise RuntimeError("Authenticated admin heading contrast fell below the 4.5 sample threshold")
            record("P5-A11Y-01", "Authenticated mobile reflow, visible keyboard focus and heading contrast")
            record("P5-ADMIN-01", "Authenticated admin reaches the live requests monitor")
        finally:
            browser.close()

    for route in ("/admin/ai/models", "/admin/ai/predictions", "/admin/ai/training-runs"):
        registry = api(base, "GET", route, 200, token=administrator)
        if not isinstance(registry.get("content"), list):
            raise RuntimeError("Admin AI registry list response is invalid")
        api(base, "GET", route, 403, token=dt)
    capability = api(base, "GET", "/admin/ai/intelligence/capabilities", 200, token=administrator)
    if (capability.get("synthetic") is not True or capability.get("productionReady") is not False
            or capability.get("data", {}).get("modelActivated") is not False):
        raise RuntimeError("Experimental AI safety envelope changed")
    record("P5-AI-02", "Read-only model governance role checks and inactive experimental capability")
    actor = identity()
    api(base, "POST", "/auth/register", 201, {**actor, "name": "Synthetic Priority 5 lifecycle", "role": "DONOR"})
    token = auth_token(base, actor)
    deletion = api(base, "POST", "/users/me/account-deletion", 200,
                   {"password": actor["password"], "acknowledged": True}, token)
    api(base, "GET", "/users/me/account-deletion", 401, token=token)
    credentials = {name: actor[name] for name in ("email", "password")}
    recovered = api(base, "POST", "/auth/account-recovery/complete", 200, credentials)
    api(base, "GET", "/users/me/account-deletion", 401, token=token)
    if deletion["state"] != "RECOVERY_PERIOD" or recovered["state"] != "RECOVERED" or not auth_token(base, actor):
        raise RuntimeError("Soft deactivation and recovery state did not reconcile")
    record("P5-LIFECYCLE-01", "Donor deactivation revokes old session; recovery requires a fresh login")
    samples = {}
    for path in ("/health", "/admin/dashboard", "/admin/ai/intelligence/capabilities"):
        api(base, "GET", path, 200, token=administrator)
        latency = []
        for _ in range(12):
            started = time.perf_counter()
            api(base, "GET", path, 200, token=administrator)
            latency.append((time.perf_counter() - started) * 1000)
        samples[path] = {"requests": len(latency), "errors": 0,
                         "median_ms": round(median(latency), 2),
                         "p95_ms": round(quantiles(latency, n=20, method="inclusive")[18], 2)}
    (workspace / "priority5-performance-sample.json").write_text(json.dumps(samples, indent=2), encoding="utf-8")
    record("P5-PERF-01", "Bounded local read latency sampled without HTTP errors; no capacity claim")

def database_performance(target, admin, workspace, record):
    lines = p4.sql(target, "postgres", admin, """
        BEGIN READ ONLY;
        SET LOCAL statement_timeout = '4s';
        SET LOCAL lock_timeout = '1s';
        EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)
        SELECT request_code, status, created_at FROM public.blood_requests
        WHERE hospital_profile_id = (
            SELECT h.id FROM public.hospital_profiles h JOIN public.users u ON h.user_id=u.id
            WHERE lower(u.email) LIKE 'priority5-%@example.invalid'
            ORDER BY h.id LIMIT 1
        )
        ORDER BY created_at DESC LIMIT 20;
        ROLLBACK;
    """)
    plan = json.loads("\n".join(lines))[0]
    sanitized = {}
    for key in ("Planning Time", "Execution Time"):
        sanitized[key] = plan[key]
    sanitized["plan_node_types"] = []

    def walk(node):
        sanitized["plan_node_types"].append(node["Node Type"])
        for child in node.get("Plans", []):
            walk(child)

    walk(plan["Plan"])
    (workspace / "priority5-query-plan-summary.json").write_text(json.dumps(sanitized, indent=2), encoding="utf-8")
    record("P5-PERF-02", "Bounded read-only PostgreSQL request-history query plan captured")

def login(page, origin, account):
    page.goto(origin + "/login")
    page.get_by_label("Email", exact=True).fill(account["email"])
    page.get_by_label("Password", exact=True).fill(account["password"])
    page.get_by_role("button", name="Log in", exact=True).click()
    page.wait_for_url(re.compile(r"/app(?:/|$)"))


def auth_token(base, account):
    return api(base, "POST", "/auth/login", 200,
               {field: account[field] for field in ("email", "password")})["accessToken"]


def live_role_cases(base, admin_account, record, *, resume=False, extended=False, setup_only=False):
    admin_token = auth_token(base, admin_account)
    profiles = {}
    city = "Priority Five " + secrets.token_hex(4)
    location = {"city": city, "latitude": -88.0, "longitude": 0.0, "address": "Synthetic acceptance address"}
    for role, resource, name_field in (("HOSPITAL", "hospitals", "hospitalName"),
                                        ("BLOOD_BANK", "blood-banks", "name")):
        member = identity()
        name = "Synthetic Priority 5 " + role
        api(base, "POST", "/auth/register", 201, {**member, "name": name, "role": role})
        token = auth_token(base, member)
        profile = api(base, "POST", f"/{resource}/me", 201,
                      {**location, name_field: name, "registrationNumber": "P5-" + secrets.token_hex(6)}, token)
        if profile.get("verified") is not False:
            raise RuntimeError(f"New synthetic {role} was unexpectedly verified")
        api(base, "PUT", f"/admin/{resource}/{profile['id']}/verify", 200, token=admin_token)
        verified = api(base, "GET", f"/{resource}/me", 200, token=token)
        if verified.get("verified") is not True:
            raise RuntimeError(f"Admin approval did not persist for {role}")
        profiles[role] = (member, token, name)
    if setup_only:
        return profiles
    if not resume and not extended:
        record("P5-VERIFY-01", "Hospital and blood bank profile approval persisted across roles")

    _, bank, _ = profiles["BLOOD_BANK"]
    _, hospital, hospital_name = profiles["HOSPITAL"]
    if not resume and not extended:
        stock = api(base, "POST", "/blood-banks/me/inventory", 201,
                    {"bloodGroup": "O_NEGATIVE", "component": "RBC", "availableUnits": 5,
                     "expiryDate": (date.today() + timedelta(days=14)).isoformat()}, bank)
        search = api(base, "GET", "/inventory/available?group=O_NEGATIVE&component=RBC&units=2&city="
                     + city.replace(" ", "%20"), 200)
        if not search:
            raise RuntimeError("Public inventory search returned no fixture stock")
        created = api(base, "POST", "/requests", 200,
                      {"group": "O_NEGATIVE", "component": "RBC", "units": 2, "urgency": "URGENT",
                       "hospital": hospital_name, "city": city}, hospital)
        code = created["id"]
        assignments = api(base, "GET", "/blood-banks/me/requests", 200, token=bank)
        matching = [row for row in assignments if row["requestCode"] == code]
        if len(matching) != 1:
            raise RuntimeError("Expected exactly one assignment for the synthetic request")
        path = "/blood-banks/me/requests/" + matching[0]["assignmentId"]
        api(base, "PUT", path + "/decision", 200, {"decision": "ACCEPTED"}, bank)
        release = api(base, "POST", path + "/release", 200, token=bank)
        current = api(base, "GET", "/blood-banks/me/inventory", 200, token=bank)
        if release["releasedUnits"] != 2 or release["requestCode"] != code or not any(
                row["id"] == stock["id"] and row["availableUnits"] == 3 for row in current):
            raise RuntimeError("Request, release and inventory persisted totals do not reconcile")
        history = api(base, "GET", "/requests", 200, token=hospital)
        if not any(row.get("requestCode", row.get("id")) == code and row["status"] == "FULFILLED" for row in history):
            raise RuntimeError("Fulfilled request not visible to its hospital")
        record("P5-RELEASE-01", "Live public inventory, request, assignment, release and persisted stock reconcile")

    public = "/public/blood-assistance"
    queue = "/hospitals/me/blood-assistance"
    api(base, "PUT", queue + "/participation", 200, {"participating": True}, hospital)
    directory = api(base, "GET", public + "/hospitals?search=" + city.replace(" ", "%20"), 200)
    if len(directory) != 1:
        raise RuntimeError("Public assistance directory did not isolate the synthetic hospital")
    form = {"hospitalId": directory[0]["id"], "representativeName": "Synthetic representative",
            "callbackNumber": "+12025550123", "bloodGroup": "O_NEGATIVE", "component": "RBC",
            "units": 1, "reportedUrgency": "ROUTINE"}
    headers = {"Idempotency-Key": secrets.token_urlsafe(32)}
    submitted = api(base, "POST", public + "/requests", 201, form, extra_headers=headers)
    retry = api(base, "POST", public + "/requests", 200, form, extra_headers=headers)
    tracked = api(base, "POST", public + "/tracking", 200, {"credential": submitted["trackingCredential"]})
    api(base, "GET", queue, 403, token=bank)
    if retry["trackingCredential"] != submitted["trackingCredential"] or tracked != {"state": "PENDING_VERIFICATION"}:
        raise RuntimeError("Public assistance retry or private tracking contract failed")
    pending = api(base, "GET", queue + "?state=PENDING_VERIFICATION", 200, token=hospital)
    if pending["totalElements"] != 1 or not pending["content"] or "callbackNumber" in pending["content"][0]:
        raise RuntimeError("Public assistance did not persist a private queue record")
    if extended:
        profiles["assistance"] = (pending["content"][0], submitted["trackingCredential"], location)
    else:
        record("P5-ASSIST-01", "Public intake, idempotent retry, status tracking, hospital queue and bank denial")
    return profiles

def browser_cases(origin, base, admin, profiles, record):
    with playwright()() as driver:
        engine = driver.chromium.launch(channel="msedge", headless=True)
        try:
            guest = engine.new_page()
            guest.goto(origin + "/app/models")
            guest.wait_for_url("**/login**")
            api(base, "GET", "/admin/ai/intelligence/capabilities", 401)
            record("P5-AUTH-01", "Anonymous browser redirect and protected API denial")
            account = identity()
            guest.goto(origin + "/register")
            guest.get_by_role("radio", name="Donor", exact=True).click()
            for field, value in (("Full name", "Synthetic Priority 5 donor"), ("Phone", account["phone"]),
                                 ("City", "Priority Five Fixture"), ("Email", account["email"]),
                                 ("Password", account["password"])):
                guest.get_by_label(field, exact=True).fill(value)
            with guest.expect_response(lambda response: response.url == base + "/api/auth/register") as event:
                guest.get_by_role("button", name="Create account", exact=True).click()
            if event.value.status != 201:
                raise RuntimeError(f"Browser donor registration returned HTTP {event.value.status}")
            login(guest, origin, account)
            donor = api(base, "POST", "/auth/login", 200,
                        {name: account[name] for name in ("email", "password")})
            if donor["role"] != "DONOR":
                raise RuntimeError("Persisted browser-registered donor has incorrect role")
            api(base, "GET", "/admin/ai/intelligence/capabilities", 403, token=donor["accessToken"])
            record("P5-AUTH-02", "Browser registration and fresh database-backed login; donor denied admin API")
            profile = api(base, "POST", "/donors/me", 201,
                          {"city": "Priority Five Fixture", "latitude": -88.0, "longitude": 0.0,
                           "address": "Synthetic acceptance address", "bloodGroup": "O_NEGATIVE",
                           "dateOfBirth": "1990-01-01", "availability": "UNAVAILABLE"}, donor["accessToken"])
            if profile["verificationStatus"] != "PENDING":
                raise RuntimeError("New donor profile did not enter verification")
            api(base, "PUT", f"/admin/donors/{profile['id']}/verify?expectedRevision=1", 200,
                token=auth_token(base, admin))
            changed = api(base, "PATCH", "/donors/me/availability", 200,
                          {"availability": "AVAILABLE"}, donor["accessToken"])
            verified = api(base, "GET", "/donors/me", 200, token=donor["accessToken"])
            if changed["availability"] != "AVAILABLE" or verified["verificationStatus"] != "APPROVED":
                raise RuntimeError("Approved donor verification or availability did not persist")
            record("P5-DONOR-01", "Browser-created donor was verified by an admin and changed availability")
            for role in ("HOSPITAL", "BLOOD_BANK"):
                actor = engine.new_page()
                try:
                    login(actor, origin, profiles[role][0])
                    actor.reload()
                    actor.wait_for_url(re.compile(r"/app(?:/|$)"))
                finally:
                    actor.close()
            record("P5-AUTH-03", "Approved hospital and blood bank sign in using separate browser contexts")
            admin_page = engine.new_page(viewport={"width": 1280, "height": 900})
            login(admin_page, origin, admin)
            admin_page.goto(origin + "/app/models")
            admin_page.get_by_role("tab", name="Experimental Intelligence").click()
            admin_page.get_by_text("Fixture service available. Model activation is disabled.").wait_for()
            admin_page.get_by_text("Fixture demand estimate").first.wait_for()
            admin_page.get_by_role("button", name="Inventory and expiry").click()
            admin_page.get_by_text("First-expiring stock for review").first.wait_for()
            admin_page.get_by_role("button", name="Donor recommendations").click()
            admin_page.get_by_text("Simulated donor candidates").first.wait_for()
            admin_page.set_viewport_size({"width": 390, "height": 844})
            if not admin_page.get_by_role("button", name="Donor recommendations").is_visible():
                raise RuntimeError("Intelligence view selector not visible on mobile")
            admin_page.context.set_offline(True)
            admin_page.get_by_role("button", name="Demand and shortage").click()
            admin_page.get_by_role("alert").wait_for()
            if admin_page.get_by_text("Simulated donor candidates").count():
                raise RuntimeError("Stale donor results survived failed request")
            admin_page.context.set_offline(False)
            admin_page.get_by_role("button", name="Retry").click()
            admin_page.get_by_text("Fixture demand estimate").first.wait_for()
            record("P5-AI-01", "Browser-connected synthetic AI views, mobile selector, offline clearing and retry")
        finally:
            engine.close()


def resume_evidence(workspace):
    path = workspace.resolve()
    if path.parent != (ROOT / "target").resolve() or not re.fullmatch(r"phase-g-pg-[0-9a-f]{32}", path.name):
        raise RuntimeError("Resume evidence must be an existing staged workspace under target")
    evidence = json.loads((path / "priority5-isolation.json").read_bytes())
    target = evidence.get("database", "")
    baseline = evidence.get("before_sha256", "")
    if (not re.fullmatch(r"raktsetu_p5_[0-9a-f]{32}", target)
            or not re.fullmatch(r"[0-9a-f]{64}", baseline)
            or baseline != evidence.get("after_sha256") or evidence.get("source") != p4.SOURCE
            or evidence.get("service_listener_ports") != []):
        raise RuntimeError("Resume isolation or source baseline evidence is invalid")
    config = (path / "src/test/resources/application-pgtest.properties").read_text(encoding="utf-8-sig")
    if f"spring.datasource.url=jdbc:postgresql://127.0.0.1:5435/{target}" not in config.splitlines():
        raise RuntimeError("Resume target does not match the regression build")
    suites = p4.phase_g.report_paths(path)
    if set(suites) != set((*p4.phase_g.SUITES, p4.LIVE_TEST)):
        raise RuntimeError("Missing exact accepted PostgreSQL and live test reports")
    counts = [p4.phase_g.report_counts(report) for report in suites.values()]
    if sum(row[0] for row in counts) != 54 or any(row[0] == 0 or any(row[1:]) for row in counts):
        raise RuntimeError("Resume requires 54 successful PostgreSQL/live tests")
    events = [json.loads(line) for line in (path / "priority5-browser-results.jsonl").read_text().splitlines()]
    if [(row["case"], row["result"]) for row in events] != [
            ("P5-VERIFY-01", "passed"), ("P5-RELEASE-01", "passed")]:
        raise RuntimeError("Run did not stop at the supported pre-assistance checkpoint")
    return target, baseline


def verify_resume_fixtures(target, admin):
    # The previous run did not persist cleartext credentials or key material.
    # Validate completed state and reject a clone with any assistance writes
    # for the old test cohort before generating fresh identities and keys.
    result = p4.sql(target, "postgres", admin, """
        BEGIN READ ONLY;
        WITH cohort AS (
            SELECT id, role FROM public.users WHERE email ~ '^priority5-[0-9a-f]{16}@example[.]invalid$'
        ), hospitals AS (
            SELECT h.id FROM public.hospital_profiles h JOIN cohort c ON c.id=h.user_id
            WHERE c.role='HOSPITAL' AND h.verified
        ), releases AS (
            SELECT r.release_id, r.released_units FROM public.blood_request_releases r
            JOIN cohort c ON c.id=r.released_by_user_id AND c.role='BLOOD_BANK'
            JOIN public.blood_bank_request_assignments a ON a.assignment_id=r.assignment_id
            JOIN public.blood_requests b ON b.id=a.blood_request_id
            JOIN hospitals h ON h.id=b.hospital_profile_id
            WHERE a.status='FULFILLED' AND b.status='FULFILLED'
        )
        SELECT (SELECT count(*) FROM cohort),
               (SELECT count(*) FROM cohort WHERE role='ADMIN'),
               (SELECT count(*) FROM hospitals),
               (SELECT count(*) FROM public.blood_bank_profiles b JOIN cohort c ON c.id=b.user_id
                WHERE c.role='BLOOD_BANK' AND b.verified),
               (SELECT count(*) FROM releases),
               (SELECT count(*) FROM releases r
                JOIN public.blood_request_release_lines l ON l.release_id=r.release_id
                JOIN public.blood_bank_inventory i ON i.id=l.inventory_id
                WHERE r.released_units=2 AND l.released_units=2 AND i.available_units=3),
               (SELECT count(*) FROM public.public_blood_assistance_participation p
                JOIN hospitals h ON h.id=p.hospital_id),
               (SELECT count(*) FROM public.public_blood_assistance_requests a
                JOIN hospitals h ON h.id=a.hospital_id);
        ROLLBACK;
    """)
    if result != ["3|1|1|1|1|1|0|0"]:
        raise RuntimeError("Existing clone fixture state differs from the verified pre-assistance stop; resume refused")
    print("Verified existing release, remaining stock and no earlier assistance writes.", flush=True)

def consolidate_evidence():
    first = ROOT / "target/phase-g-pg-3a0d94698fd946289a2fca267d15989f"
    resumed = ROOT / "target/phase-g-pg-68f6fd55a9de442a96e69c5f61edd97d"
    target, fingerprint = resume_evidence(first)
    continued = json.loads((resumed / "priority5-isolation.json").read_bytes())
    if (continued["database"] != target or continued["source"] != p4.SOURCE
            or continued["before_sha256"] != fingerprint or continued["after_sha256"] != fingerprint
            or continued["service_listener_ports"] != []):
        raise RuntimeError("Accepted continuation isolation evidence did not match")
    cases = [json.loads(line) for directory in (first, resumed)
             for line in (directory / "priority5-browser-results.jsonl").read_text().splitlines()]
    expected = {"P5-VERIFY-01", "P5-RELEASE-01", "P5-ASSIST-01", "P5-AUTH-01", "P5-AUTH-02",
                "P5-DONOR-01", "P5-AUTH-03", "P5-AI-01"}
    if len(cases) != 8 or {row["case"] for row in cases if row["result"] == "passed"} != expected:
        raise RuntimeError("Eight accepted case receipts did not reconcile")
    public = json.loads((ROOT / "target/priority5-public-browser-results.json").read_bytes())
    if (len(public) != 5 or {row["case"] for row in public if row["result"] == "passed"}
            != {f"P5-UI-{number:02d}" for number in range(1, 6)}):
        raise RuntimeError("Public browser evidence is incomplete")
    print("Reconciled 54 previous test results, eight scoped E2E cases, and five public browser cases.", flush=True)
    return {"previous_postgresql_live": 54, "previous_e2e": cases, "public_browser": public,
            "previous_source_fingerprint": fingerprint}


def offline_regression(workspace):
    """Run credential-free suites and save counts only from their output."""
    env = p4.clean_env()
    frontend = p4.FRONTEND
    training = ROOT / "target/priority4-training-deps"
    if not (training / "sklearn").is_dir():
        raise RuntimeError("The isolated Python training dependency directory is missing")
    runs = [
        ("runner", [sys.executable, "-B", str(ROOT / "scripts/priority5-rehearsal-test.py")],
         ROOT, env, r"Ran (\d+) tests? in ", 180),
        ("python", [str(p4.PYTHON / ".venv/Scripts/python.exe"), "-B", "-m", "pytest",
                    "-p", "no:cacheprovider", "-o", "addopts=", "-q"], p4.PYTHON,
         {**env, "PYTHONPATH": str(training), "OPENBLAS_NUM_THREADS": "1"}, r"(\d+) passed", 240),
        ("frontend", ["node", "--experimental-strip-types", "--test", "tests/*.test.ts"],
         frontend, env, r"(?m)^ℹ pass (\d+)", 240),
        ("typescript", ["node", str(frontend / "node_modules/typescript/bin/tsc"), "--noEmit", "--incremental", "false"],
         frontend, env, None, 180),
        ("java_h2", [str(p4.phase_g.maven_path()), "-B", "-o", "-Dspring.profiles.active=test",
                     "-Dtest=*,!PostgreSql*,!*IT", "test"],
         workspace, env, r"Tests run: (\d+), Failures: 0, Errors: 0, Skipped: 0(?=\s*$)", 480),
    ]
    summary = {}
    for name, command, cwd, child, pattern, timeout in runs:
        print(f"Running credential-free {name} regression.", flush=True)
        result = subprocess.run(command, cwd=cwd, env=child, capture_output=True, timeout=timeout)
        output = (result.stdout + b"\n" + result.stderr).decode("utf-8", errors="replace")
        counts = re.findall(pattern, output, re.M) if pattern else []
        passed = 0 if pattern and not counts else (int(counts[-1]) if pattern else None)
        complete = (result.returncode == 0 and (passed is None or passed > 0)
                    and not re.search(r"(?m)(?:^ℹ skipped [1-9]|\b[1-9]\d* skipped\b)", output))
        summary[name] = {"exit_code": result.returncode, "passed": passed, "complete": complete}
        (workspace / "priority5-offline-results.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
        print(f"{name}: exit={result.returncode}, passed={passed}, complete={complete}", flush=True)
    if not all(row["complete"] for row in summary.values()):
        raise RuntimeError("Credential-free regression failed; see priority5-offline-results.json")
    return summary


def offline_key():
    fingerprint = hashlib.sha256((CHECKPOINT / "manifest.json").read_bytes())
    fingerprint.update(inspect.getsource(offline_regression).encode())
    fingerprint.update((ROOT / "scripts/phase-g-rehearsal.py").read_bytes())
    for executable in (["node", "--version"], ["java", "-version"], [sys.executable, "--version"],
                       [str(p4.PYTHON / ".venv/Scripts/python.exe"), "--version"]):
        result = subprocess.run(executable, check=True, capture_output=True, timeout=10)
        fingerprint.update(result.stdout + result.stderr)
    return fingerprint.hexdigest()


def offline_cached(workspace):
    key = offline_key()
    cache = ROOT / "target/priority5-offline-receipt.json"
    if cache.is_file():
        try:
            prior = json.loads(cache.read_bytes())
        except (OSError, ValueError):
            prior = {}
        if (prior.get("inputs_sha256") == key and set(prior.get("results", {}))
                == {"runner", "python", "frontend", "typescript", "java_h2"}
                and all(row.get("complete") is True for row in prior["results"].values())):
            (workspace / "priority5-offline-results.json").write_text(
                json.dumps(prior["results"], indent=2), encoding="utf-8")
            print("Reused final offline regression evidence for identical source and tool versions.", flush=True)
            return
    results = offline_regression(workspace)
    temporary = cache.with_name(f"priority5-offline-{uuid.uuid4().hex}.tmp")
    temporary.write_text(json.dumps({"inputs_sha256": key, "results": results}, indent=2), encoding="utf-8")
    temporary.replace(cache)

def final_report(workspace, prior, stages):
    isolation_path = workspace / "priority5-isolation.json"
    isolation = json.loads(isolation_path.read_bytes()) if isolation_path.is_file() else None
    case_path = workspace / "priority5-browser-results.jsonl"
    cases = [json.loads(line) for line in case_path.read_text().splitlines()] if case_path.is_file() else []
    expected = {"P5-VERIFY-01", "P5-RELEASE-01", "P5-ASSIST-01", "P5-AUTH-01", "P5-AUTH-02",
                "P5-DONOR-01", "P5-AUTH-03", "P5-AI-01", "P5-ASSIST-02", "P5-DONOR-02",
                "P5-RELEASE-02", "P5-REWARD-01", "P5-REWARD-02", "P5-NOTIFY-01", "P5-ADMIN-01",
                "P5-LIFECYCLE-01", "P5-PERF-01", "P5-PERF-02", "P5-NOTIFY-02", "P5-A11Y-01", "P5-AI-02"}
    missing = sorted(expected - {row["case"] for row in cases if row["result"] == "passed"})
    suites = {}
    for name, report in p4.phase_g.report_paths(workspace).items():
        if name not in (*p4.phase_g.SUITES, p4.LIVE_TEST):
            continue
        counts = p4.phase_g.report_counts(report)
        suites[name] = dict(zip(("tests", "failures", "errors", "skipped"), counts))
    offline_path = workspace / "priority5-offline-results.json"
    offline = json.loads(offline_path.read_bytes()) if offline_path.is_file() else None
    result = {"previous_evidence": prior, "offline": offline, "stages": stages, "browser_and_api": cases,
              "missing_automated_cases": missing, "postgresql_and_live": suites, "isolation": isolation,
              "acceptance": "review_required",
              "unresolved": ["Authenticated accessibility beyond targeted checks",
                             "Agreed latency thresholds and representative query-plan review",
                             "Coverage reconciliation and severity review against the approved inventory"]}
    destination = workspace / "priority5-consolidated-report.json"
    destination.write_text(json.dumps(result, indent=2), encoding="utf-8")
    print(f"Sanitized evidence matrix: {destination}", flush=True)
    database_passed = (set(suites) == set((*p4.phase_g.SUITES, p4.LIVE_TEST))
                       and all(row["tests"] > 0 and not any(row[key] for key in ("failures", "errors", "skipped"))
                               for row in suites.values()))
    isolated = (isolation and isolation["before_sha256"] == isolation["after_sha256"]
                and isolation["service_listener_ports"] == [])
    return not missing and all(value == "passed" for value in stages.values()) and database_passed and isolated

def closure_evidence():
    path = ROOT / "target/phase-g-pg-eb6056d5ec3c4b3eb0bc8b022440b594"
    r = json.loads((path / "priority5-consolidated-report.json").read_bytes())
    if (r["missing_automated_cases"] or len(r["browser_and_api"]) != 21
            or not all(row["result"] == "passed" for row in r["browser_and_api"])
            or not all(value == "passed" for value in r["stages"].values())):
        raise RuntimeError("Consolidated case baseline did not pass")
    baseline = r["isolation"]
    if baseline["before_sha256"] != baseline["after_sha256"] or baseline["service_listener_ports"]:
        raise RuntimeError("Accepted consolidated run failed isolation")
    return baseline["before_sha256"]


def grade_closure_performance(workspace):
    limits = {"/health": 100, "/admin/dashboard": 150, "/admin/ai/intelligence/capabilities": 150}

    def evidence(name):
        try:
            data = json.loads((workspace / name).read_bytes())
            return data if isinstance(data, dict) else {}
        except (FileNotFoundError, ValueError):
            return {}

    def within(value, limit):
        return type(value) in (float, int) and math.isfinite(value) and 0 <= value <= limit

    latency = evidence("priority5-closure-performance.json")
    routes = {}
    for route, limit in limits.items():
        row = latency.get(route)
        row = row if isinstance(row, dict) else {}
        passed = (type(row.get("warm_samples")) is int and row["warm_samples"] == 30
                  and type(row.get("http_errors")) is int and row["http_errors"] == 0
                  and within(row.get("warm_p95_ms"), limit)
                  and within(row.get("fresh_connection_ms"), 500))
        routes[route] = {"passed": passed, "warm_p95_limit_ms": limit,
                         "fresh_connection_limit_ms": 500, "measured": row}
    plan = evidence("priority5-query-plan-summary.json")
    parts = [plan.get("Planning Time"), plan.get("Execution Time")]
    total = sum(parts) if all(within(value, 100) for value in parts) else None
    history = {"passed": within(total, 100), "limit_ms": 100, "planning_plus_execution_ms": total,
               "measured": plan}
    return {"approved": True, "passed": history["passed"] and all(row["passed"] for row in routes.values()),
            "routes": routes, "history": history}

CLOSURE_RETEST_CASES = {"P5-CLOSE-ASSIST", "P5-CLOSE-INBOX", "P5-CLOSE-ORG", "P5-CLOSE-GOV"}
CLOSURE_RETAINED_CASES = {"P5-CLOSE-REQUEST", "P5-CLOSE-STALE", "P5-CLOSE-A11Y", "P5-CLOSE-PERF", "P5-CLOSE-QUERY"}


def closure_retest_evidence(workspace, source_fingerprint, *, allow_retained=True):
    path = workspace.resolve()
    if path.parent != (ROOT / "target").resolve() or not re.fullmatch(r"phase-g-pg-[0-9a-f]{32}", path.name):
        raise RuntimeError("Closure retest evidence must be an existing staged workspace under target")
    receipt = json.loads((path / "priority5-closure-report.json").read_bytes())
    isolation = json.loads((path / "priority5-isolation.json").read_bytes())
    if (receipt["isolation"] != isolation or isolation["source"] != p4.SOURCE
            or isolation["before_sha256"] != source_fingerprint or isolation["after_sha256"] != source_fingerprint
            or isolation["service_listener_ports"] or not re.fullmatch(r"raktsetu_p5_[0-9a-f]{32}", isolation["database"])):
        raise RuntimeError("Previous closure isolation evidence failed")
    fresh = [json.loads(line) for line in (path / "priority5-browser-results.jsonl").read_text().splitlines()]
    retained_path = receipt.get("retained_closure_workspace")
    if retained_path:
        if not allow_retained:
            raise RuntimeError("Unexpected chained closure evidence")
        older = closure_retest_evidence(Path(retained_path), source_fingerprint, allow_retained=False)
        if older["database"] == isolation["database"]:
            raise RuntimeError("Retest evidence reused the previous clone")
        cases = older["cases"] + fresh
        expected = CLOSURE_RETAINED_CASES | {"P5-CLOSE-INBOX", "P5-CLOSE-ORG"}
        pending = {"P5-CLOSE-ASSIST", "P5-CLOSE-GOV"}
        errors = {row["case"] for row in receipt["stage_errors"]}
        grade = older["performance"]
    else:
        cases = fresh
        expected = CLOSURE_RETAINED_CASES
        pending = CLOSURE_RETEST_CASES
        errors = {row[0] for row in receipt["stage_errors"]}
        grade = grade_closure_performance(path)
    if (cases != receipt["cases"] or len(cases) != len(expected)
            or {row["case"] for row in cases if row["result"] == "passed"} != expected
            or set(receipt["missing"]) != pending or errors != pending):
        raise RuntimeError("Previous closure case matrix did not match the intended retest")
    config = (path / "src/test/resources/application-pgtest.properties").read_text(encoding="utf-8-sig")
    if f"spring.datasource.url=jdbc:postgresql://127.0.0.1:5435/{isolation['database']}" not in config.splitlines():
        raise RuntimeError("Previous closure clone binding could not be verified")
    if not grade["passed"] or grade != receipt["performance"]:
        raise RuntimeError("Previous performance samples failed independent grading")
    return {"workspace": str(path), "cases": cases, "performance": grade,
            "database": isolation["database"], "pending": pending}

def closure_receipt(workspace, isolation, retained=None):
    cases = workspace / "priority5-browser-results.jsonl"
    rows = [json.loads(line) for line in cases.read_text().splitlines()] if cases.is_file() else []
    required = {"P5-CLOSE-ASSIST", "P5-CLOSE-REQUEST", "P5-CLOSE-INBOX", "P5-CLOSE-STALE",
                "P5-CLOSE-ORG", "P5-CLOSE-GOV", "P5-CLOSE-A11Y", "P5-CLOSE-PERF", "P5-CLOSE-QUERY"}
    errors = workspace / "priority5-closure-errors.json"
    if retained:
        rows = retained["cases"] + rows
    passed = {row["case"] for row in rows if row["result"] == "passed"}
    receipt = {"cases": rows, "missing": sorted(required - passed),
               "case_matrix_complete": len(rows) == len(required) and passed == required,
               "stage_errors": json.loads(errors.read_bytes()) if errors.is_file() else [],
               "isolation": isolation, "performance": retained["performance"] if retained else grade_closure_performance(workspace),
               "retained_closure_workspace": retained["workspace"] if retained else None,
               "accepted_regression": "phase-g-pg-eb6056d5ec3c4b3eb0bc8b022440b594"}
    (workspace / "priority5-closure-report.json").write_text(json.dumps(receipt, indent=2), encoding="utf-8")
    return receipt


def run_closure(base, web, fixture, record, workspace, *, selected=None):
    spec = importlib.util.spec_from_file_location("closure", ROOT / "scripts/priority5-closure-browser.py")
    closure = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(closure)
    profiles = live_role_cases(base, fixture, record, setup_only=True)
    errors = closure.run(sys.modules[__name__], base, web, fixture, profiles, record, workspace,
                         selected=selected)
    (workspace / "priority5-closure-errors.json").write_text(json.dumps(errors, indent=2), encoding="utf-8")
    if errors:
        raise RuntimeError("Browser closure cases failed: " + ", ".join(row["case"] for row in errors))

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--toolcheck", action="store_true")
    parser.add_argument("--resume-workspace", type=Path, help="resume the verified pre-assistance stop without repeating completed cases")
    parser.add_argument("--extended", action="store_true", help="run remaining cases on a fresh guarded clone without replaying accepted suites")
    parser.add_argument("--offline", action="store_true", help="run the complete credential-free regression and stop")
    parser.add_argument("--consolidated", action="store_true", help="run final regression and extended cases with one credential sequence")
    parser.add_argument("--closure", action="store_true", help="run outstanding browser gates without replaying accepted regressions")
    parser.add_argument("--closure-retest-workspace", type=Path, help="retest only the verified missing closure cases on a fresh clone")
    args = parser.parse_args()
    if args.closure_retest_workspace:
        if args.closure:
            parser.error("Use --closure-retest-workspace on its own")
        args.closure = True
    if args.closure and (args.consolidated or args.resume_workspace or args.extended or args.offline or args.toolcheck):
        parser.error("--closure must be used on its own")
    if args.consolidated and (args.extended or args.resume_workspace or args.offline):
        parser.error("--consolidated must be used on its own")
    if args.extended and args.resume_workspace:
        parser.error("--extended requires a fresh clone")
    verify_checkpoint()
    if not args.offline:
        browser_tools()
    if args.toolcheck:
        return
    resume = args.resume_workspace is not None
    target, previous_baseline = (resume_evidence(args.resume_workspace) if resume else
                                 ("raktsetu_p5_" + uuid.uuid4().hex, None))
    retained = None
    if args.closure:
        previous_baseline = closure_evidence()
        if args.closure_retest_workspace:
            retained = closure_retest_evidence(args.closure_retest_workspace, previous_baseline)
            print(f"Verified {len(retained['cases'])} retained closure passes and the approved performance grade.", flush=True)
    p4.phase_g.TARGET = target
    workspace = p4.phase_g.stage_sources()
    print(f"Run workspace: {workspace}", flush=True)
    if args.closure:
        (ROOT / "target/priority5-latest-closure.json").write_text(
            json.dumps({"workspace": str(workspace), "database": target}, indent=2), encoding="utf-8")
    if args.consolidated:
        (ROOT / "target/priority5-latest-consolidated.json").write_text(
            json.dumps({"workspace": str(workspace), "database": target}, indent=2), encoding="utf-8")
    prior = consolidate_evidence() if args.consolidated or args.offline else {}
    stages = {}
    if args.consolidated or args.offline:
        # A successful cached credential-free run is reusable only for the identical input files.
        offline_cached(workspace)
        stages["credential_free"] = "passed"
        if args.offline:
            return
    if not sys.stdin.isatty():
        raise RuntimeError("Open an interactive console for hidden rehearsal prompts")
    with warnings.catch_warnings():
        warnings.simplefilter("error", getpass.GetPassWarning)
        admin = getpass.getpass("Rehearsal postgres password: ")
        migrator = getpass.getpass("Rehearsal migrator password: ")
        runtime = getpass.getpass("Rehearsal raktsetu application password: ")
    if not all((admin, migrator, runtime)):
        raise RuntimeError("All three rehearsal credentials are required")
    origins = []
    with ExitStack() as postgres:
        p4.ensure_postgres(postgres, workspace)
        p4.sql("postgres", "postgres", admin, p4.phase_g.IDENTITY)
        existing = p4.sql("postgres", "postgres", admin,
                          f"SELECT datname FROM pg_database WHERE datname IN ('{p4.SOURCE}','{target}')")
        expected = {p4.SOURCE, target} if resume else {p4.SOURCE}
        if set(existing) != expected:
            raise RuntimeError("Verified source is absent or a target collision exists")
        p4.catalog(p4.SOURCE, admin, workspace)
        for role, password in (("raktsetu_migrator", migrator), ("raktsetu", runtime)):
            if p4.sql(p4.SOURCE, role, password, p4.CONNECTION_PROBE) != [f"{p4.SOURCE}|{role}|127.0.0.1|5435"]:
                raise RuntimeError("Rehearsal role authentication or server identity failed")
        password = None
        before = p4.snapshot(p4.SOURCE, admin)
        if len(before) != len(p4.phase_g.TABLES) + 1 or not re.fullmatch(r"synthetic_marker\|[1-9][0-9]*", before[-1]):
            raise RuntimeError("Source synthetic baseline is unverified")
        if (resume or args.closure) and hashlib.sha256("\n".join(before).encode()).hexdigest() != previous_baseline:
            raise RuntimeError("Source fingerprint differs from the interrupted run")
        try:
            if not resume:
                p4.sql("postgres", "postgres", admin, p4.phase_g.IDENTITY,
                       f"CREATE DATABASE {target} WITH TEMPLATE {p4.SOURCE} OWNER postgres ALLOW_CONNECTIONS false")
                print(f"Created disposable clone {target}", flush=True)
                p4.sql("postgres", "postgres", admin, p4.phase_g.IDENTITY, f"""
                    BEGIN;
                    REVOKE ALL ON DATABASE {target} FROM PUBLIC;
                    GRANT CONNECT ON DATABASE {target} TO raktsetu,raktsetu_migrator;
                    ALTER DATABASE {target} ALLOW_CONNECTIONS true;
                    COMMIT;
                """)
            p4.catalog(target, admin, workspace)
            if resume:
                verify_resume_fixtures(target, admin)
            elif p4.snapshot(target, admin) != before:
                raise RuntimeError("Clone baseline differs from the verified source")
            p4.sql(target, "raktsetu_migrator", migrator,
                   "BEGIN READ ONLY; SET LOCAL ROLE raktsetu_schema_owner; SELECT 1; ROLLBACK")
            if p4.sql(target, "raktsetu", runtime, p4.CONNECTION_PROBE) != [f"{target}|raktsetu|127.0.0.1|5435"]:
                raise RuntimeError("Clone runtime connection mismatch")
            # Accepted schema is inherited; this run performs no migration.
            token = secrets.token_urlsafe(32)
            with ExitStack() as services:
                ai, base, web = start_stack(services, workspace, target, runtime, token, extended=args.extended or args.consolidated,
                                                   sanitized=args.consolidated or args.closure)
                origins.extend((ai, base, web))
                fixture = seed_admin(target, admin)
                if args.consolidated:
                    try:
                        p4.run_suites(workspace, runtime, token, ai)
                        stages["postgresql_live"] = "passed"
                    except (RuntimeError, OSError, subprocess.TimeoutExpired) as error:
                        stages["postgresql_live"] = f"failed: {type(error).__name__}"
                        print("PostgreSQL/live regression failed; continuing independent cases.", flush=True)
                elif not resume and not args.extended and not args.closure:
                    p4.run_suites(workspace, runtime, token, ai)
                else:
                    print("No regression replay in this batch; retain the accepted PostgreSQL/live evidence.", flush=True)
                evidence = workspace / "priority5-browser-results.jsonl"

                def record(case, description):
                    with evidence.open("a", encoding="utf-8") as log:
                        log.write(json.dumps({"case": case, "result": "passed", "description": description}) + "\n")
                    print(f"PASS {case}: {description}", flush=True)

                if args.closure:
                    try:
                        run_closure(base, web, fixture, record, workspace,
                                    selected=retained["pending"] if retained else None)
                    finally:
                        if retained is None:
                            database_performance(target, admin, workspace,
                                                 lambda _, detail: record("P5-CLOSE-QUERY", detail))
                elif args.consolidated:
                    for stage, extended in (("scoped_browser", False), ("extended_browser", True)):
                        try:
                            profiles = live_role_cases(base, fixture, record, extended=extended)
                            if extended:
                                extended_cases(base, web, fixture, profiles, record, workspace)
                                database_performance(target, admin, workspace, record)
                            else:
                                browser_cases(web, base, fixture, profiles, record)
                            stages[stage] = "passed"
                        except Exception as error:
                            stages[stage] = f"failed: {type(error).__name__}"
                            detail = str(error) if type(error) is RuntimeError else type(error).__name__
                            (workspace / f"{stage}-sanitized.json").write_text(
                                json.dumps({"error_type": type(error).__name__, "detail": detail}), encoding="utf-8")
                            print(f"{stage} failed; see sanitized stage result.", flush=True)
                else:
                    profiles = live_role_cases(base, fixture, record, resume=resume, extended=args.extended)
                    if args.extended:
                        extended_cases(base, web, fixture, profiles, record, workspace)
                    else:
                        browser_cases(web, base, fixture, profiles, record)
            p4.catalog(target, admin, workspace)
        finally:
            try:
                p4.catalog(p4.SOURCE, admin, workspace)
                after = p4.snapshot(p4.SOURCE, admin)
                if after != before:
                    raise RuntimeError("Source fingerprint changed during Priority 5")
                evidence = {
                    "database": target,
                    "source": p4.SOURCE,
                    "before_sha256": hashlib.sha256("\n".join(before).encode()).hexdigest(),
                    "after_sha256": hashlib.sha256("\n".join(after).encode()).hexdigest(),
                    "service_listener_ports": [],
                }
                for origin in origins:
                    port = int(origin.rsplit(":", 1)[1])
                    with socket.socket() as probe:
                        probe.settimeout(1)
                        if probe.connect_ex(("127.0.0.1", port)) == 0:
                            evidence["service_listener_ports"].append(port)
                (workspace / "priority5-isolation.json").write_text(json.dumps(evidence, indent=2), encoding="utf-8")
                if args.closure:
                    receipt = closure_receipt(workspace, evidence, retained)
                if evidence["service_listener_ports"]:
                    raise RuntimeError("An isolated service port still accepts connections")
                print("Source baseline preservation and shutdown verified.", flush=True)
            finally:
                admin = migrator = runtime = None
    if args.closure and (not receipt["case_matrix_complete"] or receipt["stage_errors"]
                         or not receipt["performance"]["passed"]):
        raise RuntimeError("Closure checks are incomplete or exceed the approved limits; see priority5-closure-report.json")
    if args.consolidated and not final_report(workspace, prior, stages):
        raise RuntimeError("One or more consolidated automated cases did not pass")
    if args.closure:
        final = {"acceptance": "isolated_accepted", "completion_percent": 100,
                 "closure": receipt, "application_checkpoint_sha256": CHECKSUM,
                 "limitations": ["Synthetic rehearsal fixtures only", "Trained model activation disabled",
                                 "No production or clinical readiness claim"]}
        (workspace / "priority5-final-acceptance.json").write_text(json.dumps(final, indent=2), encoding="utf-8")
        print("All mandatory Priority 5 isolated cases and approved performance limits passed.", flush=True)
    else:
        print("Recorded rehearsal results. Review the evidence matrix before acceptance.", flush=True)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("STOP: Operator interrupted this isolated rehearsal", file=sys.stderr)
        sys.exit(1)
    except Exception as error:
        # Browser exceptions can include private form values; record only safe types.
        message = str(error) if type(error) is RuntimeError else type(error).__name__
        print(f"STOP: {message}", file=sys.stderr)
        sys.exit(1)
