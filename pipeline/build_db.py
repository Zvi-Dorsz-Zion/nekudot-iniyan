#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Data pipeline of "נקודות עניין":

  sources -> Extraction -> Normalization -> Deduplication -> Validation -> Enrichment -> SQLite (assets/poi.db) -> APK

  python3 build_db.py --mapsi data/mapsi.sqlite --out ../app/assets/poi.db --report ../build/report.json

Rules: nothing is invented. A field that the sources do not contain stays NULL. Every record keeps its sources.
New sources are plugged in as `extract_*` adapters that return the common row dict (see extract_mapsi).
"""
import argparse, collections, json, math, os, re, sqlite3, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import cities as C, taxonomy as T, phones as P, hebrew_text as H, thesaurus as TH, hours as HR  # noqa: E402

DB_VERSION = 3
CLAT, CLNG = 0.0012, 0.0014                       # ~130 m grid cells
SRC_LABEL = {'overture': 'Overture Maps', 'osm': 'OpenStreetMap', 'foursquare': 'Foursquare', 'datagov': 'data.gov.il',
             'wikidata': 'Wikidata', 'muni_tlv': 'עיריית תל אביב-יפו', 'muni_jlm': 'עיריית ירושלים', 'muni_net': 'עיריית נתניה', 'muni_ks': 'עיריית כפר סבא', 'factory': 'מאגר מפעלים',
             'edu_kindergartens': 'משרד החינוך – גנים', 'edu_schools': 'משרד החינוך – בתי ספר', 'bank_branches': 'סניפי בנקים',
             'gas_stations': 'מאגר תחנות דלק', 'tourist_information': 'מידע תיירים'}
REGION = {'בני ברק': 'מרכז', 'פתח תקווה': 'מרכז', 'אלעד': 'מרכז', 'לוד': 'מרכז', 'כפר חב"ד': 'מרכז', 'מודיעין עילית': 'מרכז',
          'נתניה': 'מרכז', 'עמנואל': 'מרכז', 'ירושלים': 'ירושלים והסביבה', 'בית שמש': 'ירושלים והסביבה',
          'ביתר עילית': 'ירושלים והסביבה', 'קריית יערים': 'ירושלים והסביבה', 'צפת': 'צפון', 'טבריה': 'צפון', 'רכסים': 'צפון',
          'אשדוד': 'דרום', 'קריית גת': 'דרום', 'אופקים': 'דרום', 'נתיבות': 'דרום', 'קריית מלאכי': 'דרום'}
INSTITUTIONAL = {'בתי כנסת', 'ישיבות וכוללים', 'תלמודי תורה וחדרים', 'גני ילדים', 'בתי ספר', 'מוסדות דת וקהילה',
                 'גמ"חים וארגוני חסד', 'בתי עלמין והלוויות', 'רשויות ומוסדות ממשלתיים', 'פארקים וטבע', 'תרבות ומוזיאונים',
                 'ספריות', 'בתי חולים', 'קופות חולים', 'משטרה והצלה', 'דואר ושליחויות', 'מכללות והכשרה מקצועית',
                 'תחבורה ציבורית', 'ארגונים ועמותות', 'חניונים'}
PLACEHOLDER = re.compile(r'^(גן ילדים|גן|בית ספר|בי"ס|ישיבת|ישיבה|כולל|תלמוד תורה|אולפנה|אולפנת|סמינר)?\s*[-–:]?\s*[\d/\\.\- ]*$')
JUNK_NAMES = {'ללא שם', 'לא ידוע', 'unknown', 'null', 'none', 'n/a', 'test', 'undefined', 'שם', 'עסק', 'חנות', 'מקום'}
_TAG = re.compile(r'<[^>]+>')
_ZW = re.compile('[\u200b-\u200f\u202a-\u202e\u2066-\u2069\ufeff]')
_PFX_DASH = re.compile(r'^(ישיבת|ישיבה|בית ספר|בי"ס|גן ילדים|כולל|תלמוד תורה|אולפנת|אולפנה|סמינר)\s*[-–]\s*')


# ------------------------------------------------------------------------------------------------ helpers
def dist_m(alat, alng, blat, blng):
    dy = (blat - alat) * 110574.0
    dx = (blng - alng) * 111320.0 * math.cos(math.radians((alat + blat) / 2))
    return math.hypot(dx, dy)


def cell(lat, lng):
    return (int(math.floor(lat / CLAT)), int(math.floor(lng / CLNG)))


def clean_name(s):
    if not s:
        return None
    s = _ZW.sub('', _TAG.sub(' ', str(s)))
    s = re.sub(r'https?://\S+|www\.\S+', ' ', s)
    s = re.sub(r'(\+?\d[\d\- ]{7,}\d)', ' ', s)                   # phone numbers inside names
    s = ' '.join(s.split()).strip(' -–|,;:·•')
    s = _PFX_DASH.sub(lambda m: m.group(1) + ' ', s)
    return s or None


def valid_name(n):
    if not n or len(n) < 2 or len(n) > 110:
        return False
    if not any(ch.isalpha() for ch in n):
        return False
    if n.strip().lower() in JUNK_NAMES:
        return False
    if PLACEHOLDER.match(n.strip()):
        return False
    core = re.sub(r'גן ילדים|גן|בית ספר|בי"ס|ישיבת|ישיבה|כולל|תלמוד תורה|אולפנה|אולפנת|סמינר|מעון|פעוטון', ' ', n)
    if not re.search(r'[A-Za-z\u05d0-\u05ea]', core):                # nothing but a generic word + numbers
        return False
    return True


def clean_site(u):
    if not u:
        return None
    u = str(u).strip()
    if ' ' in u:
        u = u.split()[0]
    if len(u) > 300:
        return None
    if not re.match(r'^https?://', u, re.I):
        if re.match(r'^(www\.)?[\w-]+(\.[\w-]+)+(/.*)?$', u):
            u = 'https://' + u
        else:
            return None
    return u


class AddressIndex:
    """OSM / data.gov.il address points: used ONLY to replace Cyrillic/Arabic-script street names of a record by the
    Hebrew street of an address point with the same house number within 45 m."""

    def __init__(self):
        self.g = collections.defaultdict(list)

    def add(self, hn, street, lat, lng):
        if hn and street:
            self.g[cell(lat, lng)].append((str(hn).strip(), street.strip(), lat, lng))

    def lookup(self, addr, lat, lng):
        m = re.search(r'\d+[א-ת]?', addr or '')
        if not m:
            return None
        hn = m.group(0)
        cx, cy = cell(lat, lng)
        best, bd = None, 46.0
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                for (h, street, la, lo) in self.g.get((cx + dx, cy + dy), ()):
                    if h == hn:
                        d = dist_m(lat, lng, la, lo)
                        if d < bd and re.search(r'[\u05d0-\u05ea]', street):
                            best, bd = street, d
        return f'{best} {hn}' if best else None


def clean_address(a, city, lat, lng, idx, st):
    if not a:
        return None
    a = ' '.join(_ZW.sub('', _TAG.sub(' ', str(a))).split()).strip(' ,;-')
    a = re.sub(r'\s*,?\s*(ישראל|israel)\s*$', '', a, flags=re.I)
    if city:
        a = re.sub(r',?\s*' + re.escape(city) + r'\s*$', '', a)
    if not a or len(a) < 2 or re.fullmatch(r'[\d\W]+', a):
        return None
    if re.search(r'[\u0400-\u04ff\u0600-\u06ff]', a):             # Cyrillic / Arabic script in a Hebrew guide
        g = idx.lookup(a, lat, lng)
        st['address_foreign_script_' + ('geocoded' if g else 'dropped')] += 1
        return g
    return a[:120]


# ------------------------------------------------------------------------------------------------ 1. extraction
def extract_mapsi(path, st):
    """Adapter for the public prebuilt database `mapsi.sqlite` (mapsi-data v1: OSM, Overture, Foursquare OS Places,
    data.gov.il, Wikidata).  Returns (rows by id, AddressIndex)."""
    con = sqlite3.connect(f'file:{path}?mode=ro', uri=True)
    con.row_factory = sqlite3.Row
    cols = ('id,name_primary,name_he,name_en,category,lat,lng,address,city,phone,website,hours,'
            'sources,source_count,confidence')
    rows = {}
    labels = [r[0] for r in con.execute('select distinct city from business where city is not null') if C.lookup(r[0])]
    q = ','.join('?' * len(labels))
    for r in con.execute(f'select {cols} from business where city in ({q})', labels):
        rows[r['id']] = dict(r)
    st['extracted_by_city_label'] = len(rows)
    idx = AddressIndex()
    for c in C.CITIES:                                              # geographic windows: unlabeled rows + voting neighbours
        rad = min(max(c['rmax_m'], 3000) + 500, 10000)
        dlat = rad / 110574.0
        dlng = rad / (111320.0 * math.cos(math.radians(c['lat'])))
        box = (c['lat'] - dlat, c['lat'] + dlat, c['lng'] - dlng, c['lng'] + dlng)
        for r in con.execute(f'select {cols} from business where lat between ? and ? and lng between ? and ?', box):
            rows.setdefault(r['id'], dict(r))
        for r in con.execute('select housenumber,street,lat,lng from address where lat between ? and ? and lng between ? and ?', box):
            idx.add(r['housenumber'], r['street'], r['lat'], r['lng'])
    st['extracted_total_rows'] = len(rows)
    return rows, idx


# ------------------------------------------------------------------------------------------------ 2. city assignment
def assign_cities(rows, st):
    grid = collections.defaultdict(list)
    for r in rows.values():
        lab = (r['city'] or '').strip()
        if lab:
            tc = C.lookup(lab)
            grid[cell(r['lat'], r['lng'])].append((r['lat'], r['lng'], tc['name'] if tc else C.norm_label(lab)))
    out = {}
    for r in rows.values():
        lab = (r['city'] or '').strip()
        tc = C.lookup(lab) if lab else None
        if tc:
            d = dist_m(tc['lat'], tc['lng'], r['lat'], r['lng'])
            lr = tc.get('lat_range')
            if d > tc['rmax_m'] or (lr and not (lr[0] <= r['lat'] <= lr[1])):
                st['drop:city_label_far_from_city'] += 1
                continue
            out[r['id']] = (tc['name'], False)
        elif not lab:
            cx, cy = cell(r['lat'], r['lng'])
            neigh = []
            for dx in (-1, 0, 1):
                for dy in (-1, 0, 1):
                    for (la, lo, lb) in grid.get((cx + dx, cy + dy), ()):
                        d = dist_m(r['lat'], r['lng'], la, lo)
                        if d <= 130:
                            neigh.append((d, lb))
            neigh.sort()
            neigh = neigh[:12]
            votes = collections.Counter(lb for _, lb in neigh)
            top, n_top = votes.most_common(1)[0] if votes else (None, 0)
            chosen = None
            if len(neigh) >= 3 and n_top / len(neigh) >= 0.7 and top in C.BY_NAME:
                chosen = top
            else:
                for c in C.CITIES:
                    if c['infer_m'] and dist_m(c['lat'], c['lng'], r['lat'], r['lng']) <= c['infer_m'] and (not neigh or top == c['name']):
                        chosen = c['name']
                        break
            if chosen:
                out[r['id']] = (chosen, True)
                st['city_inferred_from_location'] += 1
            else:
                st['skip:no_city_outside_targets'] += 1
    return out


# ------------------------------------------------------------------------------------------------ 3. normalization
def build_record(r, city, inferred, idx, st):
    n_he, n_p, n_en = clean_name(r['name_he']), clean_name(r['name_primary']), clean_name(r['name_en'])
    name = n_he if (n_he and H.has_hebrew(n_he)) else (n_p or n_en or n_he)
    if not name or not valid_name(name):
        st['drop:invalid_or_placeholder_name'] += 1
        return None
    alt = n_en if (n_en and n_en != name and not H.has_hebrew(n_en) and H.normalize(n_en) != H.normalize(name)) else None
    cat, sub = T.classify(r['category'], name, r['sources'])
    if cat == 'exclude':
        st['drop:category_' + sub.replace('/', '_')] += 1
        return None
    if cat is None:
        cat, sub = 'שונות', None
        st['category_unmapped_to_misc'] += 1
    plist, rej = P.parse(r['phone'])
    st['phone_fragments_rejected'] += rej
    hrs = HR.translate(r['hours']) if r['hours'] else None
    if r['hours'] and not hrs:
        hrs = r['hours'].strip()[:90]
        st['hours_kept_raw'] += 1
    srcs = []
    for s in (r['sources'] or '').split(','):
        s = s.strip()
        lab = SRC_LABEL.get(s, s)
        if s and lab not in srcs:
            srcs.append(lab)
    return {'src_id': r['id'], 'name': name, 'alt': alt, 'cat': cat, 'sub': sub, 'raw_cat': r['category'],
            'addr': clean_address(r['address'], city, r['lat'], r['lng'], idx, st), 'city': city, 'inferred': inferred,
            'lat': float(r['lat']), 'lng': float(r['lng']), 'phones': plist, 'web': clean_site(r['website']),
            'hours': hrs, 'sources': srcs, 'sc': int(r['source_count'] or 1), 'conf': float(r['confidence'] or 0.5)}


# ------------------------------------------------------------------------------------------------ 4. deduplication
def _prep(rec):
    rec['nn'] = H.normalize(rec['name'])
    rec['ts'] = {H.stem_key(t) for t in H.tokens(rec['nn']) if len(t) >= 2}
    rec['grp'] = T.CATS[rec['cat']][0]


def name_sim(a, b):
    if a['nn'] == b['nn']:
        return 1.0
    A, B = a['ts'], b['ts']
    if not A or not B:
        return 0.0
    j = len(A & B) / len(A | B)
    small, big = (A, B) if len(A) <= len(B) else (B, A)
    if small <= big and sum(len(x) for x in small) >= 4:
        j = max(j, 0.7)
    return j


def compatible(a, b):
    return a['grp'] == b['grp'] or a['cat'] in T.GENERIC_CATS or b['cat'] in T.GENERIC_CATS


def dedupe(recs, st):
    n = len(recs)
    for r in recs:
        _prep(r)
    parent = list(range(n))

    def find(x):
        while parent[x] != x:
            parent[x] = parent[parent[x]]
            x = parent[x]
        return x

    def union(i, j):
        a, b = find(i), find(j)
        if a != b:
            parent[b] = a
            return True
        return False

    grid = collections.defaultdict(list)
    for i, r in enumerate(recs):
        grid[cell(r['lat'], r['lng'])].append(i)
    same_place = 0
    for i, r in enumerate(recs):
        cx, cy = cell(r['lat'], r['lng'])
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                for j in grid.get((cx + dx, cy + dy), ()):
                    if j <= i:
                        continue
                    o = recs[j]
                    if dist_m(r['lat'], r['lng'], o['lat'], o['lng']) <= 60 and name_sim(r, o) >= 0.6 and compatible(r, o):
                        same_place += union(i, j)
    by_phone = collections.defaultdict(list)
    for i, r in enumerate(recs):
        for (_, digits, kind) in r['phones']:
            if kind in (P.KIND_MOBILE, P.KIND_LANDLINE, P.KIND_VOIP):
                by_phone[digits].append(i)
    same_phone = 0
    for digits, ids in by_phone.items():
        if 1 < len(ids) <= 3:
            for a in range(len(ids)):
                for b in range(a + 1, len(ids)):
                    i, j = ids[a], ids[b]
                    ra, rb = recs[i], recs[j]
                    if dist_m(ra['lat'], ra['lng'], rb['lat'], rb['lng']) <= 250 and name_sim(ra, rb) >= 0.34 and compatible(ra, rb):
                        same_phone += union(i, j)
    # same normalised name + same street address in the same city = the same place even if one source geocoded it a little off
    by_addr = collections.defaultdict(list)
    for i, r in enumerate(recs):
        if r['addr']:
            by_addr[(r['nn'], H.normalize(r['addr']), r['city'])].append(i)
    same_addr = 0
    for ids in by_addr.values():
        for a in range(1, len(ids)):
            for b in range(a):
                i, j = ids[a], ids[b]
                if dist_m(recs[i]['lat'], recs[i]['lng'], recs[j]['lat'], recs[j]['lng']) <= 400:
                    same_addr += union(i, j)
    st['dedupe_merged_same_address_same_name'] = same_addr
    st['dedupe_merged_same_place_similar_name'] = same_place
    st['dedupe_merged_same_phone_similar_name'] = same_phone
    clusters = collections.defaultdict(list)
    for i in range(n):
        clusters[find(i)].append(recs[i])
    return [merge(c) for c in clusters.values()]


def merge(cl):
    if len(cl) == 1:
        return cl[0]
    cl.sort(key=lambda r: (-r['sc'], -r['conf'], -bool(r['phones']), -bool(r['addr']), -H.has_hebrew(r['name']), -len(r['name'])))
    p = dict(cl[0])
    seen = {d for (_, d, _) in p['phones']}
    p['phones'] = list(p['phones'])
    p['sources'] = list(p['sources'])
    for o in cl[1:]:
        for ph in o['phones']:
            if ph[1] not in seen:
                seen.add(ph[1])
                p['phones'].append(ph)
        for k in ('addr', 'web', 'hours', 'alt', 'sub'):
            if not p.get(k) and o.get(k):
                p[k] = o[k]
        for s in o['sources']:
            if s not in p['sources']:
                p['sources'].append(s)
        if p['cat'] in T.GENERIC_CATS and o['cat'] not in T.GENERIC_CATS:
            p['cat'], p['sub'] = o['cat'], o['sub']
        p['conf'] = max(p['conf'], o['conf'])
    p['sc'] = max(p['sc'], len(p['sources']))
    p['merged'] = len(cl)
    return p


# ------------------------------------------------------------------------------------------------ 5/6. validation + enrichment
def validate(recs, st):
    keep = []
    for r in recs:
        has_contact = bool(r['phones'] or r['addr'] or r['web'])
        if r['cat'] == 'שונות' and not (r['phones'] or r['addr']):
            st['drop:misc_without_contact'] += 1
            continue
        if r['cat'] == 'שונות' and not r['raw_cat'] and not (r['phones'] and r['sc'] >= 2):
            st['drop:no_category_information'] += 1
            continue
        if not (has_contact or r['cat'] in INSTITUTIONAL or r['sc'] >= 2):
            st['drop:no_contact_no_corroboration'] += 1
            continue
        if not (29.4 <= r['lat'] <= 33.4 and 34.2 <= r['lng'] <= 35.95):
            st['drop:coordinates_outside_israel'] += 1
            continue
        keep.append(r)
    return keep


def quality(r):
    q = 0.15 + (0.22 if r['phones'] else 0) + (0.12 if r['addr'] else 0) + (0.08 if r['web'] else 0) + (0.04 if r['hours'] else 0)
    q += min(0.15, 0.05 * (r['sc'] - 1)) + 0.10 * r['conf'] + T.HAREDI_BOOST.get(r['cat'], 0)
    if r['cat'] in ('מפעלים ותעשייה', 'גני ילדים') and not r['phones']:
        q -= 0.08
    q += 0.15 if H.has_hebrew(r['name']) else -0.05                  # Hebrew guide: Hebrew-named places rank first
    return max(0.01, min(1.0, q))


def keywords(r, ckw):
    words, seen = [], set()
    for ws, subs in ckw.get(r['cat'], ()):
        if subs and (r['sub'] or '') not in subs:
            continue
        for w in ws:
            if w not in seen:
                seen.add(w)
                words.append(w)
    return ' '.join(words[:60])


# ------------------------------------------------------------------------------------------------ 7. write SQLite
SCHEMA = """
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);
CREATE TABLE category(id INTEGER PRIMARY KEY, name TEXT NOT NULL, parent_id INTEGER NOT NULL, icon TEXT NOT NULL, ord INTEGER NOT NULL, cnt INTEGER NOT NULL);
CREATE TABLE city(id INTEGER PRIMARY KEY, name TEXT NOT NULL, region TEXT, cnt INTEGER NOT NULL, lat REAL, lng REAL, tier INTEGER);
CREATE TABLE poi(
  id INTEGER PRIMARY KEY, name TEXT NOT NULL, alt TEXT, cat_id INTEGER NOT NULL, grp_id INTEGER NOT NULL, sub TEXT,
  addr TEXT, city_id INTEGER NOT NULL, lat REAL NOT NULL, lng REAL NOT NULL, phone1 TEXT, web TEXT, hours TEXT,
  src TEXT, q REAL NOT NULL, flags INTEGER NOT NULL DEFAULT 0, uid INTEGER NOT NULL);
CREATE TABLE phone(poi_id INTEGER NOT NULL, ord INTEGER NOT NULL, disp TEXT NOT NULL, num TEXT NOT NULL, rev TEXT NOT NULL, kind INTEGER NOT NULL);
CREATE VIRTUAL TABLE fts USING fts4(n, c, a, content="", tokenize=unicode61, prefix="2,3");
CREATE TABLE vocab(id INTEGER PRIMARY KEY, term TEXT NOT NULL, df INTEGER NOT NULL);
CREATE TABLE vgram(g TEXT NOT NULL, vid INTEGER NOT NULL);
CREATE TABLE suggest(norm TEXT NOT NULL, text TEXT NOT NULL, kind INTEGER NOT NULL, w INTEGER NOT NULL);
"""
INDEXES = """
CREATE INDEX poi_city ON poi(city_id, id);
CREATE INDEX poi_cat ON poi(cat_id, id);
CREATE INDEX poi_grp ON poi(grp_id, id);
CREATE INDEX poi_city_cat ON poi(city_id, cat_id, id);
CREATE INDEX poi_geo ON poi(lat, lng);
CREATE INDEX poi_uid ON poi(uid);
CREATE INDEX phone_poi ON phone(poi_id);
CREATE INDEX phone_num ON phone(num);
CREATE INDEX phone_rev ON phone(rev);
CREATE INDEX vocab_term ON vocab(term);
CREATE INDEX vgram_g ON vgram(g);
CREATE INDEX suggest_norm ON suggest(norm);
"""


def grams(t):
    p = '^' + t + '$'
    return {p[i:i + 3] for i in range(len(p) - 2)}


def is_skeleton_key(k):
    return len(k) > 1 and k[0] == 'q' and '\u05d0' <= k[1] <= '\u05ea'


def write_db(recs, th, out, st, meta_extra):
    if os.path.exists(out):
        raise FileExistsError(out)
    con = sqlite3.connect(out)
    con.executescript('PRAGMA temp_store=MEMORY; PRAGMA journal_mode=DELETE; PRAGMA page_size=4096;')
    con.executescript(SCHEMA)
    ckw = TH.category_keywords(th)
    for r in recs:
        if 'q' not in r: r['q'] = quality(r)
    recs.sort(key=lambda r: (-r['q'], r['name']))                    # id == rank by static quality (FTS docid order = quality order)
    cnt_cat = collections.Counter(r['cat'] for r in recs)
    cnt_city = collections.Counter(r['city'] for r in recs)
    grp_ids, cat_ids, nid = {}, {}, 1
    for gi, (g, icon) in enumerate(T.GROUPS):
        if sum(c for k, c in cnt_cat.items() if T.CATS[k][0] == g):
            grp_ids[g] = nid
            con.execute('INSERT INTO category VALUES(?,?,?,?,?,?)',
                        (nid, g, 0, icon, gi, sum(c for k, c in cnt_cat.items() if T.CATS[k][0] == g)))
            nid += 1
    for k, (g, icon) in T.CATS.items():
        if cnt_cat.get(k):
            cat_ids[k] = nid
            con.execute('INSERT INTO category VALUES(?,?,?,?,?,?)', (nid, k, grp_ids[g], icon, 0, cnt_cat[k]))
            nid += 1
    points = collections.defaultdict(list)
    for record in recs:
        points[record['city']].append(record)
    city_ids = {}
    for i, (name, n) in enumerate(sorted(cnt_city.items(), key=lambda kv: (C.BY_NAME[kv[0]]['tier'], getattr(C, "BASE_IDS", {}).get(kv[0], 0), -kv[1])), 1):
        c = C.BY_NAME[name]
        lats = sorted(r['lat'] for r in points[name])
        lngs = sorted(r['lng'] for r in points[name])
        city_ids[name] = i
        con.execute('INSERT INTO city VALUES(?,?,?,?,?,?,?)', (i, name, REGION.get(name), n, lats[len(lats) // 2], lngs[len(lngs) // 2], c['tier']))
    vocab = collections.Counter()
    for i, r in enumerate(recs, 1):
        r['id'] = i
        flags = (1 if r['inferred'] else 0) | (2 if r['phones'] else 0)
        con.execute('INSERT INTO poi VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)',
                    (i, r['name'], r['alt'], cat_ids[r['cat']], grp_ids[T.CATS[r['cat']][0]], r['sub'], r['addr'],
                     city_ids[r['city']], round(r['lat'], 6), round(r['lng'], 6), r['phones'][0][0] if r['phones'] else None,
                     r['web'], r['hours'], ' · '.join(r['sources']), round(r['q'], 4), flags, int(r['src_id'][:12], 16)))
        for o, (disp, digits, kind) in enumerate(r['phones']):
            d = digits.lstrip('+')
            con.execute('INSERT INTO phone VALUES(?,?,?,?,?,?)', (i, o, disp, d, d[::-1], kind))
        doc = (H.index_text((r['name'] + ' ' + (r['alt'] or ''))), H.index_text(r['cat'] + ' ' + (r['sub'] or '') + ' ' + T.CATS[r['cat']][0]),
               H.index_text((r['addr'] or '') + ' ' + r['city']))
        con.execute('INSERT INTO fts(docid,n,c,a) VALUES(?,?,?,?)', (i,) + doc)
        for d in doc:
            for k in set(d.split()):
                if not is_skeleton_key(k):
                    vocab[k] += 1
    for vid, (term, df) in enumerate(sorted(vocab.items()), 1):
        con.execute('INSERT INTO vocab VALUES(?,?,?)', (vid, term, df))
        if len(term) >= 3:
            con.executemany('INSERT INTO vgram VALUES(?,?)', [(g, vid) for g in grams(term)])
    # suggestions: categories, sub-categories, cities, recommended searches (thesaurus `sug:`)
    sug = {}

    def add_sug(text, kind, w):
        k = (H.normalize(text), kind)
        if k[0] and (k not in sug or sug[k][1] < w):
            sug[k] = (text, w)
    for k, n in cnt_cat.items():
        add_sug(k, 1, n + 1000)
    for g in grp_ids:
        add_sug(g, 1, 1500)
    for (sub, n) in collections.Counter(r['sub'] for r in recs if r['sub']).items():
        if n >= 3:
            add_sug(sub, 1, n)
    for name, n in cnt_city.items():
        add_sug(name, 2, n + 500)
    for c in th['concepts']:
        if c['sug'] and any(cat in cat_ids for cat in c['cat']):
            add_sug(c['sug'], 3, 900)
    for (norm, kind), (text, w) in sug.items():
        con.execute('INSERT INTO suggest VALUES(?,?,?,?)', (norm, text, kind, w))
    meta = {'db_version': str(DB_VERSION), 'built_at': time.strftime('%Y-%m-%d'), 'poi_count': str(len(recs)),
            'city_count': str(len(cnt_city)), 'category_count': str(len(cat_ids)), 'vocab_count': str(len(vocab))}
    meta.update(meta_extra)
    con.executemany('INSERT INTO meta VALUES(?,?)', list(meta.items()))
    con.executescript(INDEXES)
    con.execute(f'PRAGMA user_version={DB_VERSION}')
    con.commit()
    con.execute('INSERT INTO fts(fts) VALUES("optimize")')
    con.commit()
    con.execute('VACUUM')
    con.close()


# ------------------------------------------------------------------------------------------------ main
def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--mapsi', required=True)
    ap.add_argument('--out', required=True)
    ap.add_argument('--report', required=True)
    ap.add_argument('--thesaurus', default=os.path.join(HERE, 'thesaurus.txt'))
    a = ap.parse_args()
    t0 = time.time()
    st = collections.Counter()
    th = TH.load(a.thesaurus)
    rows, idx = extract_mapsi(a.mapsi, st)
    print(f'[extract]   {len(rows):,} candidate rows', flush=True)
    cities = assign_cities(rows, st)
    print(f'[city]      {len(cities):,} rows belong to the {len(C.CITIES)} target municipalities '
          f'({st["city_inferred_from_location"]:,} inferred from location)', flush=True)
    recs = []
    for rid, (city, inferred) in cities.items():
        rec = build_record(rows[rid], city, inferred, idx, st)
        if rec:
            recs.append(rec)
    st['normalized_records'] = len(recs)
    print(f'[normalize] {len(recs):,} records', flush=True)
    recs = dedupe(recs, st)
    st['after_dedupe'] = len(recs)
    print(f'[dedupe]    {len(recs):,} records', flush=True)
    recs = validate(recs, st)
    st['final_records'] = len(recs)
    print(f'[validate]  {len(recs):,} records', flush=True)
    os.makedirs(os.path.dirname(os.path.abspath(a.out)), exist_ok=True)
    meta_extra = {'sources': 'mapsi-data v1 (Overture Maps 2026-07-22, OpenStreetMap, Foursquare OS Places, data.gov.il, Wikidata)',
                  'attribution': '© OpenStreetMap contributors (ODbL 1.0) · Overture Maps Foundation · Foursquare Open Source Places · data.gov.il · Wikidata (CC0)'}
    write_db(recs, th, a.out, st, meta_extra)
    # report
    rep = {'seconds': round(time.time() - t0, 1), 'stats': dict(st), 'final': len(recs),
           'per_city': collections.Counter(r['city'] for r in recs).most_common(),
           'per_group': collections.Counter(T.CATS[r['cat']][0] for r in recs).most_common(),
           'per_category': collections.Counter(r['cat'] for r in recs).most_common(),
           'per_source': collections.Counter(s for r in recs for s in r['sources']).most_common(),
           'coverage': {k: sum(1 for r in recs if r[k]) for k in ('phones', 'addr', 'web', 'hours', 'alt', 'sub')},
           'phone_numbers_total': sum(len(r['phones']) for r in recs),
           'phone_kinds': collections.Counter(P.KIND_LABEL[k] for r in recs for (_, _, k) in r['phones']).most_common(),
           'misc_top_raw_categories': collections.Counter(T.leaf_of(r['raw_cat']) or 'NONE' for r in recs if r['cat'] == 'שונות').most_common(25),
           'city_inferred_records': sum(1 for r in recs if r['inferred']),
           'multi_source_records': sum(1 for r in recs if len(r['sources']) > 1)}
    os.makedirs(os.path.dirname(os.path.abspath(a.report)), exist_ok=True)
    with open(a.report, 'w', encoding='utf-8') as f:
        json.dump(rep, f, ensure_ascii=False, indent=1)
    print(f'[done]      {a.out}  ({os.path.getsize(a.out) / 1e6:.1f} MB)  in {rep["seconds"]} s')


if __name__ == '__main__':
    main()
