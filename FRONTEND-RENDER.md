# Phase 6 frontend on Render

Render references: [rewrite rules](https://render.com/docs/redirects-rewrites) and [blueprint settings](https://render.com/docs/blueprint-spec).

Phase 9 is the first cloud deployment. Phase 10 covers live acceptance and public release. Wait for demo restrictions and the isolated rehearsal before publishing. Keep the database on Neon and both Docker web services plus the static frontend on Render. Use only the free options. No custom domain is needed.

## Static site settings for Phase 9

Use the repository's optional `render-frontend.yaml` blueprint **or** configure one Static Site manually. Do not create both. The file is not applied by a manually created site.

|Setting|Value|
|---|---|
|Root directory|frontend|
|Build command|npm ci && npm run build:cloud|
|Publish directory|dist|
|Auto deploy|Off|
|Rewrite|/* to /index.html, action Rewrite|
|VITE_API_BASE_URL|https://BACKEND.onrender.com/api with the actual lowercase backend host|
|VITE_USE_MOCKS|false|
|Backend APP_CORS_ALLOWED_ORIGINS|https://FRONTEND.onrender.com with the actual lowercase site host, no path or trailing slash|

Vite embeds these public values into JavaScript. Rebuild the static site after changing the API root. Keep JWT, service, encryption and database credentials outside the frontend. Only Spring calls the authenticated AI service. Use the exact origin for the backend and never a wildcard. Local development and local production rehearsals retain their existing build commands.

## Local verification

From frontend, set the two public variables above using a test hostname such as https://api.example.invalid/api. Run `npm test`, `npm run build:cloud`, then `node scripts/check-cloud.mjs`. The last check exercises SPA delivery and assets through Vite preview. It does not run the Render edge or verify every role's page contents.

Run the isolated Linux Docker check in CONTAINERS.md to verify Spring preflight, foreign origin rejection, login, bearer PDF responses and reconnect. The harness sends an HTTPS Origin header over the internal test network. No external service is contacted by the application.

The cloud UI displays a wait message after eight seconds. The browser timeout is ten minutes to cover measured cold starts. A gateway can close a connection earlier. Never replay a write automatically. For an uncertain public assistance submission, keep the same form mounted and unchanged so the original idempotency key can be reused. A page reload loses the in-memory key.

## Later acceptance

Verify HTTPS on both ends, actual preflight and authorization headers in a browser, authenticated deep links after refresh, a genuine expired session, public assistance without bearer tokens, PDF downloads, and the synthetic-only AI panel through Spring after idle wake. Recheck cloud timing before release. A missing model must remain unavailable.
