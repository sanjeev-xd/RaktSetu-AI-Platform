import pytest
from fastapi.testclient import TestClient

from app.main import create_app


@pytest.fixture
def client(monkeypatch: pytest.MonkeyPatch) -> TestClient:
    monkeypatch.setenv("RAKTSETU_AI_SERVICE_TOKEN", "test-only-secret-for-api-tests")
    with TestClient(create_app()) as test_client:
        yield test_client
