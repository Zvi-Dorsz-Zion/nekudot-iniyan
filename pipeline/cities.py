# -*- coding: utf-8 -*-
"""Target municipalities (Haredi-majority and mixed cities with a large Haredi community).

For every city:
  aliases   - spellings found in the sources (Hebrew spelling variants + transliterations)
  lat,lng   - approximate centre (used ONLY for validation of labelled rows and for conservative inference)
  rmax_m    - labelled rows farther than this from the centre are rejected (wrong label / wrong coordinates)
  infer_m   - for rows with NO city label: assign this city if within this radius and the nearest labelled
              neighbours do not contradict it (0 = only k-NN voting, never by radius alone)
  tier      - 1 = Haredi-majority city, 2 = city with a large Haredi community
"""
import re

CITIES = [
    dict(name='בני ברק', tier=1, lat=32.0840, lng=34.8338, rmax_m=3800, infer_m=0,
         aliases=['בני ברק', 'bnei brak', 'bnei-brak', 'bney brak', 'bene beraq', 'bney braq', 'bene - beraq', 'bnei brak tel aviv']),
    dict(name='ירושלים', tier=1, lat=31.7780, lng=35.2150, rmax_m=13000, infer_m=0, lat_range=(31.715, 31.875),
         aliases=['ירושלים', 'jerusalem', 'yerushalayim', 'jerusalem israel']),
    dict(name='בית שמש', tier=1, lat=31.7480, lng=34.9890, rmax_m=7000, infer_m=0,
         aliases=['בית שמש', 'beit shemesh', 'bet shemesh', 'beit-shemesh', 'ramat beit shemesh', 'ramat bet shemesh',
                  'ramat bet shemesh a', 'ramat bet shemesh b', 'רמת בית שמש', 'רמת בית שמש א', 'רמת בית שמש ב', 'רמת בית שמש ג']),
    dict(name='ביתר עילית', tier=1, lat=31.6940, lng=35.1170, rmax_m=3200, infer_m=1500,
         aliases=['ביתר עילית', 'ביתר', 'beitar illit', 'betar ilit', 'beitar ilit', 'betar illit']),
    dict(name='מודיעין עילית', tier=1, lat=31.9350, lng=35.0430, rmax_m=3800, infer_m=1700,
         aliases=['מודיעין עילית', 'modiin illit', 'modi in illit', 'קרית ספר', 'קריית ספר', 'kiryat sefer', 'kiryat sepher']),
    dict(name='אלעד', tier=1, lat=32.0520, lng=34.9510, rmax_m=3200, infer_m=1500,
         aliases=['אלעד', 'elad', 'el ad']),
    dict(name='רכסים', tier=1, lat=32.7420, lng=35.0940, rmax_m=3200, infer_m=1200,
         aliases=['רכסים', 'rekhasim', 'rechasim', 'rkasim']),
    dict(name='עמנואל', tier=1, lat=32.1660, lng=35.1500, rmax_m=2500, infer_m=900,
         aliases=['עמנואל', 'imanuel', 'immanuel', 'imanu el', 'emmanuel']),
    dict(name='קריית יערים', tier=1, lat=31.8085, lng=35.1115, rmax_m=2500, infer_m=0,
         aliases=['קריית יערים', 'קרית יערים', 'טלז סטון', 'telz stone', 'kiryat yearim', 'kiryat ye arim', 'קריית יערים מוסד']),
    dict(name='צפת', tier=2, lat=32.9646, lng=35.4960, rmax_m=5500, infer_m=0,
         aliases=['צפת', 'safed', 'tzfat', 'zefat', 'safed tzfat', 'tzfat safed']),
    dict(name='נתיבות', tier=2, lat=31.4210, lng=34.5890, rmax_m=5000, infer_m=0,
         aliases=['נתיבות', 'netivot']),
    dict(name='טבריה', tier=2, lat=32.7940, lng=35.5300, rmax_m=6000, infer_m=0,
         aliases=['טבריה', 'tiberias', 'teverya', 'tveria']),
    dict(name='אשדוד', tier=2, lat=31.8040, lng=34.6550, rmax_m=10000, infer_m=0,
         aliases=['אשדוד', 'ashdod']),
    dict(name='נתניה', tier=2, lat=32.3320, lng=34.8600, rmax_m=9500, infer_m=0,
         aliases=['נתניה', 'netanya']),
    dict(name='פתח תקווה', tier=2, lat=32.0870, lng=34.8870, rmax_m=9500, infer_m=0,
         aliases=['פתח תקווה', 'פתח תקוה', 'petah tikva', 'petach tikva', 'petah tikwa', 'petakh tikva']),
    dict(name='קריית גת', tier=2, lat=31.6100, lng=34.7640, rmax_m=6500, infer_m=0,
         aliases=['קריית גת', 'קרית גת', 'kiryat gat', 'kiryat gath']),
    dict(name='אופקים', tier=2, lat=31.3130, lng=34.6200, rmax_m=5000, infer_m=0,
         aliases=['אופקים', 'ofakim']),
    dict(name='קריית מלאכי', tier=2, lat=31.7290, lng=34.7440, rmax_m=4500, infer_m=0,
         aliases=['קריית מלאכי', 'קרית מלאכי', 'kiryat malachi', 'kiryat malakhi']),
    dict(name='לוד', tier=2, lat=31.9510, lng=34.8950, rmax_m=6500, infer_m=0,
         aliases=['לוד', 'lod', 'lydda']),
    dict(name='כפר חב"ד', tier=2, lat=31.9600, lng=34.8560, rmax_m=2800, infer_m=0,
         aliases=['כפר חבד', 'kfar chabad', 'kfar habad', 'kefar habad']),
]

_PUNCT = re.compile(r"[\"'`´’‘“”״׳.,()\[\]]")


def norm_label(s):
    """normalise a raw city label for alias lookup"""
    if not s:
        return ''
    s = _PUNCT.sub('', s.lower())
    s = s.replace('-', ' ').replace('_', ' ')
    s = s.replace('קריית', 'קרית')
    return ' '.join(s.split())


_ALIAS = {}
for _c in CITIES:
    for _a in _c['aliases']:
        _ALIAS[norm_label(_a)] = _c
BY_NAME = {c['name']: c for c in CITIES}


def lookup(label):
    return _ALIAS.get(norm_label(label))
