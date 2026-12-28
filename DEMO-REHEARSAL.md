# Synthetic cloud demo and local recovery rehearsal

No public deployment is performed by these checks. The runtime assumes a new dedicated PostgreSQL 18 project with a database named raktsetu_demo. Never point this image at Persistent, Fresh or operational records. Never import an operational dump, even with renamed accounts.

## Isolation

Use the provisioning, restricted migration and initialization sequence in database/cloud/README.md. The owner must be able to set a database comment. The container insists on the runtime role, name, synthetic marker and synthetic email and phone namespace at startup. A marker is a provisioning assertion. It cannot detect genuine records deliberately loaded under fake identifiers. Restrict the owner and migrator credentials to the operator. Do not grant the runtime ownership. If the guard refuses a database, investigate its provenance. Do not stamp a populated database to bypass the check.

The frontend's cloud build lists allowed demo inputs. Use new random credentials unrelated to real accounts. The server checks typed request DTOs and the separate public assistance parser. The account names for seeded roles are reserved. Do not publish an administrator password or a real person's details. Free text is constrained to example phrases. The server cannot establish the provenance of dates, numeric quantities or secrets. Restrict the demo to synthetic exercises. Keep public assistance away from real dispatch channels.

The container ignores forwarded address headers. The edge must enforce HTTPS. Check provider routing, CORS and the observed socket peer before release. Per-peer, in-memory counters reset on restart. A shared proxy can cause unrelated visitors to share a quota. Never treat forwarded addresses as trusted without an authenticated proxy boundary. Mirror render-frontend.yaml headers on manually configured sites. The generated cloud HTML adds a CSP scoped to the selected API host. The TLS simulator does not implement Render's header rules.

Keep reminders subject to the existing policy. The rehearsal alone sets APP_REWARDS_REMINDERSENABLED=true and APP_REWARDS_REMINDERDAYS=3. Where enabled, the demo catches up on startup and covers the previous seven days of eligibility. Expired benefits are never announced as expiring soon. Delivery receipts and event keys deduplicate notifications. Sleeping services cannot promise timely delivery.

## Local Linux commands

Use the dedicated Linux Docker host described in CONTAINERS.md, with cgroup v2, OpenSSL, Python 3 and a local Docker socket. Use a clean source copy. The only test domains are under example.invalid. No ports are published. The rehearsal generates temporary secrets and mounts an isolated test certificate. The temporary trust store contains only a public certificate.

```sh
docker build -t rs78-final backend
docker build -t rs78-ai ai-service
docker pull postgres:18-alpine
docker pull python:3.14-slim
(cd frontend && npm ci && VITE_API_BASE_URL=https://api.example.invalid/api VITE_USE_MOCKS=false npm run build:cloud -- --outDir ../dist)
python3 -u testing/phase5-resources.py rs78-final rs78-ai --lifecycle
```

The frontend should be built into a fresh dist directory. The script uses Docker's internal DNS, three separate TLS hostnames, two application containers and an independent tmpfs database. It stops only its generated containers. It writes a synthetic sample PDF to the working directory. Never mount a home directory, Git history or credentials in the edge container.

## Backup and rollback

1. Pause demo changes and verify the database identity and grant checks. Record migration digests, release revision, key versions and critical row counts separately. Use a direct TLS connection with hostname verification.
2. Use an authorized backup role and PostgreSQL 18 pg_dump custom format with no plaintext passwords on the command line. Write only to encrypted, access-restricted storage outside the project. Verify a SHA-256 checksum, pg_restore listing and a separate restore. Keep one prior verified generation until the new one passes. Follow the project's retention requirements and remove expired copies from all locations.
3. Store independent JWT, assistance contact encryption, versioned tracking and service credentials in a separate protected vault. Preserve previous tracking versions while credentials remain active. Keep the contact key paired with each backup. Never regenerate keys on routine deployments. Rotate exposed secrets deliberately and plan for invalidated sessions or re-encryption.
4. Restore into a fresh isolated target. Recreate reviewed roles, connection grants and owner privileges first. Use pg_restore with exit-on-error. A normal database dump alone does not recreate the project, credentials, database-level grants or the dedicated database comment. Revalidate marker provenance, schema, migration hashes, grants, counts, login and encrypted contact recovery before switching. Never restore over live data.
5. For rollback, stop writes, return to the last compatible image, database and matching keys, verify health and idempotency, then resume. Retain the failed target for restricted investigation. The automated tmpfs restore proves logical recovery only. Test provider-specific restore permissions separately.
