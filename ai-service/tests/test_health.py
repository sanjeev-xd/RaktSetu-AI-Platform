def test_healthz_is_public_and_reports_process_liveness(client):
    response = client.get("/healthz")

    assert response.status_code == 200
    assert response.json() == {"status": "UP"}
