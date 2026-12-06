import pytest
from fastapi.testclient import TestClient
from app.phase_i import create_app

HEAD={'X-Service-Token':'test-phase-i'}
BODY={'fixture':'synthetic-v1','is_synthetic':True,'real_training_eligible':False,'production_ready':False}
PATHS=['/api/v1/'+p for p in ('shortage/assess','inventory/assess','donors/recommend')]
@pytest.fixture
def demo(monkeypatch):
    monkeypatch.setenv('RAKTSETU_AI_SERVICE_TOKEN','test-phase-i')
    return TestClient(create_app())

@pytest.mark.parametrize('path',PATHS)
def test_success(demo,path):
    r=demo.post(path,json=BODY,headers=HEAD); assert r.status_code==200,r.text
    d=r.json(); assert len(d['assessments'])==4
    assert d['is_synthetic'] and d['clinical_review_required']
    for k in ('real_training_eligible','production_ready','operational_alerts_allowed','donor_notifications_allowed','clinical_authorization','inventory_allocation_allowed'): assert d[k] is False
    assert d['assessments'][0]['risk']=='CRITICAL'

@pytest.mark.parametrize('path',PATHS)
def test_auth(demo,path):
    assert demo.post(path,json=BODY).status_code==401

@pytest.mark.parametrize('change',[{'is_synthetic':False},{'production_ready':True},{'real_training_eligible':True},{'fixture':'real'},{'donors':[{'name':'private'}]}])
def test_reject(demo,change):
    r=demo.post(PATHS[2],json=BODY|change,headers=HEAD); assert r.status_code==422; assert 'private' not in r.text

def test_donors(demo):
    rows=demo.post(PATHS[2],json=BODY,headers=HEAD).json()['assessments']; assert [len(r['simulated_outreach']) for r in rows]==[1,1,0,0]
    assert all(c['clinical_eligibility']=='NOT_DETERMINED' for r in rows for c in r['simulated_outreach'])

def test_inventory(demo):
    rows=demo.post(PATHS[1],json=BODY,headers=HEAD).json()['assessments']; assert [r['replenishment_review_units'] for r in rows]==[70,40,15,0]

def test_docs(demo):
    assert demo.get('/docs').status_code==200
    assert all(p in demo.get('/openapi.json').json()['paths'] for p in PATHS)

def test_capabilities(demo):
    assert demo.get('/api/v1/capabilities').status_code==401
    assert demo.get('/api/v1/capabilities',headers=HEAD).json()['model_activated'] is False

def test_legacy(demo):
    assert demo.get('/healthz').json()=={'status':'UP'}
    assert demo.get('/v1/model-info',headers=HEAD).json()['readiness']=='MODEL_NOT_READY'

def test_missing_token(demo,monkeypatch):
    monkeypatch.delenv('RAKTSETU_AI_SERVICE_TOKEN'); assert demo.post(PATHS[0],json=BODY,headers=HEAD).status_code==503

@pytest.mark.parametrize('change',[{'is_synthetic':1},{'production_ready':0},{'is_synthetic':'true'}])
def test_strict_flags(demo,change):
    assert demo.post(PATHS[0],json=BODY|change,headers=HEAD).status_code==422
