"""Synthetic planning only; never determines clinical eligibility or allocation."""
from datetime import timedelta
from math import ceil
from app.data.shortage import assess_batch, exact, require, day, FLAGS

SAFETY = dict(**FLAGS, donor_notifications_allowed=False, clinical_review_required=True, clinical_authorization=False, inventory_allocation_allowed=False)
GROUPS = {f'{g}_{s}' for g in ('A','B','AB','O') for s in ('POSITIVE','NEGATIVE')}

def compatibility(donor, recipient, component):
    require(donor in GROUPS and recipient in GROUPS, 'Unknown group')
    require(component in ('RBC','PLASMA','PLATELETS'), 'Unknown component')
    d, ds = donor.split('_'); r, rs = recipient.split('_')
    antigens = {'O':set(), 'A':{'A'}, 'B':{'B'}, 'AB':{'A','B'}}
    if component == 'PLATELETS':
        return 'REVIEW_REQUIRED'  # no automatic platelet compatibility determination
    match = (antigens[d] <= antigens[r] and (ds == 'NEGATIVE' or rs == 'POSITIVE')) if component == 'RBC' else antigens[r] <= antigens[d]
    return 'PRELIMINARY_MATCH' if match else 'NOT_MATCHED_BY_FIXTURE_RULE'

def screen(donor):
    exact(donor, ('donor_id','city_key','blood_group','consent','available','review_status'))
    require(type(donor['donor_id']) is str and donor['donor_id'].startswith('fixture-'), 'Synthetic donor ID required')
    require(type(donor['city_key']) is str and bool(donor['city_key']), 'Invalid city')
    require(donor['blood_group'] in GROUPS, 'Unknown group')
    require(type(donor['consent']) is bool and type(donor['available']) is bool, 'Boolean required')
    require(donor['review_status'] in ('PENDING','DEFERRED','FIXTURE_REVIEWED'), 'Invalid review status')
    reasons=[]
    if not donor['consent']: reasons.append('No simulated outreach consent')
    if not donor['available']: reasons.append('Not available in fixture')
    if donor['review_status'] != 'FIXTURE_REVIEWED': reasons.append('Screening review missing or deferred')
    return {'candidate_for_simulation':not reasons, 'clinical_eligibility':'NOT_DETERMINED', 'reasons':reasons}

def run_scenario(payload):
    exact(payload, ('source','shortage_input','donors'))
    require(payload['source']=='SYNTHETIC_INVENTORY_DONOR_FIXTURE', 'Synthetic fixture only')
    report=assess_batch(payload['shortage_input'])
    require(type(payload['donors']) is list, 'Donors must be list')
    donors=payload['donors']; screened=[screen(d) for d in donors]
    require(len({d['donor_id'] for d in donors})==len(donors), 'Duplicate donor')
    scenarios=payload['shortage_input']['scenarios']; results=[]; used=set()
    for a in report['assessments']:
        s=next(s for s in scenarios if all(s[k]==a[k] for k in ('city_key','blood_group','component','week_start')))
        start=day(s['week_start']); end=start+timedelta(days=7)
        fefo=sorted([dict(l) for l in s['lots'] if l['status']=='AVAILABLE' and l['units']>0 and day(l['expiry_date'])>start],key=lambda l:(l['expiry_date'],l['lot_id']))
        candidates=[]
        if a['shortage_units']>0:
            for d, screening in zip(donors,screened):
                if d['donor_id'] in used or not screening['candidate_for_simulation'] or d['city_key']!=a['city_key']: continue
                # Exact group only for outreach simulation; no substitution or component collection authorization.
                if d['blood_group']!=a['blood_group'] or compatibility(d['blood_group'],a['blood_group'],a['component'])!='PRELIMINARY_MATCH': continue
                candidates.append({'donor_id':d['donor_id'],'reasons':['Same city and exact blood group','Fixture consent, availability and review recorded'],'clinical_eligibility':'NOT_DETERMINED'})
        candidates.sort(key=lambda d:d['donor_id'])
        candidates=candidates[:ceil(a['shortage_units'])]
        for i,c in enumerate(candidates,1): c['rank']=i; used.add(c['donor_id'])
        results.append(dict(a, **{k:v for k,v in SAFETY.items() if k not in a}, fefo_review_queue=fefo, potential_wastage_units=sum(l['units'] for l in fefo if day(l['expiry_date'])<end), replenishment_review_units=ceil(a['reserve_inclusive_gap_units']), simulated_outreach=candidates, recommendation_reasons=['FEFO queue is for review only, not allocation','Near-expiry available stock is potential exposure, not predicted waste','Replenishment uses Phase G conservative stock gap; donor candidates do not offset it']))
    return dict(**SAFETY, source=payload['source'], risk_counts=report['risk_counts'], assessments=results, donor_screening=[dict(donor_id=d['donor_id'],**s) for d,s in zip(donors,screened)])
