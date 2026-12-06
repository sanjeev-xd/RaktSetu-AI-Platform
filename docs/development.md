# Local development

Use Java 21, Node.js 24 and npm, Python 3.14.4 with uv, and PostgreSQL 18 for full-stack operation. Windows commands below use PowerShell. On Unix use `./mvnw` and your shell's environment variable syntax. The Maven wrapper, npm lockfile and uv lockfile define dependency installation paths.

## Run components independently

1. **Frontend.** In `frontend`, run `npm ci`, copy `.env.example` to `.env`, and run `npm run dev -- --host localhost --port 5173 --strictPort`. Open `http://localhost:5173`. Keep `VITE_USE_MOCKS=false` for API integration. The template points to `http://localhost:1477/api`. Vite exposes `VITE_` variables in the browser.
2. **AI.** In `ai-service`, run `uv sync --locked --group dev`. Set `RAKTSETU_AI_SERVICE_TOKEN` in the process environment and run `uv run uvicorn app.main:app --host 127.0.0.1 --port 8090 --no-access-log`. Check `http://127.0.0.1:8090/healthz`. Share the same service token with Spring for integrated assessments.
3. **Backend.** Provision an isolated PostgreSQL 18 environment with a compatible migrated schema using the [database guidance](../database/README.md). In `backend`, set `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET_BASE64` and the shared `RAKTSETU_AI_SERVICE_TOKEN` in the process environment. Use a random Base64 JWT secret with at least 32 bytes before encoding. Run `./mvnw.cmd spring-boot:run`. Spring defaults to the `dev` profile and port 1477. Check `http://localhost:1477/api/health` after startup.

Spring configuration expects exported variables. The backend template is a reference. Restrict `APP_CORS_ALLOWED_ORIGINS` to the frontend origin if you change the host or port. Keep the development account bootstrap and recovery switches disabled unless needed for an isolated setup.

## Original Windows demonstration

The root launcher assumes the accepted synthetic source `raktsetu_phasef_test`, PostgreSQL 18 on loopback port 5435, the existing rehearsal roles and the Windows PostgreSQL client under Program Files. It checks dependencies and queries the baseline before cloning it. The dependency installer prepares the package environments. See the [root startup commands](../README.md#run-locally).

## Troubleshooting

| Symptom | Check |
| --- | --- |
| Spring fails schema validation | Confirm the isolated target and compare its schema and grants against the migration prerequisites. The dev profile uses Hibernate validation. |
| Browser blocks API requests | Match the frontend origin to Spring CORS configuration and confirm `VITE_API_BASE_URL`. Restart Vite after local env changes. |
| AI authentication or connection error | Verify the same service token is present in both processes and check loopback service availability. |
| Prediction returns `MODEL_NOT_READY` | This is the expected behavior with trained model activation disabled. |
| Demo dependency check fails | Confirm the Windows client, Maven wrapper distribution, Python virtual environment and frontend packages are installed. |
