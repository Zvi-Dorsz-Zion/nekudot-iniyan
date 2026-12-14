# -*- coding: utf-8 -*-
"""Translate simple OSM `opening_hours` strings to Hebrew. Anything not understood is returned untouched (None)."""
import re

_D = ['Su', 'Mo', 'Tu', 'We', 'Th', 'Fr', 'Sa']
_HE = ['א׳', 'ב׳', 'ג׳', 'ד׳', 'ה׳', 'ו׳', 'שבת']
_T = r'\d{1,2}:\d{2}\s*-\s*\d{1,2}:\d{2}'
_RULE = re.compile(r'^(?P<days>[A-Za-z][A-Za-z,\-\s]*?)?\s*(?P<times>off|closed|' + _T + r'(?:\s*,\s*' + _T + r')*)$', re.I)


def _days(spec):
    out = set()
    for part in spec.replace(' ', '').split(','):
        if not part:
            continue
        if '-' in part:
            a, b = part.split('-', 1)
            if a[:2].title() not in _D or b[:2].title() not in _D:
                return None
            i, j = _D.index(a[:2].title()), _D.index(b[:2].title())
            k = i
            while True:
                out.add(k)
                if k == j:
                    break
                k = (k + 1) % 7
        else:
            if part[:2].title() not in _D:
                return None
            out.add(_D.index(part[:2].title()))
    return out


def _fmt_days(days):
    days = sorted(days)
    if len(days) == 7:
        return 'כל יום'
    runs, start = [], days[0]
    for a, b in zip(days, days[1:] + [None]):
        if b != a + 1:
            runs.append((start, a))
            start = b
    return ','.join(_HE[x] if x == y else (_HE[x] + '–' + _HE[y] if y > x + 1 else _HE[x] + ',' + _HE[y]) for x, y in runs)


def translate(raw):
    """OSM semantics: a later rule overrides earlier rules for the same days; days never mentioned stay unlisted."""
    if not raw:
        return None
    raw = raw.strip()
    if raw == '24/7':
        return 'פתוח 24/7'
    per_day = {}
    for rule in [r.strip() for r in raw.split(';') if r.strip()]:
        m = _RULE.match(rule)
        if not m:
            return None
        ds = _days(m.group('days')) if m.group('days') else set(range(7))
        if ds is None:
            return None
        t = m.group('times').lower()
        t = 'סגור' if t in ('off', 'closed') else ', '.join(x.replace(' ', '').replace('-', '–') for x in re.findall(_T, t))
        for d in ds:
            per_day[d] = t
    if not per_day:
        return None
    groups = {}
    for d in range(7):
        if d in per_day:
            groups.setdefault(per_day[d], []).append(d)
    parts = sorted(groups.items(), key=lambda kv: min(kv[1]))
    return ' · '.join(f"{_fmt_days(ds)} {t}" for t, ds in parts)
