"""Exercise live APIs and Microsoft Edge against a newly created Fresh Mode database."""
from datetime import date, timedelta
import importlib.util
import json
import os
from pathlib import Path
import secrets
import subprocess
from urllib.error import HTTPError
from urllib.request import Request
from uuid import uuid4

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("fresh", ROOT / "backend/scripts/raktsetu-fresh.py")
fresh = importlib.util.module_from_spec(spec)
spec.loader.exec_module(fresh)


def api(base, method, path, status=200, payload=None, token=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    request = Request(base + "/api" + path, json.dumps(payload).encode() if payload is not None else None,
                      headers, method=method)
    try:
        with fresh.HTTP.open(request, timeout=10) as response:
            code, body = response.status, response.read()
    except HTTPError as error:
        code, body = error.code, error.read()
    assert code == status, (method, path, code, status)
    return json.loads(body) if body and code < 400 else None


def run(base, web, workspace, password):
    admin_email = "admin@fresh.example"
    login = lambda email: api(base, "POST", "/auth/login", payload={"email": email, "password": password})["accessToken"]
    admin = login(admin_email)
    accounts = {}

    def register(label, role, suffix, profile_path=None):
        email = f"{label}@fresh.example"
        api(base, "POST", "/auth/register", 201,
            {"name": label, "email": email, "phone": f"+9100000000{suffix}", "password": password, "role": role})
        token = login(email)
        accounts[label] = email
        if profile_path:
            field = "name" if role == "BLOOD_BANK" else "hospitalName"
            profile = api(base, "POST", f"/{profile_path}/me", 201, {
                field: label, "registrationNumber": "FRESH-" + suffix,
                "city": "Bhopal", "address": "Synthetic test address", "latitude": 23.25, "longitude": 77.41,
            }, token)
            api(base, "PUT", f"/admin/{profile_path}/{profile['id']}/verify", token=admin)
        return token

    owner = register("owner", "BLOOD_BANK", "11", "blood-banks")
    other = register("other", "BLOOD_BANK", "12", "blood-banks")
    hospital = register("hospital", "HOSPITAL", "13", "hospitals")
    donor = register("donor", "DONOR", "14")
    api(base, "PUT", "/hospitals/me/blood-assistance/participation", payload={"participating": True},
        token=hospital)
    assert api(base, "GET", "/public/blood-assistance/hospitals")
    api(base, "GET", "/hospitals/me/blood-assistance", token=hospital)
    analytics = "/blood-banks/me/analytics"
    api(base, "GET", analytics, 401)
    api(base, "GET", analytics, 403, token=hospital)
    api(base, "GET", analytics, 403, token=donor)
    assert api(base, "GET", analytics, token=owner)["availableUnits"] == 0
    assert api(base, "GET", analytics, token=owner)["collectedUnits"] == 0
    expiry = (date.today() + timedelta(days=6)).isoformat()
    for token, units in [(owner, 11), (other, 41)]:
        api(base, "POST", "/blood-banks/me/inventory", 201,
            {"bloodGroup": "O_NEGATIVE", "component": "RBC", "availableUnits": units, "expiryDate": expiry}, token)
    api(base, "POST", "/requests", 200, {"group": "O_NEGATIVE", "component": "RBC",
        "units": 3, "urgency": "URGENT", "hospital": "hospital", "city": "Bhopal"}, hospital)
    assignment = api(base, "GET", "/blood-banks/me/requests", token=owner)[0]["assignmentId"]
    api(base, "PUT", f"/blood-banks/me/requests/{assignment}/decision", payload={"decision": "ACCEPTED"}, token=owner)
    api(base, "POST", f"/blood-banks/me/requests/{assignment}/release", token=owner)
    intake = {"id": str(uuid4()), "collectedOn": date.today().isoformat(), "units": 2}
    api(base, "POST", analytics + "/donation-intake", 204, intake, owner)
    api(base, "POST", analytics + "/donation-intake", 204, intake, owner)
    api(base, "POST", analytics + "/donation-intake", 409, intake, other)
    report = api(base, "GET", analytics, token=owner)
    actual = [report[k] for k in ("availableUnits", "expiringUnits", "assignments", "releasedUnits", "collectedUnits")]
    assert actual == [8, 8, 1, 3, 2], actual
    assert report["forecastStatus"] == "NO_VALIDATED_MODEL"
    assert report["daily"][-1]["requestedUnits"] == 3
    assert api(base, "GET", analytics, token=other)["collectedUnits"] == 0
    assert api(base, "GET", analytics, token=other)["releasedUnits"] == 0
    assert api(base, "GET", "/admin/ai/intelligence/capabilities", token=admin)["synthetic"] is True
    for operation in ("shortage/assess", "inventory/assess", "donors/recommend"):
        result = api(base, "POST", "/admin/ai/intelligence/" + operation, token=admin)
        assert result["synthetic"] is True and result["productionReady"] is False
    print("PostgreSQL API checks passed, including authorization, scoped stock, assignment, release, and idempotent donation intake.",
          flush=True)

    edge = Path(os.environ["ProgramFiles(x86)"]) / "Microsoft/Edge/Application/msedge.exe"
    with fresh.contextlib.ExitStack() as stack:
        debug_port = fresh.port()
        browser = fresh.start(stack, workspace, "edge", [edge, "--headless=new", "--no-first-run",
                              "--disable-background-networking", "--no-default-browser-check",
                              f"--remote-debugging-port={debug_port}", f"--user-data-dir={workspace / 'edge-profile'}",
                              "about:blank"], ROOT, fresh.local_env())
        address = f"http://127.0.0.1:{debug_port}"
        fresh.wait_for(browser, lambda: fresh.http_ok(address + "/json/list"), "Edge DevTools did not start.")
        subprocess.run(["node", ROOT / "testing/fresh-feature-browser.mjs"],
                       input=json.dumps({"address": address, "web": web, "base": base, "password": password,
                                         "accounts": accounts | {"admin": admin_email}}), text=True,
                       check=True, timeout=180)


if __name__ == "__main__":
    password = secrets.token_urlsafe(24)
    with fresh.fresh_stack(password) as (base, web, workspace):
        run(base, web, workspace, password)
