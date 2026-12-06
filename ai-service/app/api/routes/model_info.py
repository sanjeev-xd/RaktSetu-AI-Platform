from fastapi import APIRouter, Depends

from app.schemas.common import ModelInfoResponse
from app.security.service_auth import require_service_auth

router = APIRouter(
    prefix="/v1",
    dependencies=[Depends(require_service_auth)],
)


@router.get("/model-info", response_model=ModelInfoResponse)
async def model_info() -> ModelInfoResponse:
    return ModelInfoResponse(
        model_type="DONOR_RESPONSE",
        feature_schema_version=1,
        readiness="MODEL_NOT_READY",
        model_version=None,
    )
