import argparse
import json
from datetime import date
from app.data.features import prepare_features

if __name__ == '__main__':
    p = argparse.ArgumentParser(description='Build synthetic one-week-ahead features')
    p.add_argument('source')
    p.add_argument('destination')
    for name in ('validation-start','test-start','cutoff'):
        p.add_argument('--'+name, type=date.fromisoformat, required=True)
    a = p.parse_args()
    print(json.dumps(prepare_features(a.source,a.destination,a.validation_start,a.test_start,a.cutoff), indent=2))
