"""Browser-only acceptance seams left open by the consolidated Priority 5 run."""
import http.client
import json
import re
import time
import traceback
from statistics import median, quantiles
from urllib.parse import parse_qsl, urlencode, urlsplit


def select_public_hospital(page, hospital_id):
    """Locate the named control independently of its rendered option text."""
    picker = page.get_by_role("combobox", name="Hospital", exact=True)
    selected = picker.select_option(value=hospital_id)
    if selected != [hospital_id] or picker.input_value() != hospital_id:
        raise AssertionError("Hospital control did not select the eligible fixture")


def coverage_submission(city_key, source):
    return {"weekStart": "2024-01-01", "coverageScope": "CITY", "cityKey": city_key.upper(),
            "coverageStatus": "UNKNOWN", "coverageBasis": "NOT_ASSESSED",
            "expectedCurrentSequence": 0, "aggregationSourceVersion": source}

def run(p5, base, web, admin, profiles, record, workspace, *, selected=None):
    api = p5.api
    hospital_account, ht, _ = profiles["HOSPITAL"]
    bank_account, bt, _ = profiles["BLOOD_BANK"]
    at = p5.auth_token(base, admin)
    hospital = api(base, "GET", "/hospitals/me", 200, token=ht)
    failed = []
    observed = {}
    with p5.playwright()() as driver:
        browser = driver.chromium.launch(channel="msedge", headless=True)

        def case(name, description, check):
            if selected is not None and name not in selected:
                return
            observed.clear()
            try:
                check()
                record(name, description)
            except Exception as error:
                frames = [frame for frame in traceback.extract_tb(error.__traceback__)
                          if frame.filename.endswith(("priority5-closure-browser.py", "priority5-rehearsal.py"))]
                location = [{"function": frame.name, "line": frame.lineno} for frame in frames]
                status = re.search(r"got ([1-5][0-9]{2})$", str(error)) if type(error) is RuntimeError else None
                failed.append({"case": name, "error": type(error).__name__, "location": location,
                               "operation": dict(observed),
                               "actual_http_status": int(status.group(1)) if status else None})
                print(f"FAIL {name}: {type(error).__name__}; source line(s) {[item['line'] for item in location]}", flush=True)

        def public_assistance():
            queue = "/hospitals/me/blood-assistance"
            state = api(base, "PUT", queue + "/participation", 200, {"participating": True}, ht)
            assert state == {"participating": True}, "Hospital fixture did not opt into public assistance"
            public = browser.new_page(viewport={"width": 390, "height": 844})
            review = browser.new_page()
            try:
                public.goto(web + "/blood-assistance")
                search = public.get_by_label("Find a participating hospital")
                search.fill(hospital["city"])
                observed.update(operation="search public hospital directory", route="/public/blood-assistance/hospitals",
                                expected_http_status=200, expected_fixture_matches=1)
                with public.expect_response(lambda response: response.url.startswith(
                        base + "/api/public/blood-assistance/hospitals?")
                        and response.request.method == "GET"
                        and dict(parse_qsl(urlsplit(response.url).query)).get("search") == hospital["city"]) as event:
                    public.get_by_role("button", name="Search", exact=True).click()
                observed["actual_http_status"] = event.value.status
                assert event.value.status == 200
                rows = event.value.json()
                observed["actual_fixture_matches"] = sum(row["id"] == hospital["id"] for row in rows)
                assert observed["actual_fixture_matches"] == 1
                observed.update(operation="select hospital combobox", expected_control_count=1,
                                control_count=public.get_by_role("combobox", name="Hospital", exact=True).count())
                select_public_hospital(public, hospital["id"])
                observed.update(operation="submit public assistance", expected_http_status=201, actual_http_status=None)
                public.get_by_label("Representative name").fill("Synthetic closure representative")
                public.get_by_label("Callback number").fill("+12025550124")
                with public.expect_response(lambda request: request.url == base + "/api/public/blood-assistance/requests"
                                            and request.request.method == "POST") as event:
                    public.get_by_role("button", name="Submit for verification").click()
                observed["actual_http_status"] = event.value.status
                assert event.value.status == 201
                credential = public.get_by_label("Tracking credential").input_value()
                assert re.fullmatch(r"[A-Za-z0-9_-]{43}", credential)
                pending = api(base, "GET", queue + "?state=PENDING_VERIFICATION", 200, token=ht)
                assert pending["totalElements"] == 1
                item = pending["content"][0]["id"]
                p5.login(review, web, hospital_account)
                review.goto(web + "/app/blood-assistance")
                observed.update(operation="open hospital review for fixture", expected_cards=1,
                                actual_cards=review.locator("article").filter(has_text=item).count())
                review.locator("article").filter(has_text=item).get_by_role("button", name="Review details").click()
                review.get_by_role("button", name="Reject", exact=True).click()
                review.get_by_label("Rejection reason").fill("Synthetic closure rejection")
                with review.expect_response(lambda response: response.url == base + "/api" + queue + "/" + item + "/reject"
                                            and response.request.method == "POST") as event:
                    review.get_by_role("button", name="Confirm rejection").click()
                observed.update(operation="reject assistance in hospital browser", expected_http_status=200,
                                actual_http_status=event.value.status)
                assert event.value.status == 200
                public.goto(web + "/blood-assistance/track")
                public.get_by_label("Tracking credential").fill(credential)
                with public.expect_response(lambda response: response.url == base + "/api/public/blood-assistance/tracking"
                                            and response.request.method == "POST") as event:
                    public.get_by_role("button", name="Check status").click()
                observed.update(operation="track rejected request", expected_state="REJECTED",
                                expected_http_status=200, actual_http_status=event.value.status)
                assert event.value.status == 200 and event.value.json() == {"state": "REJECTED"}
                public.get_by_role("status").wait_for()
            finally:
                public.close()
                review.close()

        def create_cancel():
            page = browser.new_page(viewport={"width": 390, "height": 844})
            try:
                p5.login(page, web, hospital_account)
                page.goto(web + "/app/new")
                page.get_by_text("Verified hospital profile loaded.").wait_for()
                assert page.evaluate("document.documentElement.scrollWidth <= window.innerWidth + 1")
                for _ in range(3):
                    page.get_by_role("button", name="Continue", exact=True).click()
                with page.expect_response(lambda response: response.url == base + "/api/requests"
                                          and response.request.method == "POST") as event:
                    page.get_by_role("button", name="Create request", exact=True).click()
                assert event.value.status == 200
                code = event.value.json()["id"]
                page.goto(web + "/app/active")
                row = page.locator("li").filter(has_text=code)
                row.get_by_role("button", name="Cancel request", exact=True).click()
                with page.expect_response(lambda response: response.url == base + "/api/requests/" + code + "/cancel"
                                          and response.request.method == "PATCH") as event:
                    page.get_by_role("dialog").get_by_role("button", name="Cancel request", exact=True).click()
                assert event.value.status == 200
                saved = api(base, "GET", "/requests", 200, token=ht)
                assert any(row["requestCode"] == code and row["status"] == "CANCELLED" for row in saved)
            finally:
                page.close()

        def notifications():
            page = browser.new_page()
            try:
                p5.login(page, web, bank_account)
                path = "/users/me/account-deletion"
                pending = api(base, "POST", path, 200,
                              {"password": bank_account["password"], "acknowledged": True}, bt)
                assert pending["state"] == "PENDING_REVIEW"
                cancelled = api(base, "POST", path + "/cancel", 200,
                                {"expectedRevision": pending["revision"]}, bt)
                assert cancelled["state"] == "CANCELLED"
                unread = api(base, "GET", "/notifications/unread-count", 200, token=bt)
                rows = api(base, "GET", "/notifications", 200, token=bt)
                assert any(not item["read"] and item["type"] == "ACCOUNT_LIFECYCLE_EVENT" for item in rows), (
                    "Lifecycle fixture did not produce an unread bank notification")
                page.goto(web + "/app/notifications")
                with page.expect_response(lambda response: response.url == base + "/api/notifications/read-all"
                                          and response.request.method == "POST") as event:
                    page.get_by_role("button", name=re.compile("Mark all read", re.I)).click()
                assert event.value.status == 200
                page.reload()
                actual = api(base, "GET", "/notifications", 200, token=bt)
                assert actual and all(item["read"] for item in actual) and unread["unreadCount"] > 0
                assert api(base, "GET", "/notifications/unread-count", 200, token=bt)["unreadCount"] == 0
                other = api(base, "GET", "/notifications", 200, token=ht)
                assert not ({item["id"] for item in actual} & {item["id"] for item in other})
            finally:
                page.close()

        def stale_review():
            donor = p5.identity()
            name = "Synthetic Priority 5 stale review"
            api(base, "POST", "/auth/register", 201, {**donor, "name": name, "role": "DONOR"})
            dt = p5.auth_token(base, donor)
            body = {"city": hospital["city"], "latitude": -88.0, "longitude": 0.0,
                    "address": "Synthetic initial address", "bloodGroup": "O_NEGATIVE",
                    "dateOfBirth": "1990-01-01", "availability": "UNAVAILABLE"}
            profile = api(base, "POST", "/donors/me", 201, body, dt)
            page = browser.new_page()
            try:
                p5.login(page, web, admin)
                page.goto(web + "/app/verify")
                page.get_by_label("Profile type").select_option("DONOR")
                page.get_by_label("Search name, email or city").fill(donor["email"])
                page.get_by_role("button", name="Search", exact=True).click()
                target = page.locator("article").filter(has_text=donor["email"])
                target.get_by_role("button", name="Approve", exact=True).wait_for()
                api(base, "PUT", "/donors/me", 200, {**body, "address": "Synthetic corrected address"}, dt)
                url = base + f"/api/admin/donors/{profile['id']}/verify?"
                with page.expect_response(lambda response: response.url.startswith(url)
                                          and response.request.method == "PUT") as event:
                    target.get_by_role("button", name="Approve", exact=True).click()
                assert event.value.status == 409
                page.get_by_role("alert").wait_for()
                assert api(base, "GET", "/donors/me", 200, token=dt)["verificationStatus"] == "PENDING"
                request = api(base, "POST", "/requests", 200,
                              {"group": "O_NEGATIVE", "component": "RBC", "units": 1, "urgency": "ROUTINE",
                               "hospital": hospital["hospitalName"], "city": hospital["city"]}, ht)["id"]
                matches = api(base, "GET", f"/requests/{request}/donor-matches", 200, token=ht)
                assert all(row["donorProfileId"] != profile["id"] for row in matches)
                api(base, "PATCH", f"/requests/{request}/cancel", 200, token=ht)
            finally:
                page.close()

        def lifecycle():
            org = p5.identity()
            api(base, "POST", "/auth/register", 201, {**org, "name": "Synthetic closure organization", "role": "HOSPITAL"})
            ot = p5.auth_token(base, org)
            context = browser.new_context()
            page = context.new_page()
            reviewer = browser.new_page()
            try:
                p5.login(page, web, org)
                peer = context.new_page()
                peer.goto(web + "/app/settings")
                page.goto(web + "/app/settings")
                page.get_by_role("button", name="Request account deactivation").click()
                page.get_by_label("Current password").fill(org["password"])
                page.get_by_role("checkbox", name=re.compile("I understand")).check()
                with page.expect_response(lambda response: response.url == base + "/api/users/me/account-deletion"
                                          and response.request.method == "POST") as event:
                    page.get_by_role("button", name="Confirm request").click()
                assert event.value.status == 200
                pending = event.value.json()
                assert pending["state"] == "PENDING_REVIEW"
                p5.login(reviewer, web, admin)
                reviewer.goto(web + "/app/account-deletion")
                target = reviewer.locator("article").filter(has_text=pending["id"])
                target.get_by_role("button", name="Approve", exact=True).click()
                with reviewer.expect_response(lambda response: response.url.endswith("/" + pending["id"] + "/approve")
                                               and response.request.method == "POST") as event:
                    reviewer.get_by_role("button", name="Confirm decision").click()
                assert event.value.status == 200 and event.value.json()["state"] == "RECOVERY_PERIOD"
                api(base, "GET", "/users/me/account-deletion", 401, token=ot)
                for tab in (page, peer):
                    tab.reload()
                    tab.wait_for_url("**/login**")
                page.goto(web + "/recover-account")
                for label in ("Check recovery availability", "Confirm recovery"):
                    page.get_by_label("Email", exact=True).fill(org["email"])
                    page.get_by_label("Current password", exact=True).fill(org["password"])
                    page.get_by_role("button", name=label).click()
                    phrase = "Recovery is available" if label.startswith("Check") else "Account recovered"
                    page.get_by_role("status").filter(has_text=phrase).wait_for()
                api(base, "GET", "/users/me/account-deletion", 401, token=ot)
                p5.login(page, web, org)
            finally:
                context.close()
                reviewer.close()
        def governance():
            page = browser.new_page()
            try:
                p5.login(page, web, admin)
                for path, heading in (("/app/requests", "Platform blood requests"), ("/app/models", "AI administration")):
                    page.goto(web + path)
                    page.get_by_role("heading", name=heading, exact=True).wait_for()
                for tab in ("Model Metrics", "Prediction Logs", "Training Runs"):
                    page.get_by_role("tab", name=tab).click()
                    assert page.get_by_role("tab", name=tab).get_attribute("aria-selected") == "true"
                seen = set()
                key = p5.secrets.token_hex(8)
                for source in ("BLOOD_REQUESTS_V1", "DEMAND_SNAPSHOTS_V1"):
                    endpoint = "/admin/ai/blood-demand/coverage-assessments"
                    submission = coverage_submission(key, source)
                    observed.update(operation="create coverage assessment", route=endpoint, source=source,
                                    expected_http_status=201, city_key_normalized=submission["cityKey"] == submission["cityKey"].upper())
                    created = api(base, "POST", endpoint, 201, submission, at)
                    query = "?" + urlencode({field: submission[field] for field in
                                              ("weekStart", "coverageScope", "cityKey", "aggregationSourceVersion")})
                    observed.update(operation="read current assessment", route=endpoint + "/current",
                                    expected_http_status=200)
                    value = api(base, "GET", endpoint + "/current" + query, 200, token=at)
                    assert value["aggregationSourceVersion"] == source and value["assessmentId"] == created["assessmentId"]
                    observed.update(operation="deny hospital coverage lookup", expected_http_status=403)
                    api(base, "GET", endpoint + "/current" + query, 403, token=ht)
                    seen.add(value["assessmentId"])
                assert len(seen) == 2
                dashboard = api(base, "GET", "/admin/dashboard", 200, token=at)
                assert isinstance(dashboard, dict) and dashboard
                for route in ("/admin/requests", "/admin/audit-logs"):
                    observed.update(operation="verify admin pagination", route=route, expected_http_status=200)
                    first = api(base, "GET", route + "?page=0&size=1", 200, token=at)
                    later = api(base, "GET", route + "?page=1&size=1", 200, token=at)
                    assert first["totalElements"] == later["totalElements"] and len(first["content"]) <= 1
                    assert first["content"] != later["content"] if first["totalElements"] > 1 else not later["content"]
                    api(base, "GET", route, 403, token=ht)
            finally:
                page.close()

        def authenticated_layout():
            for actor, path, heading in (
                    (hospital_account, "/app/new", "Create blood request"),
                    (bank_account, "/app/notifications", "Alerts"),
                    (admin, "/app/verify", "Verification management")):
                for width in (390, 1280):
                    page = browser.new_page(viewport={"width": width, "height": 844})
                    try:
                        p5.login(page, web, actor)
                        page.goto(web + path)
                        title = page.get_by_role("heading", name=heading, exact=True)
                        title.wait_for()
                        contrast = title.evaluate("""element => {
                            const c = document.createElement('canvas');
                            c.width = c.height = 1;
                            const ctx = c.getContext('2d', {willReadFrequently: true});
                            const color = v => {
                                ctx.clearRect(0, 0, 1, 1);
                                ctx.fillStyle = v;
                                ctx.fillRect(0, 0, 1, 1);
                                return [...ctx.getImageData(0, 0, 1, 1).data];
                            };
                            const layers = [];
                            for (let e = element; e; e = e.parentElement)
                                layers.push(color(getComputedStyle(e).backgroundColor));
                            const mix = (base, top) => base.map((v, i) => v*(1-top[3]/255)+top[i]*top[3]/255);
                            const bg = layers.reverse().reduce(mix, [255,255,255]);
                            const fg = mix(bg, color(getComputedStyle(element).color));
                            const luminance = rgb => rgb.reduce((sum, x, i) => {
                                const v = x/255;
                                return sum + (v <= .04045 ? v/12.92 : ((v+.055)/1.055)**2.4)
                                    * [.2126,.7152,.0722][i];
                            }, 0);
                            return (Math.max(luminance(fg), luminance(bg))+.05)/
                                   (Math.min(luminance(fg), luminance(bg))+.05);
                        }""")
                        assert contrast >= 4.5, f"Heading contrast below sampled threshold on {path}"
                        assert page.evaluate("document.documentElement.scrollWidth <= window.innerWidth + 1")
                        page.keyboard.press("Tab")
                        assert page.evaluate("""() => {
                            const a = document.activeElement, r = a.getBoundingClientRect();
                            return a !== document.body && r.width > 0 && r.height > 0 &&
                              r.bottom > 0 && r.top < innerHeight && r.left < innerWidth && r.right > 0;
                        }"""), f"Visible first keyboard focus missing on {path} at {width}px"
                    finally:
                        page.close()
        try:
            case("P5-CLOSE-ASSIST", "Public browser intake, hospital browser rejection and public tracking", public_assistance)
            case("P5-CLOSE-REQUEST", "Hospital browser creation and cancellation persisted in API history", create_cancel)
            case("P5-CLOSE-INBOX", "Bank browser reads notifications; state persists and hospital inbox remains isolated", notifications)
            case("P5-CLOSE-STALE", "Browser rejects stale donor approval and unverified donor is excluded from matching", stale_review)
            case("P5-CLOSE-ORG", "Organization submission, admin approval, multi-tab revocation and browser recovery", lifecycle)
            case("P5-CLOSE-GOV", "Admin browser governance, pagination, role denial and source-version projections", governance)
            case("P5-CLOSE-A11Y", "Authenticated hospital, bank and admin mobile/desktop reflow, focus and heading contrast", authenticated_layout)
        finally:
            browser.close()
    if selected is not None and "P5-CLOSE-PERF" not in selected:
        return failed
    latency = {}
    for route in ("/health", "/admin/dashboard", "/admin/ai/intelligence/capabilities"):
        connection = http.client.HTTPConnection("127.0.0.1", int(base.rsplit(":", 1)[1]), timeout=5)
        try:
            samples = []
            for _ in range(31):
                started = time.perf_counter()
                connection.request("GET", "/api" + route, headers={"Authorization": "Bearer " + at})
                response = connection.getresponse()
                response.read()
                assert response.status == 200, f"{route}: HTTP {response.status}"
                samples.append((time.perf_counter() - started) * 1000)
            warm = samples[1:]
            latency[route] = {"fresh_connection_ms": round(samples[0], 2), "warm_samples": len(warm),
                              "warm_p50_ms": round(median(warm), 2),
                              "warm_p95_ms": round(quantiles(warm, n=20, method="inclusive")[18], 2),
                              "http_errors": 0}
        except (OSError, AssertionError, http.client.HTTPException) as error:
            failed.append(("P5-CLOSE-PERF", type(error).__name__))
        finally:
            connection.close()
    (workspace / "priority5-closure-performance.json").write_text(json.dumps(latency, indent=2), encoding="utf-8")
    if len(latency) == 3:
        record("P5-CLOSE-PERF", "Fresh connection and warm localhost samples captured for later grading")
    return failed
