# -*- coding: utf-8 -*-
"""Israeli phone number parsing / validation / formatting. Never invents digits."""
import re

KIND_MOBILE, KIND_LANDLINE, KIND_VOIP, KIND_SERVICE, KIND_SHORT, KIND_INTL = 1, 2, 3, 4, 5, 6
KIND_LABEL = {1: 'נייד', 2: 'קווי', 3: 'טלפון (07x)', 4: 'מספר שירות', 5: 'מספר קצר', 6: 'בינלאומי'}
_TAG = re.compile(r'<[^>]+>')
_SPLIT = re.compile(r'[;,/|\n\r]+|\s+או\s+|\s+&\s+')
_SHORT = re.compile(r'^\*\d{3,5}$')


def _digits_to_national(d, plus):
    """digits (no symbols) -> national Israeli digits starting with 0, or None if foreign / invalid."""
    if d.startswith('00972'):
        d = d[5:]
        d = '0' + d if not d.startswith('0') else d
        return d
    if plus and d.startswith('972'):
        d = d[3:]
        return d if d.startswith('0') else '0' + d
    if d.startswith('972') and len(d) in (11, 12):
        d = d[3:]
        return d if d.startswith('0') else '0' + d
    return d


def classify(n):
    """n: national digits. returns kind or 0 if invalid."""
    if re.fullmatch(r'05\d{8}', n):
        return KIND_MOBILE
    if re.fullmatch(r'0(2|3|4|8|9)\d{7}', n):
        return KIND_LANDLINE
    if re.fullmatch(r'07\d{8}', n):
        return KIND_VOIP
    if re.fullmatch(r'1(700|800|599|801|900|222)\d{6}', n):
        return KIND_SERVICE
    return 0


def fmt(n, kind):
    if kind in (KIND_MOBILE, KIND_VOIP):
        return f"{n[:3]}-{n[3:]}"
    if kind == KIND_LANDLINE:
        return f"{n[:2]}-{n[2:]}"
    if kind == KIND_SERVICE:
        return f"{n[0]}-{n[1:4]}-{n[4:7]}-{n[7:]}"
    return n


def parse(raw):
    """-> (list of (display, digits, kind), number_of_rejected_fragments)"""
    if not raw:
        return [], 0
    txt = _TAG.sub(' ', str(raw))
    out, rejected, seen = [], 0, set()
    for frag in _SPLIT.split(txt):
        frag = frag.strip()
        if not frag:
            continue
        if _SHORT.match(frag):
            if frag not in seen:
                seen.add(frag); out.append((frag, frag, KIND_SHORT))
            continue
        plus = frag.lstrip().startswith('+')
        d = re.sub(r'\D', '', frag)
        if not d:
            continue
        parts = [(d, plus)]
        if len(d) > 13:                              # several numbers glued with spaces
            pieces = [re.sub(r'\D', '', p) for p in re.split(r'\s{2,}|\s(?=\+?0?\d{2,3}[-\s]?\d)', frag)]
            if len(pieces) > 1:
                parts = [(p, p.startswith('972')) for p in pieces if p]
        for dd, pl in parts:
            n = _digits_to_national(dd, pl)
            kind = classify(n)
            if kind:
                if n not in seen:
                    seen.add(n); out.append((fmt(n, kind), n, kind))
            elif pl and dd.startswith(('970', '962', '20', '44', '1')) and 9 <= len(dd) <= 13:
                key = '+' + dd
                if key not in seen:
                    seen.add(key); out.append((key, key, KIND_INTL))
            else:
                rejected += 1
    return out, rejected
