"""Reproduce the saved public intake selector failure against the accepted build."""
from contextlib import ExitStack
from pathlib import Path
from urllib.parse import parse_qsl, urlsplit
import importlib.util
import json

ROOT = Path(__file__).resolve().parents[1]


def load(name):
    spec = importlib.util.spec_from_file_location(name, ROOT / "scripts" / (name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def main():
    p5 = load("priority5-rehearsal")
    closure = load("priority5-closure-browser")
    frontend = p5.p4.FRONTEND
    workspace = ROOT / "target/phase-g-pg-4a62b205c4194749b879e979729c5647"
    build = workspace / "frontend-dist"
    port = p5.p4.free_port()
    origin = f"http://127.0.0.1:{port}"
    fixture = {"id": "00000000-0000-4000-8000-000000000001",
               "city": "Synthetic Closure City", "name": "Synthetic Closure Hospital"}
    with ExitStack() as stack, p5.playwright()() as driver:
        command = ["node", str(frontend / "node_modules/vite/bin/vite.js"), "preview",
                   "--configLoader", "runner", "--host", "127.0.0.1", "--port", str(port),
                   "--strictPort", "--outDir", str(build)]
        p5.p4.service(stack, command, frontend, p5.p4.clean_env(), origin)
        browser = driver.chromium.launch(channel="msedge", headless=True)
        try:
            page = browser.new_page(viewport={"width": 390, "height": 844})
            posted = []

            def route(handler):
                request = handler.request
                url = urlsplit(request.url)
                if request.url.startswith(origin + "/"):
                    return handler.continue_()
                headers = {"access-control-allow-origin": origin,
                           "access-control-allow-methods": "GET, POST, OPTIONS",
                           "access-control-allow-headers": "content-type,idempotency-key"}
                if request.method == "OPTIONS":
                    return handler.fulfill(status=204, headers=headers)
                if url.path.endswith("/hospitals"):
                    query = dict(parse_qsl(url.query))
                    rows = [fixture] if query.get("search") == fixture["city"] else []
                    return handler.fulfill(status=200, headers=headers, json=rows)
                if url.path.endswith("/requests") and request.method == "POST":
                    posted.append(request.post_data_json["hospitalId"])
                    return handler.fulfill(status=201, headers=headers, json={"trackingCredential": "A"*43})
                return handler.abort()

            page.route("**/*", route)
            page.goto(origin + "/blood-assistance")
            page.get_by_label("Find a participating hospital").fill(fixture["city"])
            with page.expect_response(lambda response: dict(parse_qsl(urlsplit(response.url).query)).get(
                    "search") == fixture["city"]) as response:
                page.get_by_role("button", name="Search", exact=True).click()
            assert response.value.status == 200 and response.value.json() == [fixture]
            page.get_by_role("option", name=fixture["name"] + " — " + fixture["city"]).wait_for(state="attached")
            assert page.get_by_label("Hospital", exact=True).count() == 0, "Expected original locator to miss"
            closure.select_public_hospital(page, fixture["id"])
            page.get_by_label("Representative name").fill("Synthetic contact")
            page.get_by_label("Callback number").fill("+12025550124")
            page.get_by_role("button", name="Submit for verification").click()
            page.get_by_label("Tracking credential").wait_for()
            assert posted == [fixture["id"]]
        finally:
            browser.close()
    destination = ROOT / "target/priority5-assisted-intake-contract-result.json"
    destination.write_text(json.dumps({"original_locator": "zero_matches", "corrected_selector": "passed",
                                       "controlled_intake_status": 201}), encoding="utf-8")
    print("Reproduced old locator miss; corrected selector and public intake submission passed in Edge.")


if __name__ == "__main__":
    main()
