from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)


def test_health_reports_ok():
    response = client.get("/health")

    assert response.status_code == 200
    assert response.json() == {"status": "ok"}


def test_thread_count_is_unset_by_default_and_read_from_the_environment(monkeypatch):
    import pytest

    from app.main import threads

    monkeypatch.delenv("EMBEDDING_THREADS", raising=False)
    assert threads() is None
    monkeypatch.setenv("EMBEDDING_THREADS", "1")
    assert threads() == 1
    monkeypatch.setenv("EMBEDDING_THREADS", "0")
    with pytest.raises(ValueError):
        threads()
