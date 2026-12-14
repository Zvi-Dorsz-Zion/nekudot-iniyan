#!/usr/bin/env python3
"""TEST ONLY (never shipped): replicates the real database R times (with jittered coordinates) to measure how the search
engine scales to hundreds of thousands of rows. usage: make_scale_db.py poi.db out.db R"""
import sqlite3, sys, os, time
sys.path.insert(0, os.path.join(os.path.dirname(__file__), '..', 'pipeline'))
import hebrew_text as H, build_db as B
src, out, R = sys.argv[1], sys.argv[2], int(sys.argv[3])
if os.path.exists(out): os.remove(out)
s = sqlite3.connect(src); d = sqlite3.connect(out)
d.executescript(B.SCHEMA)
for t in ('meta', 'category', 'city', 'vocab', 'vgram', 'suggest'):
    cols = len(s.execute(f'select * from {t} limit 1').description)
    d.executemany(f'insert into {t} values({",".join("?" * cols)})', s.execute(f'select * from {t}').fetchall())
cat = dict(s.execute('select id,name from category'))
city = dict(s.execute('select id,name from city'))
phones = {}
for r in s.execute('select poi_id,ord,disp,num,rev,kind from phone'): phones.setdefault(r[0], []).append(r)
t0 = time.time(); n = 0
for row in s.execute('select id,name,alt,cat_id,grp_id,sub,addr,city_id,lat,lng,phone1,web,hours,src,q,flags,uid from poi order by id'):
    pid = row[0]
    doc = (H.index_text(row[1] + ' ' + (row[2] or '')), H.index_text(cat[row[3]] + ' ' + (row[5] or '') + ' ' + cat[row[4]]), H.index_text((row[6] or '') + ' ' + city[row[7]]))
    for r in range(R):
        nid = (pid - 1) * R + r + 1
        v = list(row); v[0] = nid; v[8] = row[8] + r * 0.0004; v[9] = row[9] + r * 0.0004; v[16] = row[16] * R + r
        d.execute('insert into poi values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)', v)
        d.execute('insert into fts(docid,n,c,a) values(?,?,?,?)', (nid,) + doc)
        for ph in phones.get(pid, []):
            num = ph[3] if r == 0 else ph[3][:-1] + str((int(ph[3][-1]) + r) % 10) if ph[3].isdigit() else ph[3]
            d.execute('insert into phone values(?,?,?,?,?,?)', (nid, ph[1], ph[2], num, num[::-1], ph[5]))
        n += 1
d.executescript(B.INDEXES)
d.execute("insert into fts(fts) values('optimize')"); d.commit()
print(n, 'rows,', round(os.path.getsize(out) / 1e6), 'MB,', round(time.time() - t0), 's')
