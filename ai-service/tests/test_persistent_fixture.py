import pytest
from fastapi.testclient import TestClient

from app.main import app as base
from app.persistent import app
from app.phase_i import app as demo

HEAD = {"X-Service-Token": "isolated-test"}
BODY = {"fixture": "synthetic-v1", "is_synthetic": True,
        "real_training_eligible": False, "production_ready": False}


@pytest.fixture
def client(monkeypatch):
    monkeypatch.setenv("RAKTSETU_AI_SERVICE_TOKEN", HEAD["X-Service-Token"])
    return TestClient(app)


def test_separate_entrypoints(client):
    assert TestClient(base).get("/api/v1/readyz", headers=HEAD).status_code == 404
    assert TestClient(demo).get("/docs").status_code == 200
    for path in ("/docs", "/openapi.json", "/redoc"):
        assert client.get(path).status_code == 404
    assert client.get("/healthz").status_code == 200
    assert client.get("/v1/model-info", headers=HEAD).json()["readiness"] == "MODEL_NOT_READY"


@pytest.mark.parametrize("path", ["readyz", "capabilities"])
def test_protected_readiness(client, path, monkeypatch):
    url = "/api/v1/" + path
    assert client.get(url).status_code == 401
    assert client.get(url, headers={"X-Service-Token": "wrong"}).status_code == 401
    data = client.get(url, headers=HEAD).json()
    assert data["model_activated"] is False and data["production_ready"] is False
    assert data["is_synthetic"] is True and data["fixture"] == "synthetic-v1"
    monkeypatch.delenv("RAKTSETU_AI_SERVICE_TOKEN")
    assert client.get(url, headers=HEAD).status_code == 503


@pytest.mark.parametrize("path", ["shortage/assess", "inventory/assess", "donors/recommend"])
def test_only_embedded_fixture(client, path, monkeypatch):
    url = "/api/v1/" + path
    assert client.post(url, json=BODY).status_code == 401
    for change in ({"donor_id": "private-input"}, {"real_training_eligible": True},
                   {"production_ready": True}, {"is_synthetic": False}):
        error = client.post(url, headers=HEAD, json=BODY | change)
        assert error.status_code == 422 and "private-input" not in error.text
    result = client.post(url, headers=HEAD, json=BODY).json()
    monkeypatch.setenv("DB_URL", "invalid://must-not-be-used")
    assert client.post(url, headers=HEAD, json=BODY).json() == result
    assert result == TestClient(demo).post(url, headers=HEAD, json=BODY).json()
    assert result["clinical_review_required"] is True
    for field in ("production_ready", "real_training_eligible", "clinical_authorization",
                  "operational_alerts_allowed", "donor_notifications_allowed", "inventory_allocation_allowed"):
        assert result[field] is False
