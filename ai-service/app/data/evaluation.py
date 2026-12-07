"""Offline synthetic holdout evaluation with deterministic in-memory training."""
import csv, hashlib, io, json, math, platform
from collections import defaultdict
from datetime import date, timedelta
from pathlib import Path
import numpy as np
import sklearn
from .features import FEATURES, KEYS, FIELDS
from .training import BASELINES, candidates, load_split, metrics

MODELS = ('linear_regression','random_forest','gradient_boosting')
NAMES = (*BASELINES, *MODELS)
FLAGS = dict(is_synthetic=True, real_training_eligible=False, production_ready=False)
PROTOCOL = 'rolling one-step with observed prior weeks'

def require(ok, message):
    if not ok: raise ValueError(message)

def digest(raw): return hashlib.sha256(raw).hexdigest()

def read_rows(raw):
    reader = csv.DictReader(io.StringIO(raw.decode('utf-8-sig'), newline=''))
    require(reader.fieldnames == FIELDS, 'Unexpected CSV schema')
    return list(reader)

def load_test(raw, report):
    rows = read_rows(raw)
    require(len(rows)==report['split_counts']['test']==1200, 'Unexpected test size')
    start, end = map(date.fromisoformat, (report['test_start'],report['cutoff_exclusive']))
    seen=set(); x=[]; y=[]
    for r in rows:
        d=date.fromisoformat(r['week_start']); key=tuple(r[k] for k in KEYS)
        require(start<=d<end and d.weekday()==0 and all(key) and (d,key) not in seen, 'Invalid test week or series')
        seen.add((d,key))
        require((r['split'],r['is_synthetic'],r['real_training_eligible'],r['data_source'],r['dataset_version'])==('test','true','false','SYNTHETIC_RANDOM_FIXTURE','synthetic-v1'), 'Synthetic provenance required')
        nums=[float(r[k]) for k in FEATURES if k not in KEYS]; target=float(r['target_units'])
        require(all(map(math.isfinite,[*nums,target])) and target>=0 and target.is_integer(), 'Invalid numeric data')
        require(all(float(r[k])>=0 for k in FEATURES if k.startswith(('lag_','rolling_'))), 'Negative history')
        require(nums[:4]==[d.year,d.month,(d.month-1)//3+1,d.isocalendar().week], 'Invalid calendar features')
        x.append([*key,*nums]); y.append(target)
    keys={k for _,k in seen}; weeks={start+timedelta(weeks=i) for i in range(25)}
    require(len(keys)==48 and seen=={(d,k) for d in weeks for k in keys}, 'Incomplete test panel')
    return rows,np.array(x,dtype=object),np.array(y)

def compare(y,p):
    return dict(rows=len(y),**metrics(y,p))

def improvement(reference, value): return 100*(reference-value)/reference if reference else None

def evaluate(source, artifacts, destination):
    source,artifacts,destination=map(Path,(source,artifacts,destination))
    require(not destination.exists(), 'Output already exists')
    require(not destination.resolve().is_relative_to(source.resolve()) and not destination.resolve().is_relative_to(artifacts.resolve()), 'Separate output required')
    paths={f'features/{n}':source/n for n in ('feature_report.json','train.csv','validation.csv','test.csv')}
    paths['artifacts/training_report.json'] = artifacts / 'training_report.json'
    raw={k:p.read_bytes() for k,p in paths.items()}; hashes={k:digest(v) for k,v in raw.items()}
    f=json.loads(raw['features/feature_report.json']); t=json.loads(raw['artifacts/training_report.json'])
    require(all(t.get(k) is v for k,v in FLAGS.items()) and t.get('test_evaluated') is False, 'Unsafe training report')
    require(f.get('is_synthetic') is True and f.get('real_training_eligible') is False, 'Unsafe feature report')
    require(all(r.get('feature_columns')==FEATURES and r.get('forecast_horizon_weeks')==1 and r.get('evaluation_protocol')==PROTOCOL for r in (f,t)), 'Feature contract mismatch')
    require(f['split_counts']=={'train':2544,'validation':1248,'test':1200} and (f['validation_start'],f['test_start'],f['cutoff_exclusive'])==('2025-01-06','2025-07-07','2026-01-05'), 'Unexpected split contract')
    require(t['train_rows']==2544 and t['validation_rows']==1248 and t['winner'] in NAMES and t['selection_metric']=='mae' and t['baseline_columns']==BASELINES and t['prediction_postprocessing']=='clip to zero; no rounding', 'Training contract mismatch')
    require(t['sklearn']==sklearn.__version__ and t['numpy']==np.__version__, 'ML version mismatch')
    for s in ('train','validation'):
        require(hashes[f'features/{s}.csv']==t[f'{s}_sha256'], 'Training split hash mismatch')
    val=t['validation_metrics']; require(set(val)==set(NAMES) and all(math.isfinite(v['mae']) and v['mae']>=0 for v in val.values()) and min(val,key=lambda n:(val[n]['mae'],n))==t['winner'], 'Invalid validation selection')
    rows,x,y=load_test(raw['features/test.csv'],f)
    train_x, train_y, train_hash = load_split(source / 'train.csv', 'train', f)
    require(train_hash == hashes['features/train.csv'], 'Training input changed before fit')
    predictions = {
        name: np.maximum(0, x[:, FEATURES.index(column)].astype(float))
        for name, column in BASELINES.items()
    }
    for name, model in candidates():
        model.fit(train_x, train_y)
        predictions[name] = np.maximum(0, model.predict(x))
    scores={n:compare(y,p) for n,p in predictions.items()}
    groups={}
    for field in (*KEYS,'week_start'):
        indices=defaultdict(list)
        for i,r in enumerate(rows): indices[r[field]].append(i)
        groups[field]={k:{n:compare(y[ix],p[ix]) for n,p in predictions.items()} for k,ix in sorted(indices.items())}
    baseline=min(BASELINES,key=lambda n:(scores[n]['mae'],n)); winner=t['winner']
    gain=improvement(scores[baseline]['mae'],scores[winner]['mae'])
    change=improvement(val[winner]['mae'],scores[winner]['mae']); degradation=-change if change is not None else None
    checks={'beats_best_test_baseline':gain is not None and gain>0,'mae_degradation_at_most_20_percent':degradation is not None and degradation<=20}
    result=dict(**FLAGS,test_evaluated=True,selected_model=winner,selection_changed=False,retrained=True,forecast_horizon_weeks=1,evaluation_protocol=PROTOCOL,test_rows=len(y),test_metrics=scores,subgroup_metrics=groups,validation_metrics=val,generalization={n:{'mae_change_units':scores[n]['mae']-val[n]['mae'],'mae_degradation_percent':None if val[n]['mae']==0 else 100*(scores[n]['mae']-val[n]['mae'])/val[n]['mae']} for n in NAMES},baseline_comparison={n:{b:improvement(scores[b]['mae'],scores[n]['mae']) for b in BASELINES} for n in NAMES},best_test_baseline=baseline,experimental_checks=checks,experimental_acceptance=all(checks.values()),input_sha256=hashes,integrity_limit='Train and validation hashes matched the supplied training report. Test and report hashes are recorded for provenance. No serialized models were loaded.',python=platform.python_version(),sklearn=sklearn.__version__,numpy=np.__version__)
    require(all(digest(p.read_bytes())==hashes[k] for k,p in paths.items()), 'Input changed during evaluation')
    destination.mkdir(parents=True,exist_ok=False)
    (destination/'evaluation_report.json').write_text(json.dumps(result,indent=2,allow_nan=False),encoding='utf-8')
    with (destination/'predictions.csv').open('w',newline='',encoding='utf-8') as stream:
        writer=csv.writer(stream); writer.writerow(['week_start',*KEYS,'actual_units','is_synthetic','production_ready',*NAMES])
        for i,r in enumerate(rows): writer.writerow([r['week_start'],*(r[k] for k in KEYS),y[i],'true','false',*(predictions[n][i] for n in NAMES)])
    return result
