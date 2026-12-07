"""Offline aggregate-only preprocessing; no database or network access."""
import csv
import hashlib
import json
import re
from collections import defaultdict
from datetime import date, timedelta
from pathlib import Path
from statistics import median

FIELDS = ('period_start','city_key','blood_group','component','gross_requested_units','coverage_status','data_source','dataset_version','is_synthetic')
GROUPS = {g+s: g+'_'+word for g in ('A','B','AB','O') for s,word in (('+','POSITIVE'),('-','NEGATIVE'))}
GROUPS.update({v:v for v in list(GROUPS.values())})
COMPONENTS = {'RBC':'RBC','RED BLOOD CELLS':'RBC','PRBC':'RBC','PLASMA':'PLASMA','PLATELETS':'PLATELETS'}
OUTPUT = ('week_start',)+FIELDS[1:]+('eligible_for_synthetic_testing',)

def normalize(row, cutoff):
    if None in row or any(row.get(k) is None or not row[k].strip() for k in FIELDS):
        raise ValueError('missing or extra field')
    d = date.fromisoformat(row['period_start'])
    if d >= cutoff: raise ValueError('observation at or after cutoff')
    city = ' '.join(row['city_key'].upper().split())
    group = GROUPS.get(row['blood_group'].strip().upper().replace('−','-'))
    component = COMPONENTS.get(' '.join(row['component'].upper().split()))
    units = row['gross_requested_units'].strip()
    status = row['coverage_status'].strip().upper()
    synthetic = row['is_synthetic'].strip().lower()
    if not group or not component or not re.fullmatch(r'[0-9]+',units) or status not in ('COMPLETE','INCOMPLETE','UNKNOWN') or synthetic not in ('true','false'):
        raise ValueError('invalid group, component, units, coverage or synthetic flag')
    if synthetic != 'true': raise ValueError('real data not approved for this pipeline version')
    return (d,city,group,component,int(units),status,row['data_source'].strip(),row['dataset_version'].strip(),synthetic)

def prepare(source, destination, *, frequency, cutoff):
    if frequency not in ('daily','weekly') or cutoff.weekday()!=0: raise ValueError('frequency must be daily/weekly and cutoff a Monday')
    source, destination = Path(source), Path(destination)
    if destination.exists(): raise ValueError('output directory already exists; choose a new version')
    digest = hashlib.sha256(source.read_bytes()).hexdigest()
    seen = {}; groups = defaultdict(list); errors=[]; duplicates=0; count=0
    with source.open(encoding='utf-8-sig',newline='') as f:
        reader=csv.DictReader(f)
        if not reader.fieldnames or len(reader.fieldnames)!=len(FIELDS) or set(reader.fieldnames)!=set(FIELDS): raise ValueError('unexpected CSV schema')
        for i,row in enumerate(reader,2):
            count+=1
            try:
                r=normalize(row,cutoff); d,city,bg,comp,*_=r
                if frequency=='weekly' and d.weekday()!=0: raise ValueError('weekly dates must be Mondays')
                key=r[:4]
                if key in seen:
                    if seen[key]!=r: raise ValueError('conflicting duplicate aggregate')
                    duplicates+=1; continue
                seen[key]=r
                groups[(d-timedelta(days=d.weekday()),city,bg,comp)].append(r)
            except ValueError as e: errors.append({'line':i,'reason':str(e)})
    if errors or not seen: raise ValueError(json.dumps({'invalid_rows':errors,'empty':not seen}))
    if len({r[6:] for r in seen.values()})!=1: raise ValueError('mixed dataset provenance')
    rows=[]; series=defaultdict(list)
    for key, values in sorted(groups.items()):
        statuses={r[5] for r in values}
        status='INCOMPLETE' if 'INCOMPLETE' in statuses else 'UNKNOWN' if 'UNKNOWN' in statuses else 'COMPLETE'
        if frequency=='daily' and len(values)!=7: status='INCOMPLETE'
        units=sum(r[4] for r in values)
        row=(*key,units,status,*values[0][6:],str(status=='COMPLETE').lower())
        rows.append(row); series[key[1:]].append(row)
    gaps=0; outliers=[]
    for key, values in series.items():
        gaps+=(values[-1][0]-values[0][0]).days//7+1-len(values)
        history=[]
        for r in values:
            if r[5]!='COMPLETE': continue
            if len(history)>=8:
                m=median(history); mad=median(abs(x-m) for x in history)
                if abs(r[4]-m)>max(1,6*mad): outliers.append({'week_start':str(r[0]),'series':list(key),'units':r[4]})
            history.append(r[4])
    report={'source_sha256':digest,'frequency':frequency,'cutoff_exclusive':str(cutoff),'input_rows':count,'duplicates_removed':duplicates,'output_rows':len(rows),'coverage_counts':{s:sum(r[5]==s for r in rows) for s in ('COMPLETE','INCOMPLETE','UNKNOWN')},'internal_missing_weeks':gaps,'observed_complete_zero_weeks':sum(r[4]==0 and r[5]=='COMPLETE' for r in rows),'outlier_flags':outliers,'is_synthetic':True,'real_training_eligible':False,'data_source':rows[0][6],'dataset_version':rows[0][7]}
    destination.mkdir(parents=True)
    with (destination/'weekly_demand.csv').open('w',newline='',encoding='utf-8') as f:
        w=csv.writer(f); w.writerow(OUTPUT); w.writerows(rows)
    (destination/'quality_report.json').write_text(json.dumps(report,indent=2),encoding='utf-8')
    return report
