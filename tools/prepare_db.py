"""Bring the offline database that belongs to this checkout (see database/data.json) into database/poi.db.xz.

    python3 tools/prepare_db.py            download if needed and verify
    python3 tools/prepare_db.py --assets   also place it in app/assets for tools/build.sh
    python3 tools/prepare_db.py --unpack   also write build/poi.db for the tests
An existing file that does not match is never replaced.
"""
import hashlib
import json
import lzma
import shutil
import sys
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
FILE = ROOT / 'database/poi.db.xz'


def sha(path):
    digest = hashlib.sha256()
    with path.open('rb') as src:
        while block := src.read(1 << 20):
            digest.update(block)
    return digest.hexdigest()


def main():
    info = json.loads((ROOT / 'database/data.json').read_text(encoding='utf-8'))
    if not FILE.exists():
        part = FILE.with_suffix('.xz.part')
        with urllib.request.urlopen(info['url'], timeout=180) as src, part.open('wb') as dst:
            shutil.copyfileobj(src, dst)
        if sha(part) != info['xz_sha256']:
            part.unlink()
            raise SystemExit('SHA-256 mismatch for ' + info['url'])
        part.rename(FILE)
    if sha(FILE) != info['xz_sha256']:
        raise SystemExit(f'{FILE} does not match database/data.json. Nothing was replaced.')
    if '--assets' in sys.argv:
        shutil.copyfile(FILE, ROOT / 'app/assets/poi.db.xz')
        (ROOT / 'app/assets/db_version.txt').write_text(info['stamp'], encoding='utf-8')
    if '--unpack' in sys.argv:
        out = ROOT / 'build/poi.db'
        out.parent.mkdir(exist_ok=True)
        with lzma.open(FILE) as src, out.open('wb') as dst:
            shutil.copyfileobj(src, dst)
        if out.stat().st_size != int(info['stamp'].split('|')[1]):
            raise SystemExit('unexpected database size')
    print('OK', info['stamp'])


if __name__ == '__main__':
    main()
