from fastapi import APIRouter, Depends, HTTPException, status

from app.schemas.donor_response import DonorResponsePredictionRequest
from app.security.service_auth import require_service_auth

router = APIRouter(
    prefix="/v1/predictions",
    dependencies=[Depends(require_service_auth)],
)


@router.post("/donor-response")
async def predict_donor_response(
    request: DonorResponsePredictionRequest,
) -> None:
    # No trained artifact exists. Never substitute a placeholder prediction.
    raise HTTPException(
        status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
        detail={
            "code": "MODEL_NOT_READY",
            "message": "No trained donor-response model is available.",
        },
    )
