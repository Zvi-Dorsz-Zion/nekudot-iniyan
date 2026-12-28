#!/usr/bin/env python3
"""Refresh the directory from the last released database. This is what the monthly job runs.

  last release  ->  manual decisions  ->  Overture  ->  OpenStreetMap (through PocketIL)  ->  data.gov.il  ->  checks  ->  new database

Every business keeps its uid, so favourites and kashrut listings survive. Nothing is rebuilt from scratch: known businesses are
completed, new ones are added through the same filters and duplicate checks as before, and a business is removed only when a source
says it closed or when the only source that knew it has not listed it for MISSES releases in a row.
"""
import argparse
import collections
import gzip
import json
import re
import sqlite3
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import build_db as B
import compact as K
import national as N
from build_db import C, H, T, TH, dist_m, cell

MANUAL = HERE / 'manual'
MISSES = 3
MUNICIPAL_CREDIT = ' · עיריית תל אביב-יפו · עיריות ירושלים, נתניה וכפר סבא (ODbL)'
MIN_CONFIDENCE = 0.55
FOREIGN = ('+962', '+970', '+20', '+961', '+963', '00962', '00970')
LIMITS = dict(added=0.15, removed=0.03, phones=0.98)
MISSING_PER_RUN = 1500               # businesses that quietly disappeared from their source leave slowly, the thinnest records first
stats = N.stats
LABEL = {v: k for k, v in B.SRC_LABEL.items()}


# ------------------------------------------------------------------------------------------------ reading
def read_release(path):
    """records of a compact (v6) or a working (v5 and older) database"""
    con = sqlite3.connect(path.resolve().as_uri() + '?mode=ro', uri=True)
    v6 = bool(con.execute("SELECT 1 FROM sqlite_master WHERE name='alias'").fetchone())
    phones = collections.defaultdict(list)
    if v6:
        for k, num, disp, kind in con.execute('SELECT k,num,disp,kind FROM phone ORDER BY k'):
            phones[k // K.PHONES_PER_POI].append((disp or K.display(num), num, kind))
        sql = """SELECT p.id,p.name,p.alt,k.name,u.name,p.addr,c.name,p.lat/1e6,p.lng/1e6,p.web,p.hours,s.name,p.q/1000.0,p.flags,p.uid
                 FROM poi p JOIN category k ON k.id=p.cat_id JOIN city c ON c.id=p.city_id JOIN src s ON s.id=p.src
                 LEFT JOIN sub u ON u.id=p.sub ORDER BY p.id"""
    else:
        for i, disp, num, kind in con.execute('SELECT poi_id,disp,num,kind FROM phone ORDER BY poi_id,ord'):
            phones[i].append((disp, num, kind))
        sql = """SELECT p.id,p.name,p.alt,k.name,p.sub,p.addr,c.name,p.lat,p.lng,p.web,p.hours,p.src,p.q,p.flags,p.uid
                 FROM poi p JOIN category k ON k.id=p.cat_id JOIN city c ON c.id=p.city_id ORDER BY p.id"""
    out = []
    for i, name, alt, cat, sub, addr, city, lat, lng, web, hours, src, q, flags, uid in con.execute(sql):
        sources = [s for s in (src or '').split(' · ') if s]
        out.append(dict(name=name, alt=alt, cat=cat, sub=sub, addr=addr, city=city, lat=lat, lng=lng, web=web, hours=hours, sources=sources,
                        sc=len(sources), q=q, inferred=bool(flags & 1), phones=phones[i], src_id=f'{uid:012x}', conf=.8, origin='base', raw_cat=None))
    aliases = dict(con.execute('SELECT old,uid FROM alias')) if v6 else {}
    meta = dict(con.execute('SELECT key,value FROM meta'))
    tiers = dict(con.execute('SELECT name,id FROM city'))
    con.close()
    return out, aliases, meta, tiers


def table(name):
    path = MANUAL / name
    if not path.exists():
        return []
    return [line.split('\t') for line in path.read_text(encoding='utf-8').splitlines() if line.strip() and not line.startswith('#')]


def uid_of(r):
    return int(r['src_id'][:12], 16)


# ------------------------------------------------------------------------------------------------ manual decisions
def manual(records, aliases):
    by = {uid_of(r): r for r in records}
    for old, new, *_ in table('merges.tsv'):
        old, new = int(old), int(new)
        if new in by:
            aliases[old] = new
            gone = by.pop(old, None)
            if gone:
                enrich(by[new], gone, 'manual')
                stats['manual_merged'] += 1
    for uid, field, value, *_ in table('edits.tsv'):
        r = by.get(int(uid))
        if not r:
            continue
        if field == 'location':
            r['lat'], r['lng'] = map(float, value.split(','))
        elif field == 'phone':
            extra = [p for p in B.P.parse(value)[0] if p[1] not in {x[1] for x in r['phones']}]
            r['phones'] = r['phones'] + extra
        elif field in ('name', 'alt', 'addr', 'web', 'hours', 'cat', 'sub', 'city'):
            r[field] = value or None
        else:
            raise ValueError(f'edits.tsv: unknown field {field}')
        r.pop('q', None)
        stats['manual_edited'] += 1
    for uid, *_ in table('removals.tsv'):
        if by.pop(int(uid), None):
            stats['manual_removed'] += 1
    for uid, name, cat, city, addr, lat, lng, phone, src in table('additions.tsv'):
        uid = int(uid)
        if uid in by or uid in aliases:
            continue
        if cat not in T.CATS:
            raise ValueError(f'additions.tsv: unknown category {cat}')
        by[uid] = dict(name=name, alt=None, cat=cat, sub=None, addr=addr or None, city=city, lat=float(lat), lng=float(lng), web=None, hours=None,
                       sources=src.split(' · '), sc=len(src.split(' · ')), inferred=False, phones=B.P.parse(phone)[0] if phone else [],
                       src_id=f'{uid:012x}', conf=.9, origin='base', raw_cat=None)
        stats['manual_added'] += 1
    return list(by.values())


def enrich(old, new, source):
    """complete missing details; what is already there is never replaced"""
    changed = False
    if not old.get('sub') and new.get('sub') and old['cat'] == new['cat']:
        old['sub'] = new['sub']
        stats['filled_sub'] += 1
        changed = True
    for f in ('web', 'hours'):
        if not old.get(f) and new.get(f):
            old[f] = new[f]
            stats[f'filled_{f}'] += 1
            changed = True
    if not old['phones'] and new['phones']:
        old['phones'] = list(new['phones'])
        stats['filled_phone'] += 1
        changed = True
    if not old.get('addr') and new.get('addr') and old['city'] == new['city'] and dist_m(old['lat'], old['lng'], new['lat'], new['lng']) < 150:
        old['addr'] = new['addr']
        stats['filled_addr'] += 1
        changed = True
    if changed:
        old.pop('q', None)
        for s in new['sources']:
            if s not in old['sources']:
                old['sources'] = old['sources'] + [s]
        old['sc'] = len(old['sources'])


# ------------------------------------------------------------------------------------------------ sources
def overture_rows(path):
    import pyarrow.parquet as pq
    f = pq.ParquetFile(path)
    release = (f.schema_arrow.metadata or {}).get(b'release', b'').decode() or 'unknown'

    def rows():
        for batch in f.iter_batches(20000):
            for p in batch.to_pylist():
                a = (p['addresses'] or [{}])[0] or {}
                name = (p['names'] or {}).get('primary')
                if not name or a.get('country') not in ('IL', 'PS', None):
                    continue
                common = (p['names'] or {}).get('common') or []
                he = dict(common).get('he') if isinstance(common, list) else common.get('he')
                box, tax = p['bbox'], p.get('taxonomy') or {}
                yield dict(id=N.uid('overture|' + p['id']), key=p['id'], name_primary=name, name_he=he, name_en=dict(common).get('en') if isinstance(common, list) else None,
                           category=tax.get('primary') or p.get('basic_category'), lat=(box['ymin'] + box['ymax']) / 2, lng=(box['xmin'] + box['xmax']) / 2,
                           address=a.get('freeform'), city=a.get('locality'), country=a.get('country'), phone=';'.join(p['phones'] or []),
                           website=(p['websites'] or [None])[0], hours=None, sources='overture', source_count=1, confidence=p['confidence'] or 0,
                           closed=p.get('operating_status') == 'permanently_closed')
    return release, rows()


def pocket_rows(path):
    """only what PocketIL took from OpenStreetMap; its Overture part is read from the source"""
    con = N.db(path)
    for p in con.execute("SELECT * FROM places WHERE source LIKE '%osm%' ORDER BY id"):
        yield dict(id=N.uid(f"PocketIL|{p['name']}|{p['lat']:.6f}|{p['lon']:.6f}"), key=None, name_primary=p['name'], name_he=None, name_en=None,
                   category=p['category'], lat=p['lat'], lng=p['lon'], address=' '.join(str(s).strip() for s in (p['street'], p['house_number']) if s),
                   city=p['city'], country=None, phone=';'.join(filter(None, [p['phone'], p['phone_secondary']])), website=None, hours=p['opening_hours'],
                   sources='osm', source_count=1, confidence=.7, closed=False)


def municipal_rows(path):
    for p in json.loads(path.read_text(encoding='utf-8'))['rows']:
        yield dict(id=N.uid('muni|' + p['key']), key=p['key'], name_primary=p['name'], name_he=None, name_en=None, category=None, cat=p['cat'], sub=p['sub'],
                   alt=p.get('alt'), lat=p['lat'], lng=p['lng'], address=p['address'], city=p['city'], country='IL', phone=p['phone'], website=None,
                   hours=None, times=p['hours'], sources=p['source'], source_count=1, confidence=.9, closed=False)


class Places:
    """which locality does a point belong to"""

    def __init__(self):
        self.centres = collections.defaultdict(list)
        for name, (a, b, r) in N.cities.items():
            self.centres[int(a * 20), int(b * 20)].append((a, b, r, name))

    def small(self, x, y):
        """a point inside a small, isolated locality whose label the source wrote in some other way"""
        i, j = int(x * 20), int(y * 20)
        near = sorted((dist_m(x, y, a, b), name, r) for u in range(i - 1, i + 2) for v in range(j - 1, j + 2) for a, b, r, name in self.centres.get((u, v), ()))
        if near and near[0][0] < 1100 and near[0][2] <= 4000 and (len(near) == 1 or near[1][0] > 2.2 * near[0][0] + 400):
            return near[0][1]

    def find(self, row):
        x, y = row['lat'], row['lng']
        city = N.direct(row['city'], x, y)
        if city:
            return city, False
        guess = N.infer(x, y) or self.small(x, y)
        if guess and row['country'] == 'PS' and not (H.has_hebrew(row['name_primary']) and (row['phone'] or '').startswith('+972')):
            return None, True
        return guess, True


def feed(directory, places, idx, rows, origin, seen):
    for row in rows:
        stats['examined_' + origin] += 1
        if (row['phone'] or '').startswith(FOREIGN):
            stats['foreign_' + origin] += 1
            continue
        city, inferred = places.find(row)
        if not city:
            stats['no_city_' + origin] += 1
            continue
        r = B.build_record(row, city, inferred, idx, stats)
        if not r:
            continue
        r['origin'] = origin
        if row.get('cat'):                       # the publisher already said what the place is
            r.update(cat=row['cat'], sub=row['sub'], alt=row['alt'], hours=row['times'])
            # a licence often carries the owner's name: next to a business of the same kind it is taken to be that business
            near = 90 if row['cat'] == 'קופות חולים' else 0 if row['cat'] in B.INSTITUTIONAL or row['cat'] == 'בתי מרקחת' else 30
            if near and directory.same_kind(r, near):
                stats['same_kind_' + origin] += 1
                continue
        weak = not B.validate([r], stats) or row['confidence'] < MIN_CONFIDENCE or (inferred and not (r['phones'] or r['addr'])) \
            or (not H.has_hebrew(r['name']) and not r['phones'] and origin != 'muni')
        if weak:
            # too thin to add, but it may still confirm or complete a business we know
            probe = dict(r)
            reason = directory.known(probe)
        else:
            reason = directory.add(r)
        if reason:
            stats['known_' + origin] += 1
            old = directory.match
            if old is not None:
                if origin == 'overture':
                    seen.add(old['src_id'])
                if row['closed'] and reason in ('name', 'near_name', 'address'):
                    old['closed'] = True
                elif reason in ('name', 'near_name', 'address', 'phone'):
                    enrich(old, r, origin)
        elif weak:
            stats['weak_' + origin] += 1
        elif row['closed']:
            r['closed'] = True
        elif origin == 'overture':
            seen.add(r['src_id'])


class Directory(N.Directory):
    def same_kind(self, r, metres):
        cx, cy = cell(r['lat'], r['lng'])
        return any(o['cat'] == r['cat'] and dist_m(r['lat'], r['lng'], o['lat'], o['lng']) <= metres
                   for i in range(cx - 1, cx + 2) for j in range(cy - 1, cy + 2) for o in self.grid.get((i, j), ()))

    def known(self, r):
        """why add() would refuse this record, without adding it"""
        size, reason = len(self.records), self.add(r)
        if reason:
            return reason
        assert len(self.records) == size + 1
        self.records.pop()
        self.ids.discard(r['src_id'][:12])
        self.grid[cell(r['lat'], r['lng'])].pop()
        self.names[r['city'], r['k']].pop()
        if r['addrkey'] and self.addresses.get((r['city'], r['k'], r['addrkey'])) is r:
            del self.addresses[r['city'], r['k'], r['addrkey']]
        for p in r['phones']:
            if p[2] in (1, 2, 3):
                self.phones[p[1]].pop()
        stats['added_' + r['origin']] -= 1
        return None


# ------------------------------------------------------------------------------------------------ main
def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('--base', type=Path, required=True, help='poi.db of the last release')
    ap.add_argument('--data', type=Path, required=True, help='banks.json, mot.json, fuel.json')
    ap.add_argument('--overture', type=Path)
    ap.add_argument('--pocket', type=Path)
    ap.add_argument('--municipal', type=Path, help='municipal.json')
    ap.add_argument('--addresses', type=Path, help='mapsi.db, only for its house-number table')
    ap.add_argument('--state', type=Path, help='state.json.gz of the last release')
    ap.add_argument('--out', type=Path, required=True)
    a = ap.parse_args()
    if a.out.exists():
        raise SystemExit(f'{a.out} already exists')

    N.load_cities(MANUAL / 'localities.json')          # localities of the Central Bureau of Statistics, 2023
    base, aliases, meta, old_ids = read_release(a.base)
    C.BASE_IDS = old_ids
    before = {uid_of(r): (r['name'], r['city'], bool(r['phones'])) for r in base}
    records = manual(base, aliases)
    directory = Directory()
    for r in records:
        directory.add(r)
        if not r['inferred']:
            N.anchors[cell(r['lat'], r['lng'])][r['lat'], r['lng']] = r['city']
    print('base', len(before), 'after manual decisions', len(directory.records), flush=True)
    idx, places, sources = B.AddressIndex(), Places(), {}
    if a.addresses:
        for hn, street, x, y in N.db(a.addresses).execute('SELECT housenumber,street,lat,lng FROM address'):
            idx.add(hn, street, x, y)

    state = json.loads(gzip.decompress(a.state.read_bytes())) if a.state and a.state.exists() else dict(release='', missing={})
    release, seen = state['release'], set()
    if a.overture:
        release, rows = overture_rows(a.overture)
        feed(directory, places, idx, rows, 'overture', seen)
        sources['Overture Maps'] = release
        print('overture', release, dict(stats), flush=True)
    if a.pocket:
        feed(directory, places, idx, pocket_rows(a.pocket), 'osm', seen)
    feed(directory, places, idx, municipal_rows(MANUAL / 'municipal-static.json'), 'muni', seen)
    if a.municipal:
        feed(directory, places, idx, municipal_rows(a.municipal), 'muni', seen)
        sources['עיריית תל אביב-יפו'] = json.loads(a.municipal.read_text(encoding='utf-8'))['date']
    if all((a.data / f).exists() for f in ('banks.json', 'mot.json', 'fuel.json')):
        for origin, row in N.official(a.data):
            row.update(country=None, closed=False)
            feed(directory, places, idx, [row], origin, seen)
        sources['data.gov.il'] = time.strftime('%Y-%m-%d')

    # businesses that only Overture knew and that it no longer lists
    missing = {}
    if a.overture and release != state['release']:
        for r in directory.records:
            if r['sources'] == ['Overture Maps'] and r['src_id'] not in seen:
                missing[r['src_id']] = state['missing'].get(r['src_id'], 0) + 1
    else:
        missing = state['missing']
    leaving = sorted((r for r in directory.records if missing.get(r['src_id'], 0) >= MISSES), key=lambda r: (bool(r['phones']), bool(r['addr']), r['src_id']))
    leaving = {r['src_id'] for r in leaving[:MISSING_PER_RUN]}
    keep, removed = [], []
    for r in directory.records:
        gone = 'closed' if r.get('closed') else 'missing' if r['src_id'] in leaving else None
        (removed.append((uid_of(r), r['name'], r['city'], gone)) if gone else keep.append(r))
    stats['missing_once_or_more'] = len(missing)
    missing = {k: v for k, v in missing.items() if k not in leaving}

    added = [r for r in keep if uid_of(r) not in before]
    n, phones0, phones1 = len(before), sum(p for *_, p in before.values()), sum(bool(r['phones']) for r in keep)
    problems = []
    if len(added) > LIMITS['added'] * n: problems.append(f'{len(added)} additions')
    if len(removed) > LIMITS['removed'] * n: problems.append(f'{len(removed)} removals')
    if phones1 < LIMITS['phones'] * phones0: problems.append(f'phones dropped from {phones0} to {phones1}')
    if len({r['src_id'] for r in keep}) != len(keep): problems.append('duplicate uid')
    if problems:
        print('STOPPED, the change is larger than allowed:', '; '.join(problems), dict(stats))
        raise SystemExit(2)

    a.out.mkdir(parents=True)
    work = a.out / 'work.db'
    names = meta.get('sources', '')
    if a.overture and 'Overture' not in names: names += f' · Overture {release}'
    else: names = re.sub(r'Overture \S+', f'Overture {release}', names)
    if 'עיריית' not in names: names += MUNICIPAL_CREDIT
    B.DB_VERSION = 5
    B.write_db(keep, TH.load(str(HERE / 'thesaurus.txt')), str(work), stats, dict(sources=names, attribution=meta['attribution']))
    alive = {uid_of(r) for r in keep}
    stamp = K.compact(work, a.out / 'poi.db', {o: u for o, u in aliases.items() if u in alive})
    K.compress(a.out / 'poi.db', a.out / 'poi.db.xz')
    (a.out / 'db_version.txt').write_text(stamp, encoding='utf-8')
    (a.out / 'state.json.gz').write_bytes(gzip.compress(json.dumps(dict(release=release, missing=missing)).encode(), mtime=0))
    per_city = collections.Counter(r['city'] for r in added)
    report = dict(built=time.strftime('%Y-%m-%d'), sources=sources, places_before=n, places=len(keep), added=len(added), removed=len(removed),
                  with_phone_before=phones0, with_phone=phones1, localities=len({r['city'] for r in keep}), new_localities=sorted({r['city'] for r in keep} - {c for _, c, _ in before.values()}),
                  added_by_city=dict(per_city.most_common(40)), added_by_category=dict(collections.Counter(r['cat'] for r in added).most_common()),
                  removed_list=[x[1:] for x in removed][:300], stats={k: v for k, v in sorted(stats.items()) if v},
                  database=dict(stamp=stamp, sha256=__import__('hashlib').sha256((a.out / 'poi.db').read_bytes()).hexdigest(), xz_bytes=(a.out / 'poi.db.xz').stat().st_size))
    (a.out / 'report.json').write_text(json.dumps(report, ensure_ascii=False, indent=1), encoding='utf-8')
    (a.out / 'added.tsv').write_text(''.join('\t'.join([r['name'], r['cat'], r['city'], r['addr'] or '', r['phones'][0][0] if r['phones'] else '', ' · '.join(r['sources'])]) + '\n'
                                             for r in sorted(added, key=lambda r: (r['city'], r['name']))), encoding='utf-8')
    work.unlink()
    print(json.dumps({k: report[k] for k in ('places_before', 'places', 'added', 'removed', 'with_phone_before', 'with_phone', 'localities', 'database')}, ensure_ascii=False))


if __name__ == '__main__':
    main()
