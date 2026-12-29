# Phase 16 — Controlled pilot AI boundary

The public pilot page and Java startup remain locked. These instructions describe
the candidate configuration for review. Keep the live synthetic demo separate.

## Pilot configuration

| Setting | Required value |
| --- | --- |
| RAKTSETU_DEPLOYMENT_MODE | pilot |
| RAKTSETU_AI_POLICY | synthetic-only |
| RAKTSETU_MODEL_ACTIVATION | false |
| RAKTSETU_OPERATIONAL_TRAINING | false |
| RAKTSETU_AI_SERVICE_TOKEN | Pilot-only random secret shared by Java and Python, 32 or more printable non-space ASCII characters |
| RAKTSETU_AI_SERVICE_BASEURL | Java only, dedicated HTTPS origin for pilot Python |
| RAKTSETU_AI_DEMO_DOCS | Python only, false |
| RAKTSETU_AI_SYNTHETIC_ROUTES | Python only, true |

Use the pilot Spring profile for Java and app.cloud for Python. Omitting the
deployment mode on Python selects the existing synthetic demo. Never share
the pilot token with the demo, browser or logs. Python needs no database access.

## Data flow

1. Admins may browse AI records. Pilot writes under /api/admin/ai are denied
   except the three fixed synthetic assessment actions. Registry activation
   also fails at the service layer. The pilot database plan denies prediction
   log inserts alongside the existing model and training restrictions.
2. Java sends its own fixed synthetic-v1 request to Python. No participant
   fields are taken from the browser for these assessments. The pilot client
   permits GET readyz and capabilities and POST shortage/assess,
   inventory/assess and donors/recommend under /api/v1.
3. Python requires X-Service-Token and rejects extra fixture fields. Its
   pilot app excludes legacy AI03 routes and API docs. Public /healthz
   reports liveness only. Successful AI10 responses must carry
   X-RaktSetu-AI-Mode equal to pilot-synthetic-v1. This detects configuration
   mismatches. Authentication and HTTPS remain required.
4. AI10 results remain experimental. No operational alerts, model activation,
   training or clinical decisions follow from them. Preserve local and demo
   entry points. If validation fails, keep the pilot closed and check service
   mode and token pairing without falling back to the demo.

## Local checks

From the repository root on Windows with dependencies already installed,
run the following checks separately.

- `ai-service\.venv\Scripts\python.exe -B ai-service/verify_pilot.py` runs
  the Java transport tests with an ephemeral loopback server and token.
- `python -B database/pilot/rehearse_pilot.py --workflows` exercises the
  current plan on disposable PostgreSQL. The draft 002_security.sql digest
  changed. Do not replay the plan on an existing database.
- From backend run `mvnw.cmd -o "-Dtest=Ai*Test,FixtureStatusTest,PythonAiClientTest,PilotInvitationTest,DeploymentGateTest" test`.
- From ai-service run the cloud entrypoint and fixture tests with pytest.
- From frontend run `npm test` and verify pilot and cloud builds independently.

Before release, verify deployed HTTPS, origin restrictions, user roles,
authenticated assessment responses, failure handling and free-tier resource
usage. The local tests do not establish live readiness.
