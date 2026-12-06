from datetime import date, timedelta
import pytest
from app.data.features import build_features, FEATURES

START = date(2023,1,2)
def day(n): return START + timedelta(weeks=n)
def rows():
    return [dict(week_start=day(n).isoformat(), city_key='BHOPAL', blood_group='A_POSITIVE', component='RBC', gross_requested_units=str(n), coverage_status='COMPLETE', data_source='SYNTHETIC_RANDOM_FIXTURE', dataset_version='test', is_synthetic='true', eligible_for_synthetic_testing='true') for n in range(100)]
def build(r): return build_features(r,day(70),day(85),day(100))
def test_counts():
    out, report=build(rows()); assert len(out)==48; assert report['split_counts']=={'train':18,'validation':15,'test':15}
def test_lags():
    r=build(rows())[0][0]; assert r['lag_1']==51 and r['lag_52']==0 and r['target_units']==52
def test_rolling():
    r=build(rows())[0][0]; assert r['rolling_mean_4']==49.5 and r['rolling_mean_12']==45.5 and r['rolling_std_4']==pytest.approx(1.11803398875) and r['trend_4']==3
def test_no_target_leakage():
    a=rows(); before=build(a)[0][0]; a[52]['gross_requested_units']='999'; after=build(a)[0][0]; assert all(before[k]==after[k] for k in FEATURES); assert after['target_units']==999
def test_future_no_leakage():
    a=rows(); before=build(a)[0][0]; a[99]['gross_requested_units']='999'; assert build(a)[0][0]==before
def test_missing_week():
    a=rows(); del a[51]; assert not any(r['week_start']==day(52).isoformat() for r in build(a)[0])
def test_incomplete():
    a=rows(); a[51]['coverage_status']='INCOMPLETE'; assert not any(r['week_start']==day(52).isoformat() for r in build(a)[0])
def test_real_rejected():
    a=rows(); a[0]['is_synthetic']='false';
    with pytest.raises(ValueError): build(a)
def test_duplicate():
    a=rows(); a.append(a[0]);
    with pytest.raises(ValueError): build(a)
def test_cutoff():
    a=rows(); a[-1]['week_start']=day(100).isoformat();
    with pytest.raises(ValueError): build(a)
def test_series_isolation():
    a=rows(); b=[dict(r,city_key='DELHI',gross_requested_units='1000') for r in a]; out,_=build(a+b); assert all(r['lag_1']==1000 for r in out if r['city_key']=='DELHI')
def test_split_order():
    out,_=build(rows()); assert max(r['week_start'] for r in out if r['split']=='train') < min(r['week_start'] for r in out if r['split']=='validation')
def test_negative():
    a=rows(); a[0]['gross_requested_units']='-1';
    with pytest.raises(ValueError): build(a)
def test_calendar():
    r=build(rows())[0][0]; assert r['month']==1 and r['quarter']==1 and r['year']==2024 and r['week_of_year']==1
