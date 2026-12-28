"""Checks of the compact database that ships in the APK.   test_database.py poi.db [previous poi.db]"""
import sqlite3
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'pipeline'))
import compact as K


def read_only(file):
    return sqlite3.connect(Path(file).resolve().as_uri() + '?mode=ro', uri=True)


def one(db, sql):
    return db.execute(sql).fetchone()[0]


db = read_only(sys.argv[1])
meta = dict(db.execute('SELECT key, value FROM meta'))
n = int(meta['poi_count'])
assert one(db, 'PRAGMA integrity_check') == 'ok'
assert one(db, 'PRAGMA user_version') == K.VERSION == int(meta['db_version'])
assert one(db, 'SELECT count(*) FROM poi') == n == one(db, 'SELECT count(DISTINCT uid) FROM poi') == one(db, 'SELECT max(id) FROM poi')
assert one(db, 'SELECT sum(cnt) FROM city') == n == one(db, 'SELECT sum(cnt) FROM category WHERE parent_id<>0')
assert one(db, 'SELECT count(*) FROM phone h LEFT JOIN poi p ON p.id=h.k/64 WHERE p.id IS NULL') == 0
assert one(db, 'SELECT count(*) FROM poi p LEFT JOIN phone h ON h.k=p.id*64 WHERE ((p.flags&2)<>0)<>(h.k IS NOT NULL)') == 0
assert one(db, 'SELECT count(*) FROM poi p LEFT JOIN src s ON s.id=p.src WHERE s.id IS NULL') == 0
assert one(db, 'SELECT count(*) FROM poi p LEFT JOIN sub u ON u.id=p.sub WHERE p.sub IS NOT NULL AND u.id IS NULL') == 0
assert one(db, 'SELECT count(*) FROM poi WHERE lat NOT BETWEEN 29400000 AND 33400000 OR lng NOT BETWEEN 34200000 AND 35950000') == 0
assert one(db, 'SELECT count(*) FROM alias a LEFT JOIN poi p ON p.uid=a.uid WHERE p.uid IS NULL') == 0
schema = one(db, "SELECT sql FROM sqlite_master WHERE name='fts'")
assert 'tokenize=simple' in schema and 'unicode61' not in schema          # Android 4.4 has nothing else
for q in ('n:פיצ*', 'n:coffee*', 'a:ירושל'):
    assert db.execute('SELECT docid FROM fts WHERE fts MATCH ? LIMIT 1', (q,)).fetchone(), q
# a packed trigram row must decode to existing words
ids, last, shift, value = [], 0, 0, 0
for b in one(db, "SELECT v FROM vgram WHERE g='^פי'"):
    value |= (b & 127) << shift
    if b & 128:
        shift += 7
        continue
    last += value
    ids.append(last)
    shift = value = 0
assert ids and all(one(db, f'SELECT term FROM vocab WHERE id={i}').startswith('פי') for i in ids)
for vector in Path('app/res/drawable').glob('ic_*.xml'):
    if vector.stem != 'ic_launcher_fg':
        assert (Path('app/res/drawable-nodpi') / ('legacy_' + vector.stem + '.png')).is_file()
if len(sys.argv) > 2:
    old = read_only(sys.argv[2])
    before, now = ({r[0] for r in x.execute('SELECT uid FROM poi')} for x in (old, db))
    moved = {r[0] for r in db.execute('SELECT old FROM alias')}
    lost = before - now - moved
    print(f'{len(before)} -> {len(now)} businesses, {len(now - before)} new, {len(lost)} gone, {len(before & moved)} merged')
    assert len(lost) <= 0.03 * len(before)
print('Database checks passed:', n)
