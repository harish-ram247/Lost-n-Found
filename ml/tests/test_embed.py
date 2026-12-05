"""The /embed endpoint with the real model (decision 0026). Downloads it once (about 90 MB); CI caches it."""

import math

import pytest
from fastapi.testclient import TestClient

from app.main import DEFAULT_MODEL, MAX_BATCH, app


@pytest.fixture(scope="module")
def client():
    with TestClient(app) as c:  # `with` runs the start-up that loads the model
        yield c


def _cosine(a, b):
    dot = sum(x * y for x, y in zip(a, b))
    return dot / (math.sqrt(sum(x * x for x in a)) * math.sqrt(sum(y * y for y in b)))


def test_returns_one_384_number_vector_per_text_tagged_with_the_model(client):
    r = client.post("/embed", json={"texts": ["Black wallet", "Blue Milton bottle"]})
    assert r.status_code == 200
    body = r.json()
    assert body["model"] == DEFAULT_MODEL
    assert body["dimensions"] == 384
    assert [len(v) for v in body["vectors"]] == [384, 384]


def test_similar_meaning_gives_nearby_vectors(client):
    phone, iphone, umbrella = client.post(
        "/embed", json={"texts": ["Phone found in the auditorium", "Lost my iPhone", "Black umbrella"]}
    ).json()["vectors"]
    assert _cosine(iphone, phone) > _cosine(iphone, umbrella)


def test_the_same_text_always_gives_the_same_vector(client):
    a = client.post("/embed", json={"texts": ["Bike keys"]}).json()["vectors"][0]
    b = client.post("/embed", json={"texts": ["Bike keys", "Other text"]}).json()["vectors"][0]
    assert a == pytest.approx(b, abs=1e-5)  # batching doesn't change the answer


@pytest.mark.parametrize("texts", [[], [""], ["   "], ["x" * 2001], ["ok"] * (MAX_BATCH + 1)])
def test_rejects_empty_oversized_and_too_many_texts(client, texts):
    assert client.post("/embed", json={"texts": texts}).status_code == 422
