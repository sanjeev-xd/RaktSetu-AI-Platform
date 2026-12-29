# Phase 12 controlled pilot

This is a configuration preview. Keep the public synthetic deployment running unchanged.
Do not supply real credentials or participant records to this preview.

| Mode | Entry point | Data and access |
|---|---|---|
| Persistent | Existing local launcher | Existing persistent database only |
| Fresh | Existing local launcher | Existing isolated fresh workflow |
| Demonstration | Existing demonstration launcher | Existing synthetic fixtures |
| Cloud synthetic | Docker default and npm run build:cloud | raktsetu_demo with the existing demo boundary and warning |
| Pilot | RAKTSETU_DEPLOYMENT_MODE=pilot and npm run build:pilot | Configuration validation only. No Spring server or datasource. Static closed page only |

The new selector is independent of the Spring profile. Leave it unset in existing modes.
The Docker default is synthetic-demo. Unknown selectors fail startup. Never use a pilot
profile or point a local launcher at pilot storage. The Java entry point rejects the
reserved pilot database name and runtime username on the normal startup path.

## Future configuration

| Backend variable | Required pilot value |
|---|---|
| RAKTSETU_DEPLOYMENT_MODE | pilot |
| DB_URL | Bare jdbc:postgresql://ep-example.region.aws.neon.tech:5432/raktsetu_pilot with the actual dedicated Neon host. No query or credentials |
| DB_USERNAME | raktsetu_pilot_app |
| DB_PASSWORD | Unique random password of at least 16 characters |
| APP_CORS_ALLOWED_ORIGINS | One dedicated HTTPS Render frontend origin without path or trailing slash |
| RAKTSETU_ACCESS_POLICY | invite-only |
| RAKTSETU_AI_POLICY | synthetic-only |
| RAKTSETU_MODEL_ACTIVATION | false |
| RAKTSETU_OPERATIONAL_TRAINING | false |
| RAKTSETU_AI_SERVICE_BASEURL | Dedicated HTTPS Render fixture service origin |
| RAKTSETU_AI_SERVICE_TOKEN | Separate random token of at least 32 printable non-space ASCII characters shared only with the corresponding Python service |
| JWT_SECRET_BASE64 | Independent 32 random bytes in standard Base64 |
| APP_ASSISTANCE_CONTACT_KEY | Independent 32 random bytes in standard Base64 |
| APP_ASSISTANCE_TRACKING_KEYS | Version 1 followed by a colon and a third independent 32-byte Base64 key |

Use server secret storage and independent keys across deployments. Keep owner and migrator
credentials out of the application. Format checks cannot prove randomness, host ownership,
database isolation or role grants. A valid preflight deliberately terminates before Spring starts.
No environment switch unlocks access. Do not point Render at this backend yet.

Frontend accepts only VITE_USE_MOCKS=false and VITE_API_BASE_URL set to a dedicated
HTTPS Render backend ending in /api. The known demo backend is rejected.
From frontend run npm run build:pilot with those two variables. Output goes to dist-pilot.
Keep the existing cloud build and dist separate. The closed page makes no API calls.

## Release dependencies

1. Implement expiring single-use invites bound to identity and role. Enforce on the server,
   including direct registration calls. Review public inventory, assistance and recovery routes.
2. Provision an independent project and verify its identity, pilot marker, least privilege,
   TLS verification, migrations, restore, consent and retention before any participant access.
   Never run demo seed, bootstrap or reset scripts on pilot data.
3. Verify access controls for donations, matching, certificates, rewards and reminders.
   Review resource quotas and non-emergency restrictions before inviting anyone.
4. Keep AI10 fixtures separate and authenticated. Keep AI03 inference separate.
   Enforce registry and inference restrictions server-side before enabling pilot startup.
5. Require isolated acceptance tests and explicit release approval before replacing the lock.

## Verification and rollback

From backend run mvnw.cmd -o -Dtest=DeploymentGateTest test on Windows.
From frontend run node --experimental-strip-types --test tests/cloud.test.ts.
Inspect pilot output for absence of scripts, forms and external requests.
Rollback requires no database operation. Keep the previously deployed demo revision
3575ef8, its original environment and build command. For local rollback reverse only the
Phase 12 edits after preserving any subsequent work. Never reset local data or Git history.
