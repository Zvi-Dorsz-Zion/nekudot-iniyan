#!/usr/bin/env python3
"""Convert the working database (build_db / national / update) into the compact one that ships in the APK.

Nothing the app shows is lost. What changes is how it is stored:
  * coordinates are integers (1e-6 degree, about 10 cm), quality is an integer (1/1000)
  * sources and sub-categories are stored once and referenced by number
  * a phone's display form is stored only when it differs from the standard one; the reversed copy is dropped
  * the trigram table is one packed row per trigram instead of one row per word
  * the FTS4 index has no separate 2/3-letter prefix index
The file must stay readable by SQLite 3.7.11 (Android 4.4).
"""
import argparse
import collections
import lzma
import re
import sqlite3
import unicodedata
from pathlib import Path

import hebrew_text as H

VERSION = 6
PHONES_PER_POI = 64                      # phone.k = poi_id * 64 + ord

SCHEMA = """
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);
CREATE TABLE category(id INTEGER PRIMARY KEY, name TEXT NOT NULL, parent_id INTEGER NOT NULL, icon TEXT NOT NULL, ord INTEGER NOT NULL, cnt INTEGER NOT NULL);
CREATE TABLE city(id INTEGER PRIMARY KEY, name TEXT NOT NULL, region TEXT, cnt INTEGER NOT NULL, lat REAL, lng REAL, tier INTEGER);
CREATE TABLE src(id INTEGER PRIMARY KEY, name TEXT NOT NULL);
CREATE TABLE sub(id INTEGER PRIMARY KEY, name TEXT NOT NULL);
CREATE TABLE poi(
  id INTEGER PRIMARY KEY, name TEXT NOT NULL, alt TEXT, cat_id INTEGER NOT NULL, grp_id INTEGER NOT NULL, sub INTEGER,
  addr TEXT, city_id INTEGER NOT NULL, lat INTEGER NOT NULL, lng INTEGER NOT NULL, web TEXT, hours TEXT,
  src INTEGER NOT NULL, q INTEGER NOT NULL, flags INTEGER NOT NULL DEFAULT 0, uid INTEGER NOT NULL);
CREATE TABLE phone(k INTEGER PRIMARY KEY, num TEXT NOT NULL, disp TEXT, kind INTEGER NOT NULL);
CREATE TABLE alias(old INTEGER PRIMARY KEY, uid INTEGER NOT NULL);
CREATE TABLE vocab(id INTEGER PRIMARY KEY, term TEXT NOT NULL, df INTEGER NOT NULL);
CREATE TABLE vgram(g TEXT PRIMARY KEY, v BLOB NOT NULL);
CREATE TABLE suggest(norm TEXT NOT NULL, text TEXT NOT NULL, kind INTEGER NOT NULL, w INTEGER NOT NULL);
CREATE VIRTUAL TABLE fts USING fts4(n, c, a, content="", tokenize=simple, matchinfo=fts3);
"""
INDEXES = """
CREATE INDEX poi_cat ON poi(cat_id);
CREATE INDEX poi_city_cat ON poi(city_id, cat_id);
CREATE INDEX poi_geo ON poi(lat, lng);
CREATE INDEX poi_uid ON poi(uid);
CREATE INDEX phone_num ON phone(num);
CREATE INDEX suggest_norm ON suggest(norm);
"""


def fold(text):
    """Same as Text.ftsKey in the app. Hebrew final letters and niqqud are handled by hebrew_text."""
    return ''.join(ch for ch in unicodedata.normalize('NFD', text.lower()) if not 0x300 <= ord(ch) <= 0x36f)


def display(d):
    """Same as Phones.display in the app."""
    if len(d) == 10 and d[:2] in ('05', '07'):
        return d[:3] + '-' + d[3:]
    if len(d) == 9 and d[0] == '0':
        return d[:2] + '-' + d[2:]
    return d


def pack(ids):
    """ascending ids -> delta varints"""
    out, last = bytearray(), 0
    for v in ids:
        d, last = v - last, v
        while d > 127:
            out.append(d & 127 | 128)
            d >>= 7
        out.append(d)
    return bytes(out)


def problems(con):
    """integrity_check of the whole file. SQLite 3.44 and newer also tries to compare the FTS4 index with its text, which is
    impossible for our index (content=""): it reports "unable to validate" even for a sound one. Only that message is ignored."""
    unable = re.compile(r'unable to validate the inverted index for FTS4 table main\.fts: SQL logic error')
    return [r[0] for r in con.execute('PRAGMA integrity_check') if r[0] != 'ok' and not unable.fullmatch(r[0])]


def compact(source, dest, aliases=()):
    if dest.exists():
        raise FileExistsError(dest)
    dest.parent.mkdir(parents=True, exist_ok=True)
    src = sqlite3.connect(source.resolve().as_uri() + '?mode=ro', uri=True)
    con = sqlite3.connect(dest)
    con.executescript('PRAGMA page_size=4096; PRAGMA journal_mode=OFF; PRAGMA synchronous=OFF; PRAGMA cache_size=-65536;')
    con.executescript(SCHEMA)
    for table, n in (('category', 6), ('city', 7), ('suggest', 4), ('vocab', 3), ('meta', 2)):
        con.executemany(f"INSERT INTO {table} VALUES({','.join('?' * n)})", src.execute(f'SELECT * FROM {table}'))

    srcs, subs, texts = {}, {}, {}

    def ref(table, value):
        return table.setdefault(value, len(table) + 1) if value else None

    def index(text):
        if text not in texts:
            texts[text] = fold(H.index_text(text))
        return texts[text]

    count, uids = 0, set()
    for r in src.execute("""SELECT p.id,p.name,p.alt,p.cat_id,p.grp_id,p.sub,p.addr,p.city_id,p.lat,p.lng,p.web,p.hours,p.src,p.q,
                                   p.flags,p.uid,k.name,g.name,c.name
                            FROM poi p JOIN category k ON k.id=p.cat_id JOIN category g ON g.id=p.grp_id
                            JOIN city c ON c.id=p.city_id ORDER BY p.id"""):
        i, name, alt, cat, grp, sub, addr, city, lat, lng, web, hours, source_name, q, flags, uid, cat_n, grp_n, city_n = r
        con.execute(f"INSERT INTO poi VALUES({','.join('?' * 16)})",
                    (i, name, alt, cat, grp, ref(subs, sub), addr, city, round(lat * 1e6), round(lng * 1e6), web, hours,
                     ref(srcs, source_name or 'לא צוין'), round(q * 1000), flags, uid))
        con.execute('INSERT INTO fts(docid,n,c,a) VALUES(?,?,?,?)',
                    (i, index(name + ' ' + (alt or '')), index(cat_n + ' ' + (sub or '') + ' ' + grp_n), index((addr or '') + ' ' + city_n)))
        uids.add(uid)
        count += 1
    for table, values in (('src', srcs), ('sub', subs)):
        con.executemany(f'INSERT INTO {table} VALUES(?,?)', [(n, v) for v, n in values.items()])

    def phones():
        for poi, order, disp, num, kind in src.execute('SELECT poi_id,ord,disp,num,kind FROM phone ORDER BY poi_id,ord'):
            if not 0 <= order < PHONES_PER_POI:
                raise ValueError(f'too many phones for {poi}')
            yield poi * PHONES_PER_POI + order, num, None if disp == display(num) else disp, kind
    con.executemany('INSERT INTO phone VALUES(?,?,?,?)', phones())

    grams = collections.defaultdict(list)
    for g, vid in src.execute('SELECT g,vid FROM vgram ORDER BY g,vid'):
        grams[g].append(vid)
    con.executemany('INSERT INTO vgram VALUES(?,?)', ((g, pack(v)) for g, v in sorted(grams.items())))
    con.executemany('INSERT INTO alias VALUES(?,?)', [(o, n) for o, n in dict(aliases).items() if n in uids and o not in uids])
    con.execute("UPDATE meta SET value=? WHERE key='db_version'", (str(VERSION),))
    con.executescript(INDEXES)
    con.execute("INSERT INTO fts(fts) VALUES('optimize')")
    con.execute(f'PRAGMA user_version={VERSION}')
    con.commit()
    con.execute('VACUUM')
    bad = problems(con)
    if bad:
        raise ValueError(f'integrity_check failed: {bad[:5]}')
    built = con.execute("SELECT value FROM meta WHERE key='built_at'").fetchone()[0]
    con.close()
    src.close()
    return f'{VERSION}-{built}-{count}|{dest.stat().st_size}'


def compress(db, dest):
    """The APK carries poi.db.xz. LZMA2 with an 8 MB dictionary, so old phones can unpack it with little memory."""
    with db.open('rb') as src, lzma.open(dest, 'wb', format=lzma.FORMAT_XZ, check=lzma.CHECK_CRC32,
                                         filters=[{'id': lzma.FILTER_LZMA2, 'preset': 9 | lzma.PRESET_EXTREME, 'dict_size': 1 << 23}]) as out:
        while block := src.read(1 << 20):
            out.write(block)


def read_aliases(path):
    if not path or not path.exists():
        return {}
    rows = (line.split('\t') for line in path.read_text(encoding='utf-8').splitlines() if line.strip() and not line.startswith('#'))
    pairs = {int(r[0]): int(r[1]) for r in rows}

    def last(uid):
        seen = set()
        while uid in pairs and uid not in seen:
            seen.add(uid)
            uid = pairs[uid]
        return uid
    return {old: last(new) for old, new in pairs.items()}


if __name__ == '__main__':
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('source', type=Path)
    ap.add_argument('destination', type=Path, help='poi.db; poi.db.xz and db_version.txt are written next to it')
    ap.add_argument('--aliases', type=Path)
    a = ap.parse_args()
    stamp = compact(a.source, a.destination, read_aliases(a.aliases))
    compress(a.destination, a.destination.with_name('poi.db.xz'))
    a.destination.with_name('db_version.txt').write_text(stamp, encoding='utf-8')
    print(stamp, a.destination.with_name('poi.db.xz').stat().st_size)
