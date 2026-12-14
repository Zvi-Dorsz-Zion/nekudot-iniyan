"""Offline checks for the unified 1.1.1 database. Optional reference = 1.1.0 poi.db."""
import sqlite3
import sys
from pathlib import Path
from itertools import zip_longest

def read_only(file):
    return sqlite3.connect(Path(file).resolve().as_uri() + '?mode=ro', uri=True)

db = read_only('app/assets/poi.db')
assert db.execute("pragma integrity_check").fetchone()[0] == "ok"
meta = dict(db.execute("select key, value from meta"))
stamp = Path("app/assets/db_version.txt").read_text().strip()
assert stamp == f"5-{meta['built_at']}-{meta['poi_count']}|{Path('app/assets/poi.db').stat().st_size}"
assert db.execute('select count(distinct uid) from poi').fetchone()[0] == int(meta['poi_count'])
schema = db.execute("select sql from sqlite_master where name='fts'").fetchone()[0]
assert 'tokenize=simple' in schema and 'unicode61' not in schema
assert db.execute("select docid from fts where fts match 'n:פיצ*' limit 1").fetchone()
assert db.execute("select docid from fts where fts match 'n:coffee*' limit 1").fetchone()
for vector in Path('app/res/drawable').glob('ic_*.xml'):
    if vector.stem != 'ic_launcher_fg':
        assert (Path('app/res/drawable-nodpi') / ('legacy_' + vector.stem + '.png')).is_file()
if len(sys.argv) == 2:
    old = read_only(sys.argv[1])
    for table, key in [('poi','id'), ('phone','poi_id,ord'), ('city','id'), ('category','id'),
                       ('vocab','id'), ('suggest','rowid'), ('vgram','rowid')]:
        sql = f'SELECT * FROM {table} ORDER BY {key}'
        for row, (x,y) in enumerate(zip_longest(old.execute(sql), db.execute(sql))):
            assert x == y, (table, row)
    for token in ['פיצה','פיצ*','מסעד*','ירושלימ','חיפה','קפה','כתובת','n:מאפי*','n:בית n:שמש*',
                  'n:coffee*','n:מוסכ*','רכב','n:סופר*','n:מכב*','n:מכבי','רופא*','n:משה','ביטוח',
                  'n:שלומ*','אילת','a:תל a:אביב*']:
        sql = 'SELECT docid FROM fts WHERE fts MATCH ? ORDER BY docid LIMIT 300'
        assert list(old.execute(sql, [token])) == list(db.execute(sql, [token])), token
print('Compatibility checks passed')
