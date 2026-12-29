# Phase 15 controlled pilot workflows

The normal Spring entry point and Vite pilot preview remain closed. Integration
tests activate the Spring pilot profile with disposable fixtures. Never set
the pilot flags on the existing synthetic deployment.

| Workflow | Pilot policy and verification |
|---|---|
| Account and organization | An invitation verifies account contact details after manual review. Hospital and bank profiles still need separate approval. |
| Inventory and assistance | Signed-in participants only. The login return path is selected from three known routes. The hospital must opt into the assistance directory. |
| Requests and matching | Operational compatibility, availability, cooldown and location filters remain. No training snapshots are written on request or donor invitation. A legacy contact requiring a snapshot fails closed. |
| Contact privacy | Before acceptance the hospital sees a donor reference. Acceptance needs a separate affirmative sharing decision for that request. The requesting hospital can see name and phone after acceptance and completion. |
| Donation completion | Eligible completed contacts issue recognition certificates. PDF downloads remain donor-specific. A repeated completion cannot issue a second reward. |
| Bank intake | A retried intake with the same identifier and payload counts once. Intake records and inventory are separate. |
| Alerts | Existing in-app notifications and preferences apply. External SMS and email delivery are outside this configuration. |
| Admin | Verification, monitoring, inventory and audit workflows retain role checks. AI registry and inference review remains in Phase 16. |

## Feature defaults

See backend/src/main/resources/application-pilot.properties. Certificates and
assistance follow the cloud configuration. The tracking window is 30 days.
Recognition points and milestone thresholds remain zero. Conditional benefit
issuance and scheduled reminders remain off by default. Do not copy the Fresh
Mode seven-point setting without an operator decision. To opt into reminders
later, choose both an enabled flag and a nonnegative lead time. On startup the
pilot reminder job looks back seven days for missed cooldowns and uses the
existing delivery keys to avoid repeat notifications. Sleeping instances
cannot guarantee delivery times.

## Reproducible checks

- From the repository root on Windows with PostgreSQL 18, Java 21 and cached
  Maven dependencies, run `python -B database/pilot/rehearse_pilot.py --workflows`.
  The harness creates a random loopback-only cluster, verifies its data directory,
  applies the locked migrations, and tests backup restoration with synthetic data.
  The Spring integration tests use the restricted runtime role. The temporary
  credentials, marker and synthetic operator are confined to this test cluster.
- In backend run `mvnw.cmd -o -Dtest=PilotInvitationTest test` for the H2 variant.
- In frontend run `npm test`. The pilot consent component test uses a simulated
  browser and stub services. It does not submit real requests.

The temporary PostgreSQL tests use Spring MockMvc, not the Render network. They
do not prove Neon role support, Linux font availability, cold-start behavior,
external delivery, legal readiness or live end-to-end functionality. Keep
operational data out of AI services and preserve the release lock.
