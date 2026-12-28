"""Explicit local demo entry point with Swagger and OpenAPI."""
from app.fixture_api import create_app as fixture_app


def create_app():
    return fixture_app(demo_docs=True)


app = create_app()
