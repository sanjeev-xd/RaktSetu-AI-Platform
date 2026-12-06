"""Offline synthetic-only training. Never opens the reserved test CSV."""
import csv, hashlib, json, math, platform
from datetime import date
from pathlib import Path
import numpy as np
import sklearn
from sklearn.compose import ColumnTransformer
from sklearn.preprocessing import OneHotEncoder, StandardScaler
from sklearn.pipeline import make_pipeline
from sklearn.linear_model import LinearRegression
from sklearn.ensemble import RandomForestRegressor, GradientBoostingRegressor
from .features import FEATURES, KEYS

BASELINES = {'naive':'lag_1','seasonal_naive':'lag_52','moving_average':'rolling_mean_4'}

def load_split(path, split, report):
    raw = path.read_bytes()
    import io
    rows = list(csv.DictReader(io.StringIO(raw.decode('utf-8-sig'))))
    if not rows or len(rows) != report['split_counts'][split]:
        raise ValueError('Unexpected split size')
    x,y,seen = [],[],set()
    for r in rows:
        d = date.fromisoformat(r['week_start'])
        key = (d, *(r[k] for k in KEYS))
        if key in seen or d.weekday() or not all(key[1:]): raise ValueError('Invalid series/week')
        seen.add(key)
        v,t = map(date.fromisoformat,(report['validation_start'],report['test_start']))
        if not (d < v if split=='train' else v <= d < t): raise ValueError('Split date violation')
        if (r['split'],r['is_synthetic'],r['real_training_eligible'],r['data_source']) != (split,'true','false','SYNTHETIC_RANDOM_FIXTURE'): raise ValueError('Synthetic-only split required')
        nums = [float(r[k]) for k in FEATURES if k not in KEYS]
        target = float(r['target_units'])
        if not all(map(math.isfinite,[*nums,target])) or target<0 or not target.is_integer(): raise ValueError('Invalid numeric data')
        x.append([*(r[k] for k in KEYS),*nums]); y.append(target)
    return np.array(x,dtype=object),np.array(y),hashlib.sha256(raw).hexdigest()

def metrics(y,p):
    y,p=np.asarray(y),np.asarray(p)
    if y.shape!=p.shape or not y.size or not np.isfinite(p).all() or not np.isfinite(y).all(): raise ValueError('Invalid predictions')
    e=p-y; total=float(np.abs(y).sum())
    return dict(mae=float(np.abs(e).mean()),rmse=float(np.sqrt(np.mean(e**2))),wape_percent=float(100*np.abs(e).sum()/total) if total else None,bias_units=float(e.mean()))

def candidates():
    for name,model in [('linear_regression',LinearRegression()),('random_forest',RandomForestRegressor(n_estimators=100,min_samples_leaf=3,random_state=42,n_jobs=1)),('gradient_boosting',GradientBoostingRegressor(n_estimators=100,max_depth=3,random_state=42))]:
        pre=ColumnTransformer([('categories',OneHotEncoder(handle_unknown='ignore',sparse_output=False),list(range(3))),('numeric',StandardScaler(),list(range(3,len(FEATURES))))])
        yield name,make_pipeline(pre,model)

def train(source,destination):
    import joblib
    source,destination=Path(source),Path(destination)
    report=json.loads((source/'feature_report.json').read_text(encoding='utf-8'))
    if report.get('is_synthetic') is not True or report.get('real_training_eligible') is not False or report.get('feature_columns')!=FEATURES or report.get('forecast_horizon_weeks')!=1 or report.get('evaluation_protocol')!='rolling one-step with observed prior weeks': raise ValueError('Unexpected feature report')
    if not report['validation_start'] < report['test_start'] < report['cutoff_exclusive']: raise ValueError('Invalid boundaries')
    x,y,th=load_split(source/'train.csv','train',report)
    vx,vy,vh=load_split(source/'validation.csv','validation',report)
    destination.mkdir(parents=True,exist_ok=False)
    scores={}
    artifact_hashes = {}
    for name,col in BASELINES.items():
        scores[name]=metrics(vy,np.maximum(0,vx[:,FEATURES.index(col)].astype(float)))
    for name,model in candidates():
        model.fit(x,y)
        scores[name]=metrics(vy,np.maximum(0,model.predict(vx)))
        artifact = destination / f'{name}.joblib'
        joblib.dump(model, artifact)
        artifact_hashes[artifact.name] = hashlib.sha256(artifact.read_bytes()).hexdigest()
    winner=min(scores,key=lambda n:(scores[n]['mae'],n))
    result=dict(experimental=True, artifact_sha256=artifact_hashes, is_synthetic=True,real_training_eligible=False,production_ready=False,forecast_horizon_weeks=1,evaluation_protocol=report['evaluation_protocol'],selection_metric='mae',winner=winner,validation_metrics=scores,baseline_columns=BASELINES,feature_columns=FEATURES,train_rows=len(y),validation_rows=len(vy),train_sha256=th,validation_sha256=vh,random_seed=42,python=platform.python_version(),sklearn=sklearn.__version__,numpy=np.__version__,test_evaluated=False,prediction_postprocessing='clip to zero; no rounding')
    (destination/'training_report.json').write_text(json.dumps(result,indent=2,allow_nan=False),encoding='utf-8')
    return result
