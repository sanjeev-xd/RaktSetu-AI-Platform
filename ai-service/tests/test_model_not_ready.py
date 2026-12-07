from tests.test_prediction_validation import VALID_FEATURES


def test_valid_prediction_request_returns_model_not_ready(client):
    response = client.post(
        "/v1/predictions/donor-response",
        json=VALID_FEATURES,
        headers={"X-Service-Token": "test-only-secret-for-api-tests"},
    )

    assert response.status_code == 503
    assert response.json() == {
        "error": {
            "code": "MODEL_NOT_READY",
            "message": "No trained donor-response model is available.",
        }
    }
    assert "prediction" not in response.json()
    assert "score" not in response.json()
