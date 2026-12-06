import argparse,json
from app.data.evaluation import evaluate
if __name__=='__main__':
    p=argparse.ArgumentParser(description='Evaluate holdout from synthetic-only training inputs')
    for n in ('source','artifacts','destination'): p.add_argument(n)
    a=p.parse_args(); r=evaluate(a.source,a.artifacts,a.destination)
    print(json.dumps({k:r[k] for k in ('selected_model','test_rows','test_metrics','experimental_checks','experimental_acceptance','production_ready')},indent=2))
