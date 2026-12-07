import copy, json
from pathlib import Path
import pytest
from app.data.shortage import assess_batch, assess
from scripts.assess_shortages import run

@pytest.fixture
def payload():
    return json.loads(Path('datasets/synthetic/shortage_scenarios.json').read_text())

def test_levels(payload):
    r=assess_batch(payload); assert [x['risk'] for x in r['assessments']]==['CRITICAL','HIGH','MEDIUM','LOW']

def test_priority(payload):
    assert [x['priority_rank'] for x in assess_batch(payload)['assessments']]==[1,2,3,4]

def test_expiry(payload):
    r=assess_batch(payload)['assessments'][0]; assert r['expiring_units']==10 and r['usable_units']==20 and r['shortage_units']==50

def test_reserve(payload):
    r=assess_batch(payload)['assessments'][2]; assert r['safety_stock_units']==20 and r['reserve_inclusive_gap_units']==15

def test_coverage(payload):
    assert assess_batch(payload)['assessments'][0]['coverage_days']==2

def test_zero_demand(payload):
    s=payload['scenarios'][0]; s['forecast_units']=0; r=assess(s,payload['policy']); assert r['coverage_days'] is None and r['risk']=='LOW'

@pytest.mark.parametrize('field,value',[('is_synthetic',False),('real_training_eligible',True),('production_ready',True),('source','REAL')])
def test_gate(payload,field,value):
    payload[field]=value
    with pytest.raises(ValueError): assess_batch(payload)

@pytest.mark.parametrize('value',[-1,float('nan'),float('inf'),True,'70'])
def test_invalid_demand(payload,value):
    payload['scenarios'][0]['forecast_units']=value
    with pytest.raises(ValueError): assess_batch(payload)

def test_duplicate_lot(payload):
    s=payload['scenarios'][0]; s['lots'].append(copy.deepcopy(s['lots'][0]))
    with pytest.raises(ValueError): assess_batch(payload)

def test_duplicate_scenario(payload):
    payload['scenarios'].append(copy.deepcopy(payload['scenarios'][0]))
    with pytest.raises(ValueError): assess_batch(payload)

def test_reserved_and_expired(payload):
    s=payload['scenarios'][0]; s['lots'][0]['status']='RESERVED'; s['lots'][1]['expiry_date']=s['week_start']; r=assess(s,payload['policy']); assert (r['usable_units'],r['unavailable_units'],r['expired_units'])==(0,100,10)

def test_no_stock(payload):
    s=payload['scenarios'][0]; s['lots']=[]; assert assess(s,payload['policy'])['risk']=='CRITICAL'

def test_output_flags(payload):
    r=assess_batch(payload); assert all(x['is_synthetic'] and not x['production_ready'] and not x['operational_alerts_allowed'] for x in [r,*r['assessments']])

def test_cli_no_overwrite(payload,tmp_path):
    src=tmp_path/'in.json'; dst=tmp_path/'out.json'; src.write_text(json.dumps(payload)); r=run(src,dst); assert len(r['input_sha256'])==64
    with pytest.raises(FileExistsError): run(src,dst)
