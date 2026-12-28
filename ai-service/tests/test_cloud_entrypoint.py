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
