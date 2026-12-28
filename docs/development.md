# Local development

Use Java 21, Node.js 24 and npm, Python 3.14.4 with uv, and PostgreSQL 18 for full-stack operation. Windows commands below use PowerShell. On Unix use `./mvnw` and your shell's environment variable syntax. The Maven wrapper, npm lockfile and uv lockfile define dependency installation paths.

## Run components independently

1. **Frontend.** In `frontend`, run `npm ci`, copy `.env.example` to `.env`, and run `npm run dev -- --host localhost --port 5173 --strictPort`. Open `http://localhost:5173`. Keep `VITE_USE_MOCKS=false` for API integration. The template points to `http://localhost:1477/api`. Vite exposes `VITE_` variables in the browser.
2. **AI.** In `ai-service`, run `uv sync --locked --group dev`. Set `RAKTSETU_AI_SERVICE_TOKEN` in the process environment and run `uv run uvicorn app.phase_i:app --host 127.0.0.1 --port 8090 --no-access-log`. Check `http://127.0.0.1:8090/healthz`. Share the same service token with Spring for integrated assessments.
3. **Backend.** Provision an isolated PostgreSQL 18 environment with a compatible migrated schema using the [database guidance](../database/README.md). In `backend`, set `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET_BASE64` and the shared `RAKTSETU_AI_SERVICE_TOKEN` in the process environment. Use a random Base64 JWT secret with at least 32 bytes before encoding. Run `./mvnw.cmd spring-boot:run`. Spring defaults to the `dev` profile and port 1477. Check `http://localhost:1477/api/health` after startup.

Spring configuration expects exported variables. The backend template is a reference. Restrict `APP_CORS_ALLOWED_ORIGINS` to the frontend origin if you change the host or port. Keep the development account bootstrap and recovery switches disabled unless needed for an isolated setup.

To exercise public assistance on a separately configured local stack, apply the assistance schema and set `APP_ASSISTANCE_ENABLED=true`, `APP_ASSISTANCE_CONTACT_KEY` to a Base64-encoded 32-byte random key, and `APP_ASSISTANCE_TRACKING_KEYS` to a versioned key such as `1:<base64-key>` using a different random key. Set `APP_ASSISTANCE_TRACKING_VERSION=1`. A verified hospital must opt in from its Blood Assistance page before public submissions can be routed to it. Keep the keys available for as long as that local data is in use.

## Persistent Mode

From the repository root, run `.\scripts\Install-RaktSetuDependencies.ps1` once and `.\Start-RaktSetu.ps1 -Persistent -Check` to check prerequisites. Use .\Start-RaktSetu.ps1 -Persistent for normal local startup. Pass -AdminEmail on first launch to preselect the administrator email. The phone and password are entered at prompts, with password confirmation. Startup applies schema migrations before starting the application. Only the administrator you create is present initially. Operational tables receive no synthetic seed data. The admin Experimental Intelligence panel uses only the embedded synthetic-v1 fixture. Trained model activation remains disabled.

### Experimental Intelligence (AI10)

Persistent Mode serves the authenticated fixture routes through app.persistent with Swagger, ReDoc and OpenAPI disabled. Fresh and Demonstration keep app.phase_i and their loopback demo documentation. The base app.main entry point stays fixture-free. The shared app.fixture_api.create_app() factory defaults to no documentation. Do not use the demo entry point on a public service.

The local launchers provide the same private service token to Java and Python. Persistent and Fresh check authenticated fixture readiness after process health. A readiness warning leaves the core app available. The React admin panel checks GET /api/admin/ai/intelligence/status before loading capabilities and a selected advisory assessment. Disabled, misconfigured, unavailable and unsafe states do not display results. Only temporary failures offer retry. A 404 from /api/v1/readyz indicates missing routes, while HTTP 401 without the service token is expected on a configured fixture service.

For an isolated smoke test, start the relevant mode in a disposable environment. Sign in as a test admin and open each of the three views. Confirm synthetic warnings, disabled activation and no operational effects. Verify anonymous and non-admin denial. Keep the service token server-side. The donor-response prediction endpoint still reports MODEL_NOT_READY (AI03).

PostgreSQL data is stored in `%LOCALAPPDATA%\RaktSetu\Persistent\postgres`. The same directory holds a Windows DPAPI file with protected database credentials and application keys, plus local supervisor markers. Ports are selected at first setup and reused, and all four services bind to 127.0.0.1. Build artifacts and diagnostic logs stay under the ignored backend/target directory. To use another private permanent directory outside the checkout and temporary folders, pass -DataDirectory with the same path to each command.

Run `.\Stop-RaktSetu.ps1 -Persistent` in a second terminal or press Ctrl+C in the startup terminal. During the first password prompt, use Ctrl+C to cancel setup. The supervisor closes services it owns and verifies PostgreSQL ownership before directing it to stop. After an interrupted run, startup recovers a stale supervisor marker and lets PostgreSQL perform normal recovery. Successful setup is recorded in the database and data directory. Missing initialized storage requires recovery from backup.

### Persistent schema migrations

Files in [database/migrations](../database/migrations/) apply in numeric order. Each file and its checksum receipt commit in the same transaction. Startup rejects changed applied migrations or incompatible version history. Add a new numbered file for schema changes. The runtime account uses Hibernate schema validation without DDL privileges. This schema targets the local application and uses a clean schema-only baseline with application-specific grants. It is independent of the historic rehearsal migration chain.

### Offline backup and restore

1. Stop Persistent Mode and wait for the shutdown confirmation. After a crash, start the instance and stop it cleanly before backing it up.
2. Run `.\Start-RaktSetu.ps1 -Persistent -BackupTo 'D:\PrivateBackups\RaktSetu-2026-12-07'`. Use a new destination outside source and temp directories, and protect it as you would the live database. The backup includes the physical PostgreSQL cluster and the encrypted secrets needed to read protected records.
3. Restore to a new directory with `.\Start-RaktSetu.ps1 -Persistent -DataDirectory 'D:\RaktSetu-Restored' -RestoreFrom 'D:\PrivateBackups\RaktSetu-2026-12-07'`. Start with the restored -DataDirectory to verify the original accounts and records. Stop the original instance first because the restored copy uses the same local ports.

The backup and restore commands require stopped PostgreSQL and refuse to overwrite an existing destination. A restored physical cluster requires compatible PostgreSQL 18 binaries. The DPAPI keys require the same Windows user profile and machine. This procedure is for local recovery; cross-machine recovery requires a separately planned migration of the database and application keys.

### Initialization credentials

Fresh and Persistent setup require a Windows terminal that supports hidden password entry. Setup stops if hidden entry is unavailable. PostgreSQL initialization reads a temporary file whose Windows access list grants access only to the current user and SYSTEM. The launcher removes the file as soon as initialization finishes, fails, or is interrupted normally.

A forced process kill, OS crash, or power loss can leave a temporary file on disk. The next startup for the same credential directory checks for stale launcher files under a lock and removes matching regular files. Keep the local storage private and avoid copying temporary credential folders. If Fresh Mode reports a legacy `init-password` file from an earlier launcher, check that the old initialization has stopped before removing that file. Leave its database directory intact.

## Original Windows demonstration

The root launcher assumes the accepted synthetic source `raktsetu_phasef_test`, PostgreSQL 18 on loopback port 5435, the existing rehearsal roles and the Windows PostgreSQL client under Program Files. It checks dependencies and queries the baseline before cloning it. The dependency installer prepares the package environments. See the [root startup commands](../README.md#run-locally).

## Fresh Mode

From the repository root, install dependencies with `./scripts/Install-RaktSetuDependencies.ps1` and run `./Start-RaktSetu.ps1 -Fresh -Check`. Start with `./Start-RaktSetu.ps1 -Fresh` and choose a synthetic administrator password at the private prompt. Sign in using `admin@fresh.example` or register an account for another role. New hospitals and banks start with empty records and need an administrator to approve their profiles.

Fresh Mode initializes a dedicated PostgreSQL 18 cluster in a new `backend/target/raktsetu-fresh-*` directory. It bootstraps the mapped tables, adds the shared donor reward and public assistance schemas and applies the bank donation ledger migration. Spring then runs using a separate application login. All services bind to loopback on dynamically selected ports. Ctrl+C stops the owned services and retains the ignored database and logs. `-NoBrowser` prints the URL for manual opening.

Fresh Mode targets prototype development and browser tests. The ORM bootstrap does not reproduce the historical PostgreSQL migration constraints, triggers, role separation, or seeded rehearsal fixtures. Use the reviewed migrations for environments that need that parity.

### Account and profile setup

Registration creates a sign-in account. Hospitals and blood banks then use **Profile** to enter their registration or licence number, address, city and coordinates. The registered name is prefilled. The account email and phone are shown for reference. Creating the profile sends it to the administrator's verification queue. Operational features become available after approval. A material change to an approved profile returns it to review.

Donors enter blood group, date of birth and location in **Profile** after signing in. The administrator verifies this profile separately. Use **Refresh verification status** to check a decision while signed in.

## Troubleshooting

| Symptom | Check |
| --- | --- |
| Spring fails schema validation | Confirm the isolated target and compare its schema and grants against the migration prerequisites. The dev profile uses Hibernate validation. |
| Browser blocks API requests | Match the frontend origin to Spring CORS configuration and confirm `VITE_API_BASE_URL`. Restart Vite after local env changes. |
| AI authentication or connection error | Verify the same service token is present in both processes and check loopback service availability. |
| Prediction returns `MODEL_NOT_READY` | This is the expected behavior with trained model activation disabled. |
| Demo dependency check fails | Confirm the Windows client, Maven wrapper distribution, Python virtual environment and frontend packages are installed. |
