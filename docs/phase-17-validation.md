# Phase 17 — Local release assessment

**Hold participant access.** Tested the working tree based on 3575ef8,
including uncommitted pilot changes. The deployed demo was outside this run.

| Check | Evidence |
| --- | --- |
| Offline Maven, *Test excluding PostgreSql*Test | 293 passed, one conditional test skipped |
| verify_pilot.py | Both transport tests passed, including that skipped test and one repeat |
| rehearse_pilot.py --workflows | Four PostgreSQL tests passed with disposable roles, isolation, rollback and synthetic restore |
| React | 74 passed, TypeScript check passed |
| Temporary Vite builds | Pilot HTML contained the closed message and no scripts or forms. Cloud HTML retained the synthetic warning |
| Python | 156 passed including synthetic training and evaluation with phase-e-requirements.txt installed in a temporary folder. One Starlette deprecation warning |
| Windows memory sample | 54.7 MiB peak working set in FastAPI TestClient across 30 sequential synthetic assessments |

528 distinct tests passed after removing duplicate runs. The memory sample excludes Uvicorn and concurrent load. Docker and Podman were
unavailable. The 192 MiB Java heap setting does not bound total JVM memory.
The seven legacy PostgreSql test classes were excluded to avoid fixed local
databases. The disposable pilot checks cover different workflows.

## Before participant access

1. Rehearse the legacy database suites against disposable targets. Run
   testing/phase4-container-smoke.py and testing/phase5-resources.py per
   CONTAINERS.md on a Docker host. Repeat resource measurements with the
   actual pilot candidate under 512 MB and 0.1 CPU per service.
2. Review consent, retention, invite handling and non-emergency scope. Obtain
   approval for an isolated staging candidate before changing startup or HTML
   locks. Keep public demo credentials, records and service tokens separate.
3. Verify isolated database identity, TLS, grants, backups and restore. Use
   synthetic accounts to exercise browser login, denied access, matching,
   certificates, AI10 and logout across the intended HTTPS origins. Verify
   CORS, cold starts, failure states and shared free usage before release.
4. Require explicit release approval. On failure keep pilot access closed,
   retain the existing demo and avoid database resets or demo imports.
