# RaktSetu AI • Container guide

This is packaging work. Do not publish these images yet. The Phase 7 server-side synthetic demo controls, cloud validation and release approval are still pending.

|Render service|Root directory / build context|Dockerfile relative to root|Liveness|
|---|---|---|---|
|Java 21 backend|backend|./Dockerfile|/api/health|
|Python 3.14 service|ai-service|./Dockerfile|/healthz|

Both use Docker, separate instances and provider PORT (fallback 10000 per container). No Docker command override. Keep auto-deploy off until release approval. Target Singapore and Free only. Frontend belongs on a Render Static Site in a later phase. PostgreSQL belongs on Neon. Neither image creates a database, runs migrations or bootstraps accounts.

## Local verification with a Linux Docker engine

From the repository root, review the changes and run:

```
python -B testing/phase4-container-smoke.py
```

Requires Python 3 and a working local Docker CLI/engine. Builds may download base images and dependencies. No registry push, host port exposure or live database needed. The smoke test builds unique local images and checks numeric non-root users, Java and Devanagari font availability, required configuration rejection, and authenticated fixture endpoints inside a network-isolated Python container. The smoke test leaves the two tagged images available locally. Java connectivity to an isolated PostgreSQL service and real container memory limits need their own checks.

Individual build commands:

```
docker build -t raktsetu-backend:local ./backend
docker build -t raktsetu-ai:local ./ai-service
```

Each Dockerfile assumes its service directory as context. The deny-by-default .dockerignore files allow only required sources and build metadata. Do not pass credentials as build arguments. Never copy local backups, environment files, databases or history into the image. Java uses Maven 3.9.9 in the build stage and a Temurin JRE with fontconfig, FreeType, DejaVu and Noto Core in the final stage. The build checks Hindi font discovery. Python uses a locked uv environment and runs directly under the virtual environment interpreter with one worker. Offline training dependencies are separate from the FastAPI runtime.

## Runtime settings for later deployment

- Set RAKTSETU_AI_SERVICE_TOKEN identically in the two private service environments. Generate at least 32 random bytes encoded as a URL-safe single-line token. No browser token, logging or committed values. A length check is not an entropy check.
- Python uses app.cloud and the docs-free shared factory. RAKTSETU_AI_SYNTHETIC_ROUTES defaults to true and RAKTSETU_AI_DEMO_DOCS defaults to false. Invalid switches fail startup. GET /api/v1/readyz requires X-Service-Token. Check synthetic-v1 and inactive model before accepting the service. Do not use authenticated readiness as a public health check. AI03 remains MODEL_NOT_READY. No PostgreSQL credentials or JWT signing material in Python.
- Java uses a container-only entrypoint, prod profile and schema validation. Provide a bare DB_URL of the form jdbc:postgresql://<approved-direct-host>/raktsetu_demo, DB_USERNAME=raktsetu_persistent_app and a private DB_PASSWORD. No JDBC URL options or embedded credentials. The launcher supplies verify-full and a readable CA bundle through Hikari driver properties. NEON_CA_FILE defaults to /etc/ssl/certs/ca-certificates.crt. Confirm the actual endpoint, CA chain and TLS behavior before release. Never override via SPRING_DATASOURCE_URL, SPRING_APPLICATION_JSON or other alternate datasource properties.
- Set APP_CORS_ALLOWED_ORIGINS to one exact HTTPS frontend origin and RAKTSETU_AI_SERVICE_BASEURL to one exact HTTPS Python origin. Use DNS hostnames, no path, wildcard, port suffix or trailing slash. Java adds the service route paths. Set JWT_SECRET_BASE64, APP_ASSISTANCE_CONTACT_KEY and APP_ASSISTANCE_TRACKING_KEYS independently using the Phase 1 key formats. Keep keys stable across restarts. Tracking version defaults to 1.
- Java explicitly enables the experimental admin controller, certificates and assistance as in Persistent Mode. No automatic points, benefits or reminder policy changes. Public access is unsafe until later synthetic-only input controls pass. The local Windows launchers, default Java port 1477 and app.phase_i local documentation workflow stay separate.
- Phase 3 database/cloud/neon.properties is outside this build context. It is not auto-loaded. The launcher provides TLS settings directly. Preserve restricted runtime grants and managed secrets. Keep health checks separate from database and AI readiness.
- Before a future remote build, review that all required new files are included in the intended release snapshot. No paid plan, keep-alive worker or additional hosted provider is required for this design.

## Phase 5 local resource checks

Run on a trusted Linux Docker host with cgroup v2, Python 3, OpenSSL and the repository available locally. Use the local Docker socket as root in the dedicated WSL distribution. Docker Desktop remote engines cannot supply the host cgroup files. Run without Python optimization so checks remain active.

```sh
docker build -t rs5-api backend
docker build -t rs5-ai ai-service
docker pull postgres:18-alpine
python3 -u testing/phase5-resources.py rs5-api rs5-ai
```

The test uses an internal network, generated credentials, temporary TLS and a tmpfs PostgreSQL cluster. It creates a synthetic PDF in the working directory. No live DB URL is accepted. The API and AI containers each have 512,000,000 bytes, no swap and 0.1 CPU. The PostgreSQL container is separate. Compare memory.current and cumulative memory.peak, including file cache. The local network does not simulate Neon wake time or remote HTTPS. Timing begins after Docker starts each container.

Java uses a 192 MiB heap maximum, Serial GC, level 1 compilation, 12 Tomcat threads and up to three database connections with zero minimum idle. The AI process uses one worker and single-threaded numerical libraries. Keep offline requirements out of the serving image. For an isolated dependency check, build a separate python:3.14-slim image with pip install --only-binary=:all: -r phase-e-requirements.txt from ai-service. Import sklearn.ensemble, numpy, scipy, joblib and threadpoolctl with the same CPU and memory limits, networking off and one OpenBLAS and OpenMP thread. This measures imports only.

