# Phase 18 — Pilot staging preparation

**Release on hold.** This is a local candidate. The existing demo and its
database must stay separate. No owner password, application password or
service token belongs in this document, the frontend or a command line.

## Results

The final targeted runs passed 68 tests across the legacy PostgreSQL suites
(53), pilot PostgreSQL workflows (4), Java deployment gate (4), frontend
cloud configuration (4) and offline preview (3). TypeScript and Git whitespace
checks passed. The full Phase 17 suite was not repeated. No Docker or Podman
CLI was available for resource testing. No cloud change was made.

## Reproduce the local checks

From the project root on Windows with PostgreSQL 18.6, Java 21 and the
offline Maven cache available, run the following one at a time.

| Command | Scope |
| --- | --- |
| `python -B database/pilot/legacy_lab.py` | Seven legacy suites on five disposable databases. A temporary source copy substitutes only the test port and port assertions. |
| `python -B database/pilot/rehearse_pilot.py --workflows` | Fresh pilot schema, restricted app role, rollback, synthetic restore and Spring workflows |
| `python -B database/pilot/test_preview.py` | Service wiring and rejection of known demo names, duplicate hosts and unsafe database inputs |
| `node --experimental-strip-types --test tests/cloud.test.ts` | Run from frontend. Checks API destination and mock restrictions. |
| `mvnw.cmd -o -Dtest=DeploymentGateTest test` | Run from backend. Valid pilot configuration must still stop before startup. |

The legacy lab uses the baseline schema, common integrity rules and the
legacy runtime role. Its synthetic snapshot writes are allowed. The pilot
rehearsal independently enforces AI write restrictions. Do not give the
legacy role access to pilot data.

## Offline configuration preview

This example prints JSON locally using illustrative hostnames. It makes no
network requests and expects no secrets.

```powershell
python -B database/pilot/preview.py --ui ui-test.onrender.com --api api-test.onrender.com --ai ai-test.onrender.com --neon ep-example.region.aws.neon.tech
```

1. Confirm free capacity and independent account ownership before allocating
   anything. The preview cannot confirm ownership, quota or database identity.
2. Use a separate empty PostgreSQL 18 project for the pilot. Review
   provision.sql and the generated plan with a database operator. Keep
   owner, migrator and application identities separate. The revised plan
   includes 003_integrity.sql. Never replay it on an earlier installation.
   An existing installation needs a separate incremental migration.
3. Confirm TLS certificate verification, the pilot marker, effective grants,
   backup restoration and operator bootstrap before attaching a service.
   Keep the previous demo project and local records out of every step.
4. Map Render hosts using the preview. Follow the Phase 12 secret formats
   and Phase 16 AI policy. Only the two Vite settings belong in the frontend.
   The three known demo origins are blocked. Review any renamed hosts manually.
5. Keep Java startup and the static pilot page locked. A separate release
   decision is needed for an isolated staging build. Verify Linux memory and
   CPU limits, cold starts, HTTPS and CORS before synthetic browser acceptance.
   Verify invitation expiry, login, donor consent, matching, certificates,
   authenticated AI10, rejected ML activation, logout and account recovery.
6. Before participant access, approve retention and consent terms, operational
   ownership and non-emergency scope. If checks fail, keep the pilot closed.
   Preserve records and investigate without importing demo fixtures or resetting data.
