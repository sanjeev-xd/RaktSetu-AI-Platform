"""Container entry point for the authenticated, synthetic-only AI10 API."""
import os

import uvicorn

from app.fixture_api import create_app


def main():
    port = os.environ.get("PORT", "10000")
    if not port.isascii() or not port.isdecimal() or not 1 <= int(port) <= 65535:
        raise SystemExit("Invalid PORT")
    token = os.environ.get("RAKTSETU_AI_SERVICE_TOKEN", "")
    if len(token) < 32 or not token.isascii() or not token.isprintable() or any(c.isspace() for c in token):
        raise SystemExit("Invalid or missing RAKTSETU_AI_SERVICE_TOKEN")
    if os.environ.get("RAKTSETU_AI_DEMO_DOCS", "false") != "false":
        raise SystemExit("Cloud API documentation must stay disabled")
    if os.environ.get("RAKTSETU_AI_SYNTHETIC_ROUTES", "true") != "true":
        raise SystemExit("Cloud API requires the isolated synthetic routes")
    uvicorn.run(create_app(demo_docs=False), host="0.0.0.0", port=int(port),
                workers=1, access_log=False, proxy_headers=False, timeout_graceful_shutdown=10)


if __name__ == "__main__":
    main()
