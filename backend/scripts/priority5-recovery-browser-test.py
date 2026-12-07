"""Keyboard and status-announcement audit for the public account recovery page."""
from contextlib import ExitStack
import importlib.util
import json
from pathlib import Path

BUILD = "phase-g-pg-eb6056d5ec3c4b3eb0bc8b022440b594"
spec = importlib.util.spec_from_file_location("p5", Path(__file__).with_name("priority5-rehearsal.py"))
p5 = importlib.util.module_from_spec(spec)
spec.loader.exec_module(p5)


def main():
    p5.verify_checkpoint()
    workspace = p5.ROOT / "target" / BUILD
    frontend = p5.p4.FRONTEND
    output = workspace / "frontend-dist"
    port = p5.p4.free_port()
    origin = f"http://127.0.0.1:{port}"
    evidence = []

    def keyboard_submit(page, name):
        password = page.get_by_label("Current password", exact=True)
        password.wait_for(timeout=5000)
        assert password.input_value() == "", "Submission did not clear the password field"
        for _ in range(7):
            if password.evaluate("element => element === document.activeElement"):
                break
            page.keyboard.press("Tab")
        else:
            raise AssertionError("Keyboard could not reach the cleared password field")
        page.keyboard.type("synthetic-test-only")
        button = page.get_by_role("button", name=name, exact=True)
        button.wait_for(timeout=5000)
        for tabs in range(7):
            if button.evaluate("element => element === document.activeElement"):
                page.keyboard.press("Enter")
                return tabs
            page.keyboard.press("Tab")
        raise AssertionError(f"Keyboard could not reach {name}")
    with ExitStack() as stack, p5.playwright()() as driver:
        p5.p4.service(stack, ["node", str(frontend / "node_modules/vite/bin/vite.js"), "preview",
                      "--configLoader", "runner", "--host", "127.0.0.1", "--port", str(port),
                      "--strictPort", "--outDir", str(output)], frontend, p5.p4.clean_env(),
                      origin, "Priority 5 recovery UI")
        browser = driver.chromium.launch(channel="msedge", headless=True)
        try:
            for width in (390, 1280):
                page = browser.new_page(viewport={"width": width, "height": 844})
                requests = []

                def route(handler):
                    url, method = handler.request.url, handler.request.method
                    if url.startswith(origin + "/"):
                        return handler.continue_()
                    if "/api/auth/account-recovery/" not in url:
                        return handler.abort()
                    headers = {"access-control-allow-origin": origin,
                               "access-control-allow-methods": "POST, OPTIONS",
                               "access-control-allow-headers": "content-type, authorization"}
                    if method == "OPTIONS":
                        return handler.fulfill(status=204, headers=headers)
                    endpoint = url.rsplit("/", 1)[1]
                    requests.append(endpoint)
                    if endpoint == "status" and requests.count("status") == 1:
                        return handler.fulfill(status=503, headers=headers, json={"message": "Temporarily unavailable"})
                    data = ({"state": "RECOVERY_PERIOD", "recoveryDeadline": "2027-01-01T00:00:00Z"}
                            if endpoint == "status" else {"state": "RECOVERED"})
                    return handler.fulfill(status=200, headers=headers, json=data)

                try:
                    page.route("**/*", route)
                    page.goto(origin + "/recover-account")
                    page.get_by_role("heading", name="Recover account").wait_for()
                    assert page.evaluate("document.documentElement.scrollWidth <= window.innerWidth + 1")
                    page.keyboard.press("Tab")
                    assert page.get_by_label("Email", exact=True).evaluate("e => e === document.activeElement")
                    page.keyboard.type("synthetic-recovery@example.invalid")
                    page.keyboard.press("Tab")
                    assert page.get_by_label("Current password", exact=True).evaluate("e => e === document.activeElement")
                    page.keyboard.type("synthetic-test-only")
                    page.keyboard.press("Tab")
                    assert page.get_by_role("button", name="Check recovery availability").evaluate(
                        "e => e === document.activeElement")
                    page.keyboard.press("Enter")
                    page.get_by_role("alert").wait_for(timeout=6000)
                    retry_tabs = keyboard_submit(page, "Check recovery availability")
                    page.get_by_role("status").filter(has_text="Recovery is available").wait_for(timeout=6000)
                    confirmation_tabs = keyboard_submit(page, "Confirm recovery")
                    page.get_by_role("status").filter(has_text="Account recovered").wait_for()
                    assert requests == ["status", "status", "complete"], "Unexpected recovery request sequence"
                    evidence.append({"width_px": width, "result": "passed", "transport": "bounded browser contract double",
                                     "tabs_after_error": retry_tabs, "tabs_to_confirm": confirmation_tabs})
                finally:
                    page.close()
        finally:
            browser.close()
    (p5.ROOT / "target/priority5-recovery-accessibility.json").write_text(
        json.dumps(evidence, indent=2), encoding="utf-8")
    print("Recovery keyboard, responsive and announced failure/retry/success checks passed at both widths.")


if __name__ == "__main__":
    main()
