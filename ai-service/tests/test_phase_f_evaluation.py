import csv,io
import numpy as np
import pytest
from datetime import date,timedelta
from app.data.evaluation import load_test, compare, improvement, evaluate
from app.data.features import FIELDS, FEATURES

def fixture():
    rows=[]
    for i in range(25):
        d=date(2025,7,7)+timedelta(weeks=i)
        for j in range(48):
            r=dict.fromkeys(FIELDS,'1'); r.update(week_start=d.isoformat(),city_key=str(j),blood_group='A',component='RBC',year=d.year,month=d.month,quarter=(d.month-1)//3+1,week_of_year=d.isocalendar().week,split='test',data_source='SYNTHETIC_RANDOM_FIXTURE',dataset_version='synthetic-v1',is_synthetic='true',real_training_eligible='false'); rows.append(r)
    return rows

def encode(rows):
    s=io.StringIO(); w=csv.DictWriter(s,fieldnames=FIELDS); w.writeheader(); w.writerows(rows); return s.getvalue().encode()

REPORT=dict(split_counts={'test':1200},test_start='2025-07-07',cutoff_exclusive='2026-01-05')
def test_panel():
    rows,x,y=load_test(encode(fixture()),REPORT); assert x.shape==(1200,len(FEATURES)) and y.shape==(1200,)
@pytest.mark.parametrize('field,value',[('split','train'),('is_synthetic','false'),('real_training_eligible','true'),('week_start','2025-06-30'),('lag_1','nan'),('target_units','-1'),('year','2024'),('dataset_version','real'),('rolling_mean_4','-1')])
def test_invalid(field,value):
    rows=fixture(); rows[0][field]=value
    with pytest.raises(ValueError): load_test(encode(rows),REPORT)
def test_duplicate():
    rows=fixture(); rows[0]=rows[1]
    with pytest.raises(ValueError): load_test(encode(rows),REPORT)
def test_metrics():
    m=compare(np.array([0,2]),np.array([1,1])); assert m['mae']==1 and m['rmse']==1 and m['bias_units']==0 and m['wape_percent']==100
    assert compare(np.array([0]),np.array([1]))['wape_percent'] is None
    assert improvement(0,1) is None and improvement(2,1)==50

def test_no_overwrite(tmp_path):
    with pytest.raises(ValueError): evaluate(tmp_path,tmp_path,tmp_path)
