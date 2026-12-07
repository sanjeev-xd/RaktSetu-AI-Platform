import argparse
from datetime import date
from app.data.preprocessing import prepare
import json

def main():
    p=argparse.ArgumentParser(); p.add_argument('source'); p.add_argument('destination'); p.add_argument('--frequency',choices=['daily','weekly'],required=True); p.add_argument('--cutoff',type=date.fromisoformat,required=True)
    a=p.parse_args(); print(json.dumps(prepare(a.source,a.destination,frequency=a.frequency,cutoff=a.cutoff),indent=2))
if __name__=='__main__': main()
