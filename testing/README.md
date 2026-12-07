# Testing and verification

| Component | Command |
| --- | --- |
| Frontend | Run `npm test` in `frontend`. Use `npm run build` to type-check and build. |
| Spring offline suite | Run `./mvnw.cmd test` in `backend` on Windows or `./mvnw test` on Unix. The offline test profile uses H2. Keep the separate PostgreSQL test profile for its prepared isolated target. |
| FastAPI | Run `uv run pytest` in `ai-service` after installing the locked dependencies. |
| Windows launcher | Run `python -B backend/scripts/raktsetu-demo-test.py` from the repository root for its local regression checks. |
| Fresh PostgreSQL and Edge | Run `python -B testing/fresh-feature-smoke.py` from the repository root after the Fresh Mode dependency check. This uses a new local cluster and synthetic accounts, exercises real onboarding forms and administrator review, then stops its services. |
| Persistent PostgreSQL and Edge | Run `python -B testing/persistent-smoke.py`. It provisions a separate test home, exercises browser onboarding and records, stops and restarts the same database, and checks an offline backup and restored copy. |

The prior consolidated handover records isolated college-prototype acceptance for all five priorities. The final Priority 5 receipt records nine closure cases, with zero missing cases and zero stage errors. The handover covers browser workflows, public assistance intake and tracking, recovery accessibility and certificate print checks. These results apply to the recorded rehearsal workspace.

Historical evidence and browser state remain local. Historical runners can depend on a migrated database on port 5435, a known checkpoint and host tools. The Fresh smoke test provisions its own prototype database. The older runners verify distinct migration and rehearsal conditions.

See the [feature verification matrix](FEATURE-MATRIX.md) for current results and gaps.
