#!/usr/bin/env python3
"""Build one KitKat-compatible FTS4 index. Reuse all POIs and their stable IDs."""
from pathlib import Path
import argparse
import sqlite3
import unicodedata
import hebrew_text as H

FTS_SCHEMA = """CREATE VIRTUAL TABLE fts USING fts4(n, c, a, content="", tokenize=simple, prefix="2,3")"""

def fold(text):
    # Match the Android query adapter. Hebrew final letters and niqqud are handled by H.
    return ''.join(ch for ch in unicodedata.normalize('NFD',text.lower())
                   if not 0x300 <= ord(ch) <= 0x36f)

def reindex(source, dest):
    if dest.exists():
        raise FileExistsError(dest)
    dest.parent.mkdir(parents=True,exist_ok=True)
    original=sqlite3.connect(source.resolve().as_uri()+'?mode=ro',uri=True)
    con=sqlite3.connect(dest)
    original.backup(con)
    con.executescript('PRAGMA temp_store=MEMORY; PRAGMA cache_size=-65536; DROP TABLE fts;')
    con.execute(FTS_SCHEMA)
    sql="""SELECT p.id,p.name,p.alt,k.name,p.sub,g.name,p.addr,c.name FROM poi p
           JOIN category k ON k.id=p.cat_id JOIN category g ON g.id=p.grp_id
           JOIN city c ON c.id=p.city_id ORDER BY p.id"""
    count=0
    for i,name,alt,cat,sub,grp,addr,city in original.execute(sql):
        parts=(name+' '+(alt or ''), cat+' '+(sub or '')+' '+grp, (addr or '')+' '+city)
        con.execute('INSERT INTO fts(docid,n,c,a) VALUES(?,?,?,?)',
                    (i, *(fold(H.index_text(t)) for t in parts)))
        count+=1
        if count%50000==0:print(count,flush=True)
    assert count==original.execute('SELECT count(*) FROM poi').fetchone()[0]
    con.execute("INSERT INTO fts(fts) VALUES('optimize')")
    con.execute("UPDATE meta SET value='5' WHERE key='db_version'")
    con.execute("PRAGMA user_version=5")
    con.commit()
    con.execute('VACUUM')
    assert con.execute('PRAGMA integrity_check').fetchone()[0]=='ok'
    meta=dict(con.execute('select * from meta'))
    con.close()
    original.close()
    with dest.with_name('db_version.txt').open('w',encoding='utf8') as f:
        f.write(f"5-{meta['built_at']}-{count}|{dest.stat().st_size}")
    print('Verified',count,dest.stat().st_size)

if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('source',type=Path)
    parser.add_argument('destination',type=Path)
    args=parser.parse_args()
    reindex(args.source,args.destination)
