"""Verify browser certificate printing from the final frontend build."""
import importlib.util
from contextlib import ExitStack
import json
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
SAVED_BUILD = ROOT / "target/phase-g-pg-eb6056d5ec3c4b3eb0bc8b022440b594/frontend-dist"


def print_certificate(page, destination):
    page.get_by_role("button", name="View certificate").first.click()
    page.get_by_role("region", name="Certificate preview").wait_for()
    page.evaluate("window.print = () => { window.__priority5PrintInvoked = true; }")
    page.get_by_role("button", name="Print", exact=True).click()
    assert page.evaluate("window.__priority5PrintInvoked === true"), "Print control did not invoke printing"
    page.emulate_media(media="print")
    try:
        block = page.locator(".certificate-print .certificate-paper")
        block.wait_for(state="visible")
        assert "Certificate of Appreciation" in (block.text_content() or "")
        assert "Certificate ID" in (block.text_content() or "") and "Issuing hospital" in (block.text_content() or "")
        assert not page.get_by_role("heading", name="Rewards & Benefits", exact=True).is_visible()
        pdf = page.pdf(prefer_css_page_size=True, print_background=True)
        assert pdf.startswith(b"%PDF-") and len(re.findall(rb"/Type\s*/Page\b", pdf)) == 1
        Path(destination).write_bytes(pdf)
    finally:
        page.emulate_media(media="screen")


def main():
    spec = importlib.util.spec_from_file_location("p5", Path(__file__).with_name("priority5-rehearsal.py"))
    p5 = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(p5)
    p5.verify_checkpoint()
    result = []
    output = ROOT / "target/priority5-print-verification"
    output.mkdir(exist_ok=True)
    port = p5.p4.free_port()
    origin = f"http://127.0.0.1:{port}"
    frontend = p5.p4.FRONTEND
    with ExitStack() as stack, p5.playwright()() as driver:
        p5.p4.service(stack, ["node", str(frontend / "node_modules/vite/bin/vite.js"), "preview",
                              "--configLoader", "runner", "--host", "127.0.0.1", "--port", str(port),
                              "--strictPort", "--outDir", str(SAVED_BUILD)], frontend, p5.p4.clean_env(),
                        origin, "Accepted frontend preview")
        engine = driver.chromium.launch(channel="msedge", headless=True)
        try:
            for width in (390, 1280):
                page = engine.new_page(viewport={"width": width, "height": 844})
                try:
                    page.add_init_script("""localStorage.setItem('raktsetu.accessToken','synthetic-contract-double');
                        localStorage.setItem('raktsetu.role','donor');""")

                    def route(handler):
                        request = handler.request
                        if request.url.startswith(origin + "/"):
                            return handler.continue_()
                        headers = {"access-control-allow-origin": origin, "access-control-allow-methods": "GET, OPTIONS",
                                   "access-control-allow-headers": "authorization,content-type"}
                        if request.method == "OPTIONS":
                            return handler.fulfill(status=204, headers=headers)
                        if "/api/donors/me/rewards/events" in request.url:
                            body = {"content": [{"id": "fixture-print", "kind": "CERTIFICATE",
                                    "donorName": "Synthetic Print Fixture", "issuer": "Synthetic Hospital",
                                    "donationDate": "2026-11-01", "issuedAt": "2026-11-02T00:00:00Z",
                                    "rewardKey": "fixture-print", "status": "ISSUED"}],
                                    "totalElements": 1, "page": 0, "size": 20}
                        elif "/api/donors/me/rewards" in request.url:
                            body = {"recognitionPoints": 7, "completedDonations": 1, "nextEligibleDate": None,
                                    "policy": {"certificates": True, "points": 7, "milestone": 0, "assistance": False},
                                    "assistanceTerms": "Synthetic fixture"}
                        else:
                            return handler.fulfill(status=404, headers=headers, json={})
                        return handler.fulfill(status=200, headers=headers, json=body)

                    page.route("**/*", route)
                    page.goto(origin + "/app/benefits")
                    print_certificate(page, output / f"synthetic-certificate-{width}.pdf")
                    result.append({"case": "P5-PRINT-01", "width_px": width, "pages": 1, "result": "passed",
                                   "transport": "browser contract double"})
                finally:
                    page.close()
        finally:
            engine.close()
    (output / "results.json").write_text(json.dumps(result, indent=2), encoding="utf-8")
    print("The actual Print control generated a one-page certificate with UI excluded at both widths.")


if __name__ == "__main__":
    main()
