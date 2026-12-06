from typing import Literal

from pydantic import BaseModel, ConfigDict


class StrictResponse(BaseModel):
    model_config = ConfigDict(strict=True, extra="forbid")


class HealthResponse(StrictResponse):
    status: Literal["UP"]


class ModelInfoResponse(StrictResponse):
    model_type: Literal["DONOR_RESPONSE"]
    feature_schema_version: Literal[1]
    readiness: Literal["MODEL_NOT_READY"]
    model_version: None
