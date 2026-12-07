# RaktSetu AI Service

The internal FastAPI service exposes liveness, model metadata, and fixture-based shortage, inventory and donor assessments. The donor-response prediction route reports `MODEL_NOT_READY` while trained model activation is disabled. The HTTP service has no PostgreSQL connection. Separate offline scripts run synthetic experiments. See the [AI methodology](../docs/ai-methodology.md).

## Requirements and setup

- Python 3.14.4
- uv (install using Astral's official uv instructions)

From this directory, create an isolated environment and install the locked dependencies:

    uv sync --locked --group dev

The uv.lock file records exact resolved versions. The API tests use standard httpx with FastAPI TestClient; httpx2 is not used.

## Configuration

Set RAKTSETU_AI_SERVICE_TOKEN to a high-entropy secret shared securely with the calling Spring service. The service fails closed when this value is absent. Do not put a real credential in source control or print it to logs.

The .env.example file contains only a blank secret placeholder. Configuration is read from the process environment. Uvicorn accepts UVICORN_HOST and UVICORN_PORT environment variables; use loopback for local development and private networking for deployment. There is no environment switch that can mark a model ready.

## Run locally

In PowerShell, set a temporary local credential without printing it and bind to loopback:

    $env:RAKTSETU_AI_SERVICE_TOKEN = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
    $env:UVICORN_HOST = "127.0.0.1"
    $env:UVICORN_PORT = "8090"

Then run:

    uv run uvicorn app.phase_i:app --no-access-log

Liveness check:

    Invoke-RestMethod http://127.0.0.1:8090/healthz

The health response reports process liveness only, not model readiness. The /v1/model-info and /v1/predictions/donor-response routes require the X-Service-Token header.

## Tests

Run the complete API test suite:

    uv run pytest

API tests exercise transient request fixtures without PostgreSQL. Offline pipeline tests also exercise synthetic preprocessing, training, evaluation and assessment logic.

## Current prediction behavior

A schema-valid authenticated prediction request returns HTTP 503 with error code MODEL_NOT_READY. No success score, class, or dummy model metadata is returned. Do not treat process health as prediction readiness.
