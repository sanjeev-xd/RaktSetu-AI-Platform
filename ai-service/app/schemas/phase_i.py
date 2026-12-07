from typing import Literal
from pydantic import BaseModel, ConfigDict, Field, field_validator

class Strict(BaseModel):
    model_config = ConfigDict(extra='forbid', strict=True)

class DemoRequest(Strict):
    fixture: Literal['synthetic-v1']
    is_synthetic: Literal[True]
    real_training_eligible: Literal[False]
    production_ready: Literal[False]

    @field_validator("is_synthetic", "real_training_eligible", "production_ready", mode="before")
    @classmethod
    def boolean_only(cls, value):
        if type(value) is not bool:
            raise ValueError("Boolean required")
        return value

class Safety(Strict):
    is_synthetic: Literal[True] = True
    real_training_eligible: Literal[False] = False
    production_ready: Literal[False] = False
    operational_alerts_allowed: Literal[False] = False
    donor_notifications_allowed: Literal[False] = False
    clinical_review_required: Literal[True] = True
    clinical_authorization: Literal[False] = False
    inventory_allocation_allowed: Literal[False] = False

class Assessment(Strict):
    city_key: str
    blood_group: str
    component: str
    week_start: str
    risk: Literal['LOW','MEDIUM','HIGH','CRITICAL']
    priority_rank: int
    forecast_units: float
    usable_units: int
    shortage_units: float
    reasons: list[str]

class FefoLot(Strict):
    lot_id: str = Field(pattern=r'^(exp|fixture)-[0-9]+$')
    units: int = Field(gt=0)
    expiry_date: str = Field(pattern=r'^\d{4}-\d{2}-\d{2}$')
    status: Literal['AVAILABLE']


class InventoryAssessment(Assessment):
    expired_units: int
    expiring_units: int
    unavailable_units: int
    safety_stock_units: int
    potential_wastage_units: int
    replenishment_review_units: int
    fefo_review_queue: list[FefoLot]
    recommendation_reasons: list[str]

class Candidate(Strict):
    donor_id: str = Field(pattern=r'^fixture-donor-[0-9]+$')
    rank: int
    reasons: list[str]
    clinical_eligibility: Literal['NOT_DETERMINED']

class DonorAssessment(Assessment):
    simulated_outreach: list[Candidate]

class Envelope(Safety):
    api_version: Literal['v1'] = 'v1'
    fixture: Literal['synthetic-v1'] = 'synthetic-v1'

class ShortageResponse(Envelope):
    assessments: list[Assessment]

class InventoryResponse(Envelope):
    assessments: list[InventoryAssessment]

class DonorResponse(Envelope):
    assessments: list[DonorAssessment]

class Capabilities(Envelope):
    endpoints: list[str]
    model_activated: Literal[False] = False
