import json
from fastapi import APIRouter, Depends, HTTPException
from app.security.service_auth import require_service_auth
from app.phase_i_fixture import FIXTURE_JSON
from app.data.shortage import assess_batch
from app.data.inventory_donor import run_scenario
from app.schemas.phase_i import (DemoRequest, Assessment, InventoryAssessment, DonorAssessment, ShortageResponse, InventoryResponse, DonorResponse, Capabilities)

router = APIRouter(prefix='/api/v1', tags=['Synthetic intelligence'], dependencies=[Depends(require_service_auth)])

def project(cls, row):
    return cls.model_validate({k: row[k] for k in cls.model_fields})

def report(inventory):
    try:
        fixture = json.loads(FIXTURE_JSON)
        return run_scenario(fixture) if inventory else assess_batch(fixture['shortage_input'])
    except (ValueError, KeyError, TypeError, OverflowError):
        raise HTTPException(503, detail={'code':'FIXTURE_UNAVAILABLE','message':'Synthetic fixture assessment unavailable.'}) from None

@router.get('/readyz')
def readiness():
    report(False)
    report(True)
    return {
        'fixture_ready': True,
        'fixture': 'synthetic-v1',
        'is_synthetic': True,
        'model_activated': False,
        'production_ready': False,
    }


@router.get('/capabilities', response_model=Capabilities)
def capabilities():
    return Capabilities(endpoints=['/api/v1/shortage/assess','/api/v1/inventory/assess','/api/v1/donors/recommend'])

@router.post('/shortage/assess', response_model=ShortageResponse)
def shortage(request: DemoRequest):
    return ShortageResponse(assessments=[project(Assessment,r) for r in report(False)['assessments']])

@router.post('/inventory/assess', response_model=InventoryResponse)
def inventory(request: DemoRequest):
    return InventoryResponse(assessments=[project(InventoryAssessment,r) for r in report(True)['assessments']])

@router.post('/donors/recommend', response_model=DonorResponse)
def donors(request: DemoRequest):
    return DonorResponse(assessments=[project(DonorAssessment,r) for r in report(True)['assessments']])
