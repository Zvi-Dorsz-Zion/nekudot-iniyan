#!/usr/bin/env python3
"""Fetch what municipalities publish openly and keep up to date. Output: data/municipal.json (rows for update.py).

Tel Aviv-Yafo, municipal GIS (free reuse with credit, refreshed daily):
  964 licensed businesses, 568 synagogues, 545 mikvaot
Only business data is kept. Names and private phone numbers of rabbis, gabbaim and licence holders are not read.
"""
import argparse
import concurrent.futures as cf
import gzip
import json
import re
import time
import urllib.parse
import urllib.request
from pathlib import Path

TLV = 'https://gisn.tel-aviv.gov.il/arcgis/rest/services/IView2/MapServer'
CITY = 'תל אביב-יפו'


def get(url, tries=4):
    for n in range(tries):
        try:
            req = urllib.request.Request(url, headers={'User-Agent': 'nekudot-iniyan updater', 'Accept-Encoding': 'gzip'})
            with urllib.request.urlopen(req, timeout=90) as r:
                raw = r.read()
            data = json.loads(gzip.decompress(raw) if raw[:2] == b'\x1f\x8b' else raw)
            if 'error' in data:
                raise IOError(data['error'])
            return data
        except Exception:
            if n == tries - 1:
                raise
            time.sleep(2 ** n)


def layer(number, fields):
    base = f'{TLV}/{number}/query?'
    count = get(base + urllib.parse.urlencode(dict(where='1=1', returnCountOnly='true', f='json')))['count']

    def page(offset):
        q = dict(where='1=1', outFields=','.join(fields), outSR=4326, resultOffset=offset, resultRecordCount=1000, f='json')
        return [x['attributes'] | {'geo': x.get('geometry')} for x in get(base + urllib.parse.urlencode(q))['features']]
    with cf.ThreadPoolExecutor(4) as pool:
        rows = [r for part in pool.map(page, range(0, count, 1000)) for r in part]
    if len(rows) != count:
        raise IOError(f'layer {number}: {len(rows)} of {count}')
    return [r for r in rows if r['geo'] and isinstance(r['geo'].get('x'), (int, float))]


# what the licence allows -> category. First match wins; anything else is not a shop or service for the public.
KINDS = [(re.compile(p), c) for p, c in [
    (r'4\.8|פאב|מסבאה|נרגיל|דיסקוטק|מועדון|הימור|קעקוע', None),
    (r'מאפיי?ה|קונדיטורי|ממכר לחם|מכירת לחם|מוצרי מאפה.*מכירה', 'מאפיות ולחם'), (r'גליד', 'גלידריות וקינוחים'),
    (r'4\.2 ?א|מסעדה', 'מסעדות'), (r'בית קפה|תה וקפה', 'בתי קפה'), (r'4\.2 ?[בג]|מזנון|בית אוכל|מכירת כריכים', 'מזון מהיר ופלאפל'),
    (r'4\.7 ?ג|אטליז|מכירת (בשר|דגים|עופות)', 'קצביות ודגים'), (r'פירות וירקות', 'ירקות ופירות'),
    (r'4\.7 ?[בד]|מרכול|מכו?לת|מצרכי מזון', 'סופרמרקטים ומכולות'), (r'קיוסק|ממתקים|פיצוחים|קליית', 'ממתקים ופיצוחים'),
    (r'מרקחת', 'בתי מרקחת'), (r'מספרה', 'מספרות וסלוני יופי'), (r'1\.4 ?א|קוסמטיקה|מניקור', 'קוסמטיקה וטיפוח'),
    (r'מכון כושר|חדר כושר', 'ספורט וכושר'), (r'מלון|אכסני', 'מלונות ואירוח'), (r'אולם שמחות|גן אירועים|אולם אירועים', 'אולמות ואירועים'),
    (r'מוסך|תיקון רכב|פחחות', 'מוסכים וחלפים'), (r'וטרינר', 'וטרינרים'), (r'מכבסה|קבלת בגדים|ניקוי יבש', 'בעלי מקצוע ושירותי בית'),
]]
BY_NAME = [(re.compile(p, re.I), c) for p, c in [
    (r'פיצה|פיצרי|pizza', 'פיצריות'), (r'מאפי[יה]|מאפית|קונדיטורי|bakery|בייקרי', 'מאפיות ולחם'), (r'גליד|gelat', 'גלידריות וקינוחים'),
    (r'קפה|coffee|cafe|אספרסו', 'בתי קפה'), (r'פלאפל|שווארמה|שניצל|בורגר|סביח|חומוס|burger', 'מזון מהיר ופלאפל')]]
FOOD = {'מסעדות', 'בתי קפה', 'מזון מהיר ופלאפל', 'מאפיות ולחם', 'גלידריות וקינוחים', 'ממתקים ופיצוחים'}


def row(key, name, cat, r, street, phone=None, hours=None, sub=None, alt=None):
    return dict(key=key, name=name, cat=cat, sub=sub, alt=alt, city=CITY, address=street, phone=phone or '', hours=hours, lat=r['geo']['y'], lng=r['geo']['x'], source='muni_tlv')


def clean(s):
    return re.sub(r'\s+', ' ', s or '').strip(' -.,')


def businesses(today):
    for r in layer(964, ['oid_rishayon', 'ms_esek_rashi', 'ms_esek_mishne', 't_shem_esek', 't_hesber_mahut_esek', 'taarich_tokef', 'shem_rechov']):
        name, end = clean(r['t_shem_esek']), (r['taarich_tokef'] or '')[:10]
        # old "permanent" licences (2999) were never cleaned up; only dated licences in force say that the place is active
        if len(name) < 2 or not today <= end < '2100':
            continue
        kind = next((c for rx, c in KINDS if rx.search(r['t_hesber_mahut_esek'] or '')), None)
        if not kind:
            continue
        if kind in FOOD:
            kind = next((c for rx, c in BY_NAME if rx.search(name)), kind)
        yield row(f"tlv964|{r['ms_esek_rashi']}|{r['ms_esek_mishne']}", re.sub(r'\s*בע["״\']{1,2}מ\.?$', '', name), kind, r, clean(r['shem_rechov']))


NUSACH = [('אשכנז', 'נוסח אשכנז'), ('ספרדי', 'עדות המזרח'), ('מזרח', 'עדות המזרח'), ('ספרד', 'נוסח ספרד'), ('תימ', 'נוסח תימן'), ('חב', 'נוסח חב"ד')]


def synagogues():
    for r in layer(568, ['oid_cneset', 'name_bet_cneset', 'name_str', 'bait', 'nosah', 'tel_bet_cneset', 'daily_shaharit', 'UniqueId']):
        name = clean(r['name_bet_cneset'])
        if not name:
            continue
        if not re.search(r'כנסת|מדרש|ישיב|כולל', name):
            name = 'בית כנסת ' + name
        nusach = next((v for k, v in NUSACH if k in (r['nosah'] or '')), None)
        times = clean(r['daily_shaharit'])
        yield row(f"tlv568|{r['UniqueId']}", name, 'בתי כנסת', r,
                  clean(f"{r['name_str'] or ''} {r['bait'] or ''}"), r['tel_bet_cneset'], f'ימי חול: {times} (לפי העירייה)' if len(times) > 6 else None, sub=nusach)


def mikvaot():
    for r in layer(545, ['oid_mikve', 'shem_rechov', 'ms_bait', 'shem_mikve', 'nashim', 'gvarim', 'kelim', 'telephone']):
        who = [t for f, t in (('nashim', 'נשים'), ('gvarim', 'גברים'), ('kelim', 'כלים')) if clean(r[f]) == 'קיים']
        yield row(f"tlv545|{r['oid_mikve']}", 'מקווה ' + clean(r['shem_mikve']), 'מוסדות דת וקהילה', r,
                  clean(f"{r['shem_rechov'] or ''} {r['ms_bait'] or ''}"), r['telephone'], sub='מקווה', alt=('מקווה ל' + ', '.join(who)) if who else None)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('out', type=Path)
    a = ap.parse_args()
    today = time.strftime('%Y-%m-%d')
    rows = [*businesses(today), *synagogues(), *mikvaot()]
    if len(rows) < 1000:
        raise SystemExit(f'only {len(rows)} municipal rows')
    a.out.write_text(json.dumps(dict(date=today, rows=rows), ensure_ascii=False), encoding='utf-8')
    print(len(rows))


if __name__ == '__main__':
    main()
