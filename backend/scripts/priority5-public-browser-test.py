"""Anonymous UI checks against an existing synthetic rehearsal frontend build."""
import importlib.util
import json
from contextlib import ExitStack
from pathlib import Path

spec = importlib.util.spec_from_file_location("p5", Path(__file__).with_name("priority5-rehearsal.py"))
p5 = importlib.util.module_from_spec(spec)
spec.loader.exec_module(p5)


def main():
    p5.verify_checkpoint()
    output = (p5.ROOT / "target/phase-g-pg-68f6fd55a9de442a96e69c5f61edd97d/frontend-dist").resolve()
    assert (output / "index.html").is_file(), "Accepted rehearsal build missing"
    port = p5.p4.free_port()
    origin = f"http://127.0.0.1:{port}"
    frontend = p5.p4.FRONTEND
    cases = (
        ("P5-UI-01", "/login", "Welcome back", ("Email", "Password")),
        ("P5-UI-02", "/register", "Create your account", ("Email", "Password", "Phone")),
        ("P5-UI-03", "/find-blood", "Need blood?", ()),
        ("P5-UI-04", "/blood-assistance", "Request blood assistance", ("Find a participating hospital",)),
        ("P5-UI-05", "/blood-assistance/track", "Track blood assistance", ("Tracking credential",)),
    )
    evidence = []
    with ExitStack() as stack, p5.playwright()() as driver:
        p5.p4.service(stack, ["node", str(frontend / "node_modules/vite/bin/vite.js"), "preview",
                              "--configLoader", "runner", "--host", "127.0.0.1", "--port", str(port),
                              "--strictPort", "--outDir", str(output)], frontend, p5.p4.clean_env(),
                       origin, "Rehearsal frontend")
        browser = driver.chromium.launch(channel="msedge", headless=True)
        try:
            for case, route, heading, labels in cases:
                widths = (390, 1280)
                navigation = []
                for width in widths:
                    page = browser.new_page(viewport={"width": width, "height": 844})
                    try:
                        # Keep this independent run on the preview origin and off the saved API origin.
                        page.route("**/*", lambda request: request.continue_()
                                   if request.request.url.startswith(origin + "/") else request.abort())
                        response = page.goto(origin + route, wait_until="load")
                        assert response and response.status == 200, f"{case} route failed"
                        page.get_by_role("heading", name=heading, exact=True).wait_for()
                        for label in labels:
                            assert page.get_by_label(label, exact=True).is_visible(), f"{case}: {label} not exposed"
                        assert page.evaluate("document.documentElement.scrollWidth <= window.innerWidth + 1"), (
                            f"{case} horizontal overflow at {width}px")
                        page.keyboard.press("Tab")
                        assert page.evaluate("""() => {
                            const e = document.activeElement;
                            const r = e.getBoundingClientRect();
                            return e !== document.body && r.width > 0 && r.height > 0 &&
                              r.right > 0 && r.left < innerWidth && r.bottom > 0 && r.top < innerHeight;
                        }"""), f"{case} first keyboard focus not visible"
                        timing = page.evaluate("performance.getEntriesByType('navigation')[0].duration")
                        navigation.append(round(timing, 1))
                    finally:
                        page.close()
                evidence.append({"case": case, "result": "passed", "widths_px": widths,
                                 "preview_navigation_ms": navigation})
                print(f"PASS {case}: {route}, mobile and desktop labels, layout and keyboard focus")
        finally:
            browser.close()
    destination = p5.ROOT / "target/priority5-public-browser-results.json"
    destination.write_text(json.dumps(evidence, indent=2), encoding="utf-8")


if __name__ == "__main__":
    main()
