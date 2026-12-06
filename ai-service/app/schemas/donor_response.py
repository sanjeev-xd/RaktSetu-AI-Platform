from typing import Literal

from pydantic import Field, model_validator

from app.schemas.common import StrictResponse


BloodComponent = Literal["RBC", "PLASMA", "PLATELETS"]
RequestUrgency = Literal["ROUTINE", "URGENT", "EMERGENCY"]
CompatibilityCategory = Literal["EXACT", "COMPATIBLE_ALTERNATIVE"]
DistanceBand = Literal[
    "SAME_CITY",
    "LT_10_KM",
    "10_TO_25_KM",
    "25_TO_50_KM",
    "50_TO_100_KM",
    "UNKNOWN",
]


class DonorResponsePredictionRequest(StrictResponse):
    feature_schema_version: Literal[1]
    blood_component: BloodComponent
    request_urgency: RequestUrgency
    requested_units: int = Field(strict=True, gt=0)
    compatibility_category: CompatibilityCategory
    same_city: bool
    distance_band: DistanceBand
    invitation_hour_utc: int = Field(strict=True, ge=0, le=23)
    invitation_day_of_week_iso: int = Field(strict=True, ge=1, le=7)
    prior_accepted_count: int = Field(strict=True, ge=0)
    prior_rejected_count: int = Field(strict=True, ge=0)

    @model_validator(mode="after")
    def city_must_match_distance_band(self) -> "DonorResponsePredictionRequest":
        if self.same_city != (self.distance_band == "SAME_CITY"):
            raise ValueError("same_city must agree with distance_band")
        return self
