# Phase 20 controlled pilot

This supersedes earlier startup lock instructions. Keep the existing demo unchanged. The pilot release switch is public configuration. It grants no user permissions.

## Separate deployment

- Provision isolated pilot services. Never reuse demo credentials or endpoints. Keep the pilot backend stopped while preparing configuration.
- Use the backend container with RAKTSETU_DEPLOYMENT_MODE=pilot, RAKTSETU_ACCESS_POLICY=invite-only, RAKTSETU_AI_POLICY=synthetic-only, RAKTSETU_MODEL_ACTIVATION=false and RAKTSETU_OPERATIONAL_TRAINING=false.
- Supply a bare Neon JDBC DB_URL ending in /raktsetu_pilot, DB_USERNAME=raktsetu_pilot_app and its restricted password via DB_PASSWORD. Keep the verified CA and hostname checks. Never use an owner login for the service.
- Set APP_CORS_ALLOWED_ORIGINS to the exact pilot frontend HTTPS origin and RAKTSETU_AI_SERVICE_BASEURL to the separate pilot AI HTTPS origin. Use distinct private secrets per DeploymentGate. Never include credentials in frontend variables.
- Build frontend with npm ci && npm run build:pilot and publish dist-pilot. Use VITE_USE_MOCKS=false and VITE_API_BASE_URL pointing to the pilot backend /api. Without the release switch the pilot page stays closed.
- Only for approved rollout set RAKTSETU_PILOT_RELEASE=invite-only-v1 on the pilot backend at runtime and pilot frontend at build time. Verify backend startup first. The schema must already exist. Bootstrap the first authorized administrator separately using the reviewed database procedure.

## Before inviting participants

Verify the deployed image, TLS, role permissions, privacy notice and retention policy, admin access, invitation expiry and reuse, consent rejection, and rollback with synthetic accounts. Keep emergency use and operational model training excluded.

To close access stop the pilot backend first, remove the release switch and rebuild the closed pilot frontend. Verify API access is blocked. Preserve the database and encryption keys for recovery.
