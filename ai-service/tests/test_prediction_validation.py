import pytest


VALID_FEATURES = {
    "feature_schema_version": 1,
    "blood_component": "RBC",
    "request_urgency": "ROUTINE",
    "requested_units": 1,
    "compatibility_category": "EXACT",
    "same_city": True,
    "distance_band": "SAME_CITY",
    "invitation_hour_utc": 12,
    "invitation_day_of_week_iso": 2,
    "prior_accepted_count": 0,
    "prior_rejected_count": 0,
}


def test_prediction_requires_service_auth(client):
    response = client.post(
        "/v1/predictions/donor-response",
        json=VALID_FEATURES,
    )

    assert response.status_code == 401


@pytest.mark.parametrize(
    "change",
    [
        {"feature_schema_version": 2},
        {"blood_component": "OTHER"},
        {"request_urgency": "ASAP"},
        {"requested_units": 0},
        {"requested_units": "1"},
        {"compatibility_category": "INCOMPATIBLE"},
        {"distance_band": "EXACT_DISTANCE"},
        {"invitation_hour_utc": 24},
        {"invitation_day_of_week_iso": 0},
        {"prior_accepted_count": -1},
        {"prior_rejected_count": -1},
        {"same_city": False},
    ],
)
def test_prediction_rejects_invalid_or_inconsistent_features(client, change):
    payload = {**VALID_FEATURES, **change}
    response = client.post(
        "/v1/predictions/donor-response",
        json=payload,
        headers={"X-Service-Token": "test-only-secret-for-api-tests"},
    )

    assert response.status_code == 422
    assert response.json()["error"]["code"] == "VALIDATION_ERROR"


def test_prediction_rejects_unknown_fields_and_does_not_echo_values(client):
    payload = {**VALID_FEATURES, "email": "private-value-must-not-be-echoed"}
    response = client.post(
        "/v1/predictions/donor-response",
        json=payload,
        headers={"X-Service-Token": "test-only-secret-for-api-tests"},
    )

    assert response.status_code == 422
    assert "private-value-must-not-be-echoed" not in response.text
    assert "email" in response.text


def test_prediction_validation_does_not_echo_invalid_field_values(client):
    payload = {**VALID_FEATURES, "requested_units": "do-not-echo-this"}
    response = client.post(
        "/v1/predictions/donor-response",
        json=payload,
        headers={"X-Service-Token": "test-only-secret-for-api-tests"},
    )

    assert response.status_code == 422
    assert "do-not-echo-this" not in response.text


@pytest.mark.parametrize(
    ("field", "value"),
    [
        ("blood_component", "PLASMA"),
        ("blood_component", "PLATELETS"),
        ("request_urgency", "URGENT"),
        ("request_urgency", "EMERGENCY"),
        ("compatibility_category", "COMPATIBLE_ALTERNATIVE"),
        ("distance_band", "LT_10_KM"),
        ("distance_band", "10_TO_25_KM"),
        ("distance_band", "25_TO_50_KM"),
        ("distance_band", "50_TO_100_KM"),
        ("distance_band", "UNKNOWN"),
    ],
)
def test_supported_contract_enum_values_are_accepted(client, field, value):
    payload = {**VALID_FEATURES, field: value}
    if field == "distance_band":
        payload["same_city"] = False

    response = client.post(
        "/v1/predictions/donor-response",
        json=payload,
        headers={"X-Service-Token": "test-only-secret-for-api-tests"},
    )

    assert response.status_code == 503
    assert response.json()["error"]["code"] == "MODEL_NOT_READY"
