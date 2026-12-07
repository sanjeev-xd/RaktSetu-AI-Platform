"""Run only on explicitly synthetic scenarios; no model or network access."""
import argparse, hashlib, json
from pathlib import Path
from app.data.shortage import assess_batch

def run(source, destination):
    raw = Path(source).read_bytes()
    result = assess_batch(json.loads(raw))
    result['input_sha256'] = hashlib.sha256(raw).hexdigest()
    dest = Path(destination)
    dest.parent.mkdir(parents=True, exist_ok=True)
    with dest.open('x', encoding='utf-8') as f:
        json.dump(result,f,indent=2,allow_nan=False)
    return result

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('source'); p.add_argument('destination'); a=p.parse_args()
    r=run(a.source,a.destination)
    print(json.dumps({k:v for k,v in r.items() if k!='assessments'},indent=2))

if __name__=='__main__': main()
