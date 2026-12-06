import argparse,json
from app.data.training import train
if __name__=='__main__':
    p=argparse.ArgumentParser(); p.add_argument('source'); p.add_argument('destination'); a=p.parse_args()
    print(json.dumps(train(a.source,a.destination),indent=2))
