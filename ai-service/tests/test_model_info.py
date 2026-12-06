def test_model_info_requires_service_auth(client):
    response = client.get("/v1/model-info")

    assert response.status_code == 401
    assert response.json()["error"]["code"] == "UNAUTHORIZED"


def test_model_info_reports_not_ready_without_model_version(client):
    response = client.get(
        "/v1/model-info",
        headers={"X-Service-Token": "test-only-secret-for-api-tests"},
    )

    assert response.status_code == 200
    assert response.json() == {
        "model_type": "DONOR_RESPONSE",
        "feature_schema_version": 1,
        "readiness": "MODEL_NOT_READY",
        "model_version": None,
    }


def test_missing_configured_service_secret_fails_closed(client, monkeypatch):
    monkeypatch.delenv("RAKTSETU_AI_SERVICE_TOKEN")
    response = client.get(
        "/v1/model-info",
        headers={"X-Service-Token": "test-only-secret-for-api-tests"},
    )

    assert response.status_code == 503
    assert response.json()["error"]["code"] == "SERVICE_AUTH_NOT_CONFIGURED"


def test_wrong_service_secret_is_rejected(client):
    supplied_token = "wrong-test-token-must-not-be-echoed"
    response = client.get(
        "/v1/model-info",
        headers={"X-Service-Token": supplied_token},
    )

    assert response.status_code == 401
    assert response.json()["error"]["code"] == "UNAUTHORIZED"
    assert supplied_token not in response.text
