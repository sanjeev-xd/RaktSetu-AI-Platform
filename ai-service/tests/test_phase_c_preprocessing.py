import csv
from datetime import date
import pytest
from app.data.preprocessing import FIELDS,prepare

def row(day='2025-01-06',units='0',status='COMPLETE',group='A+',synthetic='true'):
    return [day,' Bhopal ',group,'RBC',units,status,'TEST','v1',synthetic]
def run(tmp_path,rows,frequency='weekly'):
    p=tmp_path/'input.csv'
    with p.open('w',newline='') as f:
        w=csv.writer(f);w.writerow(FIELDS);w.writerows(rows)
    return prepare(p,tmp_path/'out',frequency=frequency,cutoff=date(2025,2,3))
def test_zero_and_gap(tmp_path):
    r=run(tmp_path,[row(),row('2025-01-20','5')]); assert r['internal_missing_weeks']==1 and r['observed_complete_zero_weeks']==1 and not r['real_training_eligible']
def test_duplicate(tmp_path):
    assert run(tmp_path,[row(),row(group='A_POSITIVE')])['duplicates_removed']==1
@pytest.mark.parametrize('rows',[[row(),row(units='2')],[row(units='')],[row(units='-1')],[row(group='X')],[row(synthetic='false')],[row('2025-02-03')],[row('2025-01-07')],[]])
def test_reject(tmp_path,rows):
    with pytest.raises(ValueError):run(tmp_path,rows)
def test_partial_daily(tmp_path):
    assert run(tmp_path,[row()], 'daily')['coverage_counts']['INCOMPLETE']==1
def test_complete_daily(tmp_path):
    assert run(tmp_path,[row(f'2025-01-{i:02}', '2') for i in range(6,13)],'daily')['coverage_counts']['COMPLETE']==1
