#!/usr/bin/env python3
"""Refresh app/assets/kashrut.tsv from the public certificate search of the religious councils (one request for the whole country).

Columns: certificate-holder id at the source (0 = none), uid of the business, source, level, types, valid until, checked on, body, url.
  * a listing with an id gets its current certificate
  * when there is no current certificate the last one stays, and the app shows that it ended and when
  * a business is linked to a new listing only when name, street, number and locality are all identical and the match is unique
"""
import argparse
import collections
import datetime as dt
import json
import re
import sqlite3
import urllib.request
from pathlib import Path

HOME = 'https://shirathayam.m-datit.org.il/pirsumsite'
API = 'https://shirathayam.m-datit.org.il/Data/Site/SearchPirsumSite'
SOURCE = 'שירת הים'
TYPES = {'1': 'חלבי', '2': 'בשרי', '3': 'פרווה'}
NOT_A_SHOP = re.compile(r'מחלקה|פינה חלבית|מפעל|פסח|זמני|דוכן|מטבח בלבד')


def date(x):
    m = re.search(r'Date\((\d+)', str(x))
    return dt.datetime.fromtimestamp(int(m[1]) / 1000).date().isoformat() if m else ''


def label(c, k):
    return (c.get(k) or {}).get('Name') or ''


def fetch():
    req = urllib.request.Request(API, headers={'User-Agent': 'nekudot-iniyan updater'})
    with urllib.request.urlopen(req, timeout=240) as r:
        items = json.loads(r.read())['RetVal']
    if len(items) < 5000:
        raise SystemExit(f'only {len(items)} listings, refusing to continue')
    out = []
    for t in items:
        # names, addresses and certificates only; supervisors and phone numbers of people are not read
        certs = [dict(level=label(c, 'KosherLevel'), food=label(c, 'KosherType'), until=date(c['ValidTo'])) for c in t.get('lstKosherCertificateIssued') or []
                 if label(c, 'KosherCertificateType') == 'קבוע' and c['State'] == 1 and not (c['CertificateRemark'] or c['Comment'])
                 and not label(c, 'CertificatePassoverRemarkType')]
        out.append(dict(id=int(t['ID']), name=t['SiteName'] or '', city=t['CityName'] or '', addr=t['SiteAddress'] or '', certs=certs))
    return out


def norm(s):
    return re.sub('[^א-ת0-9a-z]', '', (s or '').lower())


def brand(s):
    return norm(re.sub(r'\s+בע["״]?מ$', '', (s or '').strip()))


def address(a, city):
    a = re.sub(r',?\s+(?:Israel|ישראל)$', '', ' '.join((a or '').split())).strip(' ,')
    a = re.sub(r'[, ]+' + re.escape(city).replace(r'\ ', r'[ -]') + r'$', '', a).strip(' ,')
    a = re.sub(r'^(\d+)\s+([^0-9]+)$', r'\2 \1', a)
    a = re.sub(r"^(?:רחוב |רח['׳] |שדרות |שד['׳] )", '', a)
    m = re.fullmatch(r'([^0-9]+?)\s*(\d{1,4})\s*([א-תa-zA-Z]?)', a)
    return (norm(city).replace('קריית', 'קרית'), norm(m[1]), m[2], m[3]) if m and norm(m[1]) else None


def current(item, today):
    """the one certificate in force, or None when there is none or when several disagree"""
    live = [c for c in item['certs'] if c['until'] >= today and c['level']]
    if not live:
        return None
    best = max(live, key=lambda c: c['until'])
    return best if len({(c['level'], c['food']) for c in live}) == 1 else None


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('db', type=Path, help='the new compact poi.db')
    ap.add_argument('tsv', type=Path)
    ap.add_argument('--out', type=Path)
    ap.add_argument('--input', type=Path, help='a saved answer instead of the live site')
    ap.add_argument('--checked', help='the date of --input')
    a = ap.parse_args()
    today = dt.date.today().isoformat()
    rows = [line.split('\t') for line in a.tsv.read_text(encoding='utf-8').splitlines() if line.strip()]
    if any(len(r) != 9 for r in rows):
        raise SystemExit('kashrut.tsv: 9 columns expected')
    con = sqlite3.connect(a.db.resolve().as_uri() + '?mode=ro', uri=True)
    alias = dict(con.execute('SELECT old,uid FROM alias'))
    food = {u: (n, ad, c) for u, n, ad, c in con.execute('SELECT p.uid,p.name,p.addr,c.name FROM poi p JOIN city c ON c.id=p.city_id WHERE p.grp_id=1')}
    items = json.loads(a.input.read_text(encoding='utf-8')) if a.input else fetch()
    byid = {t['id']: t for t in items}
    stats, out = collections.Counter(), []

    def fill(r, cert):
        r[3], r[4], r[5], r[6] = cert['level'], ','.join(TYPES[x] for x in cert['food'].split(',') if x in TYPES), cert['until'], a.checked or today
        return r
    for r in rows:
        r[1] = str(alias.get(int(r[1]), int(r[1])))
        if int(r[1]) not in food:
            stats['business no longer listed'] += 1
            continue
        if int(r[0]) and r[2] == SOURCE:
            cert = current(byid[int(r[0])], today) if int(r[0]) in byid else None
            if cert:
                stats['renewed' if cert['until'] != r[5] else 'unchanged'] += 1
                fill(r, cert)
            else:
                stats['ended' if r[5] < today else 'kept as last seen'] += 1
        else:
            stats['no source id'] += 1
        out.append(r)

    taken = {int(r[1]) for r in out}
    used = {int(r[0]) for r in out}
    where = collections.defaultdict(list)
    for uid, (name, addr, city) in food.items():
        k = address(addr, city)
        if k:
            where[k, brand(name)].append(uid)
    offers = collections.defaultdict(list)
    for t in items:
        k = address(t['addr'], t['city'])
        if k and len(brand(t['name'])) >= 3 and t['id'] not in used and not NOT_A_SHOP.search(t['name']):
            cert = current(t, today)
            if cert:
                offers[k, brand(t['name'])].append((t, cert))
    for key, found in offers.items():
        if len(found) == 1 and len(where.get(key, ())) == 1 and where[key][0] not in taken:
            t, cert = found[0]
            out.append(fill([str(t['id']), str(where[key][0]), SOURCE, '', '', '', '', '', HOME], cert))
            stats['new exact match'] += 1
    target = a.out or a.tsv
    target.write_text(''.join('\t'.join(r) + '\n' for r in out), encoding='utf-8', newline='\n')
    print(len(rows), '->', len(out), dict(stats), 'in force', sum(r[5] >= today for r in out))


if __name__ == '__main__':
    main()
