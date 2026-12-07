import json
from pathlib import Path
import pytest
from app.data.inventory_donor import run_scenario, compatibility, screen
from scripts.assess_inventory_donors import run

@pytest.fixture
def payload(): return json.loads(Path('datasets/synthetic/inventory_donor_scenarios.json').read_text())

@pytest.mark.parametrize('d,r,c,expected', [('O_NEGATIVE','AB_POSITIVE','RBC','PRELIMINARY_MATCH'),('A_POSITIVE','O_POSITIVE','RBC','NOT_MATCHED_BY_FIXTURE_RULE'),('O_POSITIVE','O_NEGATIVE','RBC','NOT_MATCHED_BY_FIXTURE_RULE'),('AB_POSITIVE','O_NEGATIVE','PLASMA','PRELIMINARY_MATCH'),('O_NEGATIVE','AB_POSITIVE','PLASMA','NOT_MATCHED_BY_FIXTURE_RULE'),('A_POSITIVE','A_POSITIVE','PLATELETS','REVIEW_REQUIRED')])
def test_compatibility(d,r,c,expected): assert compatibility(d,r,c)==expected

@pytest.mark.parametrize('key,value',[('consent',False),('available',False),('review_status','PENDING'),('review_status','DEFERRED')])
def test_screen(payload,key,value):
    d=payload['donors'][0]; d[key]=value; assert not screen(d)['candidate_for_simulation']; assert screen(d)['clinical_eligibility']=='NOT_DETERMINED'

def test_safety(payload):
    r=run_scenario(payload); assert r['is_synthetic'] and r['clinical_review_required']; assert not any(r[k] for k in ('production_ready','real_training_eligible','operational_alerts_allowed','donor_notifications_allowed','clinical_authorization','inventory_allocation_allowed'))

def test_source(payload):
    payload['source']='REAL'; pytest.raises(ValueError,run_scenario,payload)

def test_nested_source(payload):
    payload['shortage_input']['is_synthetic']=False; pytest.raises(ValueError,run_scenario,payload)

def test_duplicate(payload):
    payload['donors'].append(payload['donors'][0]); pytest.raises(ValueError,run_scenario,payload)

def test_fefo(payload):
    a=run_scenario(payload)['assessments'][0]; assert [l['expiry_date'] for l in a['fefo_review_queue']]==['2026-01-08','2026-01-12']; assert a['potential_wastage_units']==10

def test_expired_reserved(payload):
    s=payload['shortage_input']['scenarios'][3]; s['lots'] += [dict(lot_id='old',units=8,expiry_date='2026-01-05',status='AVAILABLE'),dict(lot_id='held',units=9,expiry_date='2026-01-07',status='RESERVED')]; a=run_scenario(payload)['assessments'][0]; assert a['expired_units']==8 and a['unavailable_units']==9; assert len(a['fefo_review_queue'])==2

def test_replenishment(payload): assert run_scenario(payload)['assessments'][0]['replenishment_review_units']==70

def test_outreach(payload):
    a=run_scenario(payload)['assessments']; assert [len(x['simulated_outreach']) for x in a]==[1,1,0,0]; assert a[0]['simulated_outreach'][0]['donor_id']=='fixture-donor-0'

def test_wrong_city(payload):
    payload['donors'][0]['city_key']='OTHER'; assert not run_scenario(payload)['assessments'][0]['simulated_outreach']

def test_no_overwrite(tmp_path):
    source=Path('datasets/synthetic/inventory_donor_scenarios.json'); dest=tmp_path/'report.json'; run(source,dest); before=dest.read_bytes(); pytest.raises(FileExistsError,run,source,dest); assert dest.read_bytes()==before
