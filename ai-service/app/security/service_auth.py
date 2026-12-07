import hmac
from typing import Annotated

from fastapi import Header, HTTPException, status

from app.config import get_settings


async def require_service_auth(
    supplied_token: Annotated[str | None, Header(alias="X-Service-Token")] = None,
) -> None:
    configured_token = get_settings().service_token
    if configured_token is None:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail={
                "code": "SERVICE_AUTH_NOT_CONFIGURED",
                "message": "Service authentication is not configured.",
            },
        )

    if supplied_token is None or not hmac.compare_digest(
        supplied_token.encode("utf-8"), configured_token.encode("utf-8")
    ):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail={
                "code": "UNAUTHORIZED",
                "message": "Valid service credentials are required.",
            },
        )
