import csv,json
import numpy as np
import pytest
from app.data.training import metrics,load_split,train,FEATURES,KEYS,candidates

def test_metrics():
    assert metrics([1,3],[2,1])==pytest.approx(dict(mae=1.5,rmse=np.sqrt(2.5),wape_percent=75,bias_units=-.5))
def test_zero_wape(): assert metrics([0],[1])['wape_percent'] is None
@pytest.mark.parametrize('p',[[float('nan')],[1,2]])
def test_bad_predictions(p):
    with pytest.raises(ValueError): metrics([1],p)
@pytest.fixture
def fixture(tmp_path):
    report=dict(is_synthetic=True,real_training_eligible=False,feature_columns=FEATURES,forecast_horizon_weeks=1,evaluation_protocol='rolling one-step with observed prior weeks',validation_start='2025-01-06',test_start='2025-07-07',cutoff_exclusive='2026-01-05',split_counts={'train':2,'validation':2})
    (tmp_path/'feature_report.json').write_text(json.dumps(report))
    for split,d in [('train','2024-12-30'),('validation','2025-01-06')]:
        rows=[dict(**{k:1 for k in FEATURES},week_start=d,target_units=i,split=split,is_synthetic='true',real_training_eligible='false',data_source='SYNTHETIC_RANDOM_FIXTURE') for i in [1,2]]
        for i,r in enumerate(rows): r.update(city_key=str(i),blood_group='A_POSITIVE',component='RBC')
        with (tmp_path/f'{split}.csv').open('w',newline='') as f:
            w=csv.DictWriter(f,fieldnames=rows[0]);w.writeheader();w.writerows(rows)
    return tmp_path,report

def test_training_without_test_file(fixture):
    p,r=fixture; out=train(p,p/'out'); assert len(out['validation_metrics'])==6 and not out['test_evaluated'] and not out['production_ready']; assert len(list((p/'out').glob('*.joblib')))==3
@pytest.mark.parametrize('old,new',[('2024-12-30','2025-01-06'),('SYNTHETIC_RANDOM_FIXTURE','REAL'),(',true,',',false,')])
def test_reject_invalid(fixture,old,new):
    p,r=fixture; f=p/'train.csv'; f.write_text(f.read_text().replace(old,new));
    with pytest.raises(ValueError): load_split(f,'train',r)
def test_no_overwrite(fixture):
    p,r=fixture
    with pytest.raises(FileExistsError): train(p,p)
def test_unknown_category():
    x=np.array([['a','b','c']+[1]*14,['d','b','c']+[2]*14],dtype=object)
    for _,m in candidates():
        m.fit(x,[1,2]); assert np.isfinite(m.predict([['z','b','c']+[1]*14])).all()
