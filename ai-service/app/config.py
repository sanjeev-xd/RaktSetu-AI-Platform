import os
from dataclasses import dataclass


@dataclass(frozen=True)
class Settings:
    service_token: str | None


def get_settings() -> Settings:
    token = os.environ.get("RAKTSETU_AI_SERVICE_TOKEN")
    if token is not None:
        token = token.strip()
    return Settings(service_token=token or None)
