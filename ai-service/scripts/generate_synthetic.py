import argparse,csv,random
from datetime import date,timedelta
from pathlib import Path
from app.data.preprocessing import FIELDS,GROUPS

def generate(path):
    rng=random.Random(42); path=Path(path); path.parent.mkdir(parents=True,exist_ok=True)
    with path.open('x',newline='',encoding='utf-8') as f:
        w=csv.writer(f); w.writerow(FIELDS)
        for i in range(156):
            for city in ('BHOPAL','DELHI'):
                for group in sorted(set(GROUPS.values())):
                    for component in ('RBC','PLASMA','PLATELETS'):
                        w.writerow((date(2023,1,2)+timedelta(weeks=i),city,group,component,rng.randrange(0,41),'COMPLETE','SYNTHETIC_RANDOM_FIXTURE','synthetic-v1','true'))
if __name__=='__main__':
    p=argparse.ArgumentParser(); p.add_argument('output'); generate(p.parse_args().output)
