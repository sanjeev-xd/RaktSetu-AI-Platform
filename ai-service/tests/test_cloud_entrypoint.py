import pytest
from fastapi.testclient import TestClient
from app import cloud


@pytest.mark.parametrize("name,value", [
    ("PORT", "0"), ("PORT", "65536"), ("PORT", "x"),
    ("RAKTSETU_AI_SERVICE_TOKEN", ""), ("RAKTSETU_AI_SERVICE_TOKEN", "short"),
    ("RAKTSETU_AI_DEMO_DOCS", "true"), ("RAKTSETU_AI_SYNTHETIC_ROUTES", "false"),
])
def test_bad_settings_stop_before_binding(monkeypatch, name, value):
    monkeypatch.setenv("RAKTSETU_AI_SERVICE_TOKEN", "x" * 43)
    monkeypatch.setenv(name, value)
    monkeypatch.setattr(cloud.uvicorn, "run", lambda *a, **k: pytest.fail("unexpected bind"))
    with pytest.raises(SystemExit):
        cloud.main()


def test_cloud_port_and_fixture_boundary(monkeypatch):
    token = "x" * 43
    monkeypatch.setenv("RAKTSETU_AI_SERVICE_TOKEN", token)
    monkeypatch.setenv("PORT", "18091")
    seen = {}

    def inspect(app, **kwargs):
        seen.update(kwargs)
        with TestClient(app) as client:
            assert client.get("/healthz").status_code == 200
            for path in ("/docs", "/redoc", "/openapi.json"):
                assert client.get(path).status_code == 404
            assert client.get("/api/v1/readyz").status_code == 401
            headers = {"X-Service-Token": token}
            response = client.get("/api/v1/readyz", headers=headers)
            assert response.status_code == 200
            assert response.json() == dict(fixture_ready=True, fixture="synthetic-v1",
                                           is_synthetic=True, model_activated=False, production_ready=False)
            assert client.get("/v1/model-info", headers=headers).json()["readiness"] == "MODEL_NOT_READY"

    monkeypatch.setattr(cloud.uvicorn, "run", inspect)
    cloud.main()
    assert seen["host"] == "0.0.0.0" and seen["port"] == 18091
    assert seen["workers"] == 1 and not seen["access_log"]


def test_pilot_policy(monkeypatch):
    token = "p" * 43
    monkeypatch.setenv("RAKTSETU_AI_SERVICE_TOKEN", token)
    monkeypatch.setenv("RAKTSETU_DEPLOYMENT_MODE", "pilot")
    monkeypatch.setattr(cloud.uvicorn, "run", lambda *a, **k: pytest.fail("unexpected bind"))
    settings = {"RAKTSETU_AI_POLICY": "synthetic-only", "RAKTSETU_MODEL_ACTIVATION": "false",
                "RAKTSETU_OPERATIONAL_TRAINING": "false"}
    for key, value in settings.items():
        monkeypatch.setenv(key, value)
    for key, value in settings.items():
        monkeypatch.setenv(key, "true")
        with pytest.raises(SystemExit, match=key):
            cloud.main()
        monkeypatch.setenv(key, value)
    apps = []
    monkeypatch.setattr(cloud.uvicorn, "run", lambda app, **kwargs: apps.append(app))
    cloud.main()
    headers = {"X-Service-Token": token}
    body = dict(fixture="synthetic-v1", is_synthetic=True, real_training_eligible=False, production_ready=False)
    with TestClient(apps[0]) as client:
        assert client.get("/healthz").status_code == 200
        for path in ("/docs", "/redoc", "/openapi.json", "/v1/model-info"):
            assert client.get(path, headers=headers).status_code == 404
        assert client.post("/v1/predictions/donor-response", headers=headers).status_code == 404
        for path in ("readyz", "capabilities", "inventory/assess", "shortage/assess", "donors/recommend"):
            url = "/api/v1/" + path
            method = "POST" if "/" in path else "GET"
            assert client.request(method, url).status_code == 401
            if method == "POST":
                bad = client.post(url, headers=headers, json=dict(body, donor="test-record"))
                assert bad.status_code == 422 and "test-record" not in bad.text
            result = client.request(method, url, headers=headers, json=body if method == "POST" else None)
            assert result.status_code == 200
            assert result.headers["X-RaktSetu-AI-Mode"] == "pilot-synthetic-v1"
            assert result.json()["production_ready"] is False
