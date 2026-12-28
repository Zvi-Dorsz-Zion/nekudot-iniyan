"""Fetch public inputs for national.py, keeping any files that already exist."""
import hashlib
import json
import shutil
import sys
import urllib.request
from pathlib import Path

tables_only = '--tables-only' in sys.argv          # just the government tables, for the monthly update
args = [a for a in sys.argv[1:] if not a.startswith('--')]
root = Path(args[0] if args else 'data')
root.mkdir(parents=True, exist_ok=True)
for filename, resource in {
    'cbs.json':'d47a54ff-87f0-44b3-b33a-f284c0c38e5a',
    'mot.json':'bb68386a-a331-4bbc-b668-bba2766d517d',
    'fuel.json':'5537a0ef-3eeb-449c-90c8-51e27564f0cb',
    'banks.json':'2202bada-4baf-45f5-aa61-8c5bad9646d3'
}.items():
    target = root/filename
    if target.exists(): continue
    url = f'https://data.gov.il/api/3/action/datastore_search?resource_id={resource}&limit=30000'
    with urllib.request.urlopen(url,timeout=180) as req:
        raw = req.read()
    result = json.loads(raw)['result']
    if len(result['records']) != result['total']: raise ValueError('Incomplete dataset: '+filename)
    with target.open('xb') as stream: stream.write(raw)

for filename, url, digest in [] if tables_only else [
    ('israel_directory.db','https://github.com/jcool-j/PocketIL/releases/download/data-2026-12/israel_directory.db',
     '826bf75390ce6310cbb14cdd259f50cfa2b25ccc96deb7abadb9ae44b2218b8f'),
    ('mapsi.db','https://github.com/MeiriZon/mapsi-data/releases/download/v1/mapsi.sqlite',
     '7f6de41f302ec111a70096d8de732cd3bfc8d0fa6af65ef31fe262ba9753d4b5')]:
    target = root/filename
    if not target.exists():
        tmp = root/(filename+'.part')
        with urllib.request.urlopen(url, timeout=180) as req, tmp.open('xb') as stream:
            shutil.copyfileobj(req,stream)
        if hashlib.sha256(tmp.read_bytes()).hexdigest() != digest: raise ValueError(filename)
        tmp.rename(target)
    if hashlib.sha256(target.read_bytes()).hexdigest() != digest: raise ValueError(filename)
    print(filename,'OK')
