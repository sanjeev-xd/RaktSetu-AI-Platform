"""Synthetic-only, one-week-ahead supervised feature construction."""
import csv
import hashlib
import json
import statistics
from collections import Counter, defaultdict
from datetime import date, timedelta
from pathlib import Path

LAGS = (1, 2, 4, 8, 12, 52)
KEYS = ('city_key', 'blood_group', 'component')
FEATURES = [*KEYS, 'year', 'month', 'quarter', 'week_of_year', *[f'lag_{n}' for n in LAGS], 'rolling_mean_4', 'rolling_mean_12', 'rolling_std_4', 'trend_4']
FIELDS = ['week_start', *FEATURES, 'target_units', 'split', 'data_source', 'dataset_version', 'is_synthetic', 'real_training_eligible']

def build_features(rows, validation_start, test_start, cutoff):
    if not validation_start < test_start < cutoff or any(d.weekday() for d in (validation_start, test_start, cutoff)):
        raise ValueError('Split boundaries must be increasing Mondays')
    groups = defaultdict(dict)
    versions = set()
    for r in rows:
        if r['is_synthetic'] != 'true' or r['data_source'] != 'SYNTHETIC_RANDOM_FIXTURE':
            raise ValueError('Only synthetic fixtures are permitted')
        versions.add(r['dataset_version'])
        d = date.fromisoformat(r['week_start'])
        if d.weekday() or d >= cutoff:
            raise ValueError('Invalid week or cutoff violation')
        key = tuple(r[k] for k in KEYS)
        if not all(key) or d in groups[key]:
            raise ValueError('Empty series key or duplicate week')
        status = r['coverage_status']
        if status not in ('COMPLETE', 'INCOMPLETE', 'UNKNOWN'):
            raise ValueError('Invalid coverage status')
        units = int(r['gross_requested_units']) if r['gross_requested_units'] else None
        if (units is not None and units < 0) or (status == 'COMPLETE' and units is None):
            raise ValueError('Invalid demand')
        groups[key][d] = units if status == 'COMPLETE' and r['eligible_for_synthetic_testing'] == 'true' else None
    if not groups or len(versions) != 1 or not next(iter(versions)):
        raise ValueError('Expected one nonempty dataset version')
    output, skipped = [], Counter()
    for key, history in sorted(groups.items()):
        for d, target in sorted(history.items()):
            if target is None:
                skipped['ineligible_target'] += 1
                continue
            past = {n: history.get(d - timedelta(weeks=n)) for n in set(LAGS) | set(range(1, 13))}
            if any(v is None for v in past.values()):
                skipped['missing_history'] += 1
                continue
            four = [past[n] for n in range(1, 5)]
            twelve = [past[n] for n in range(1, 13)]
            output.append(dict(week_start=d.isoformat(), **dict(zip(KEYS, key)), year=d.year, month=d.month, quarter=(d.month-1)//3+1, week_of_year=d.isocalendar().week, **{f'lag_{n}':past[n] for n in LAGS}, rolling_mean_4=statistics.mean(four), rolling_mean_12=statistics.mean(twelve), rolling_std_4=statistics.pstdev(four), trend_4=past[1]-past[4], target_units=target, split='train' if d < validation_start else 'validation' if d < test_start else 'test', data_source='SYNTHETIC_RANDOM_FIXTURE', dataset_version=next(iter(versions)), is_synthetic='true', real_training_eligible='false'))
    output.sort(key=lambda r: (r['week_start'], *(r[k] for k in KEYS)))
    counts = Counter(r['split'] for r in output)
    if any(not counts[s] for s in ('train','validation','test')):
        raise ValueError('All three chronological splits must contain rows')
    return output, {'input_rows':sum(map(len,groups.values())), 'output_rows':len(output), 'series_count':len(groups), 'skipped':dict(skipped), 'split_counts':dict(counts), 'validation_start':validation_start.isoformat(), 'test_start':test_start.isoformat(), 'cutoff_exclusive':cutoff.isoformat(), 'feature_columns':FEATURES, 'forecast_horizon_weeks':1, 'evaluation_protocol':'rolling one-step with observed prior weeks', 'is_synthetic':True, 'real_training_eligible':False}

def prepare_features(source, destination, validation_start, test_start, cutoff):
    source, destination = Path(source), Path(destination)
    raw = source.read_bytes()
    import io
    rows = list(csv.DictReader(io.StringIO(raw.decode('utf-8-sig'), newline='')))
    output, report = build_features(rows, validation_start, test_start, cutoff)
    report['source_sha256'] = hashlib.sha256(raw).hexdigest()
    destination.mkdir(parents=True, exist_ok=False)
    for split in ('train','validation','test'):
        with (destination / f'{split}.csv').open('w', newline='', encoding='utf-8') as f:
            writer = csv.DictWriter(f, fieldnames=FIELDS)
            writer.writeheader()
            writer.writerows(r for r in output if r['split']==split)
    (destination/'feature_report.json').write_text(json.dumps(report, indent=2), encoding='utf-8')
    return report
