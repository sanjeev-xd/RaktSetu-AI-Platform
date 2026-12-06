"""Offline synthetic scenario assessment; never an operational stock decision."""
from datetime import date, timedelta
from math import ceil, isfinite

FLAGS = dict(is_synthetic=True, real_training_eligible=False, production_ready=False, operational_alerts_allowed=False)
LEVELS = ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')

def require(ok, message):
    if not ok:
        raise ValueError(message)

def number(x):
    require(type(x) in (int, float) and 0 <= x <= 1_000_000_000 and isfinite(x), 'Invalid quantity')
    return x

def day(x):
    require(type(x) is str, 'Date must be ISO string')
    d = date.fromisoformat(x)
    require(d.isoformat() == x, 'Date must be YYYY-MM-DD')
    return d

def exact(obj, keys):
    require(type(obj) is dict and set(obj) == set(keys), 'Unexpected or missing fields')

def assess(scenario, policy):
    exact(scenario, ('city_key','blood_group','component','week_start','forecast_units','lots'))
    key = tuple(scenario[k] for k in ('city_key','blood_group','component'))
    require(all(type(k) is str and k.strip() == k and k for k in key), 'Invalid series')
    require(key[1] in {f'{g}_{s}' for g in ('A','B','AB','O') for s in ('POSITIVE','NEGATIVE')} and key[2] in ('RBC','PLASMA','PLATELETS'), 'Unknown blood group or component')
    start = day(scenario['week_start']); end = start + timedelta(days=7)
    require(start.weekday() == 0, 'Week must start Monday')
    demand = number(scenario['forecast_units'])
    exact(policy, ('reserve_days','critical_shortage_fraction'))
    reserve_days = number(policy['reserve_days']); threshold = number(policy['critical_shortage_fraction'])
    require(reserve_days <= 7 and 0 < threshold <= 1, 'Invalid policy')
    require(type(scenario['lots']) is list, 'Lots must be a list')
    usable = expiring = expired = unavailable = 0; seen = set()
    for lot in scenario['lots']:
        exact(lot, ('lot_id','units','expiry_date','status'))
        lid = lot['lot_id']; require(type(lid) is str and bool(lid.strip()) and lid not in seen, 'Invalid or duplicate lot')
        seen.add(lid); units = number(lot['units']); require(type(units) is int, 'Stock must be whole units')
        expiry = day(lot['expiry_date']); status = lot['status']
        require(status in ('AVAILABLE','RESERVED','QUARANTINED'), 'Unknown lot status')
        if status != 'AVAILABLE': unavailable += units
        elif expiry <= start: expired += units
        elif expiry < end: expiring += units
        else: usable += units
    reserve = ceil(demand * reserve_days / 7)
    shortage = max(0, demand - usable); gap = max(0, demand + reserve - usable)
    fraction = shortage / demand if demand else 0
    if shortage > 0:
        level = 'CRITICAL' if fraction >= threshold else 'HIGH'
        reason = 'Forecast demand exceeds conservative usable stock'
        score = (75 + 25*fraction) if level == 'CRITICAL' else (50 + 24*fraction/threshold)
    elif gap > 0:
        level = 'MEDIUM'; reason = 'Demand covered but reserve target not met'; score = 25 + 24*gap/reserve
    else:
        level = 'LOW'; reason = 'Demand and reserve covered under scenario assumptions'; score = 0
    return dict(zip(('city_key','blood_group','component'),key), **FLAGS, week_start=start.isoformat(), forecast_units=demand, usable_units=usable, expired_units=expired, expiring_units=expiring, unavailable_units=unavailable, total_units=usable+expired+expiring+unavailable, safety_stock_units=reserve, shortage_units=shortage, reserve_inclusive_gap_units=gap, coverage_days=usable*7/demand if demand else None, shortage_fraction=fraction, risk=level, risk_score=score, reasons=[reason, 'All lots expiring before horizon end excluded; no replenishment assumed'], alert_kind='EXPERIMENTAL_SCENARIO_ONLY')

def assess_batch(payload):
    exact(payload, ('is_synthetic','real_training_eligible','production_ready','source','policy','scenarios'))
    require(all(payload[k] is FLAGS[k] for k in ('is_synthetic','real_training_eligible','production_ready')) and payload['source']=='SYNTHETIC_SCENARIO_FIXTURE', 'Synthetic scenarios only')
    require(type(payload['scenarios']) is list and bool(payload['scenarios']), 'Nonempty scenarios required')
    results = [assess(s,payload['policy']) for s in payload['scenarios']]
    keys = [(r['city_key'],r['blood_group'],r['component'],r['week_start']) for r in results]
    require(len(set(keys))==len(keys), 'Duplicate scenario')
    results.sort(key=lambda r: (-LEVELS.index(r['risk']),-r['shortage_units'],-r['reserve_inclusive_gap_units'],-r['risk_score'],r['city_key'],r['blood_group'],r['component'],r['week_start']))
    for i,r in enumerate(results,1): r['priority_rank']=i
    return dict(**FLAGS, source=payload['source'], policy=payload['policy'], scenario_count=len(results), risk_counts={l:sum(r['risk']==l for r in results) for l in LEVELS}, assessments=results)
