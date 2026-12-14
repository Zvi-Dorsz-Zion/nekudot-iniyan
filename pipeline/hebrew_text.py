# -*- coding: utf-8 -*-
"""Hebrew-aware text normalisation shared by the data pipeline.
The Kotlin app (core/Text.kt) implements the SAME algorithm; tests/golden compares them token by token."""
import unicodedata

_FINAL = {'ך': 'כ', 'ם': 'מ', 'ן': 'נ', 'ף': 'פ', 'ץ': 'צ'}
_DROP = set("'\"`´’‘“”\u05f3\u05f4")        # quotes / geresh / gershayim: removed with no space (גמ"ח -> גמח)
PREFIX_LETTERS = "הובכלמש"
TWO_PREFIXES = ("וה", "וב", "ול", "ומ", "וכ", "וש", "כש", "לכ", "מה", "בה", "לה", "שה", "כה")


def _is_niqqud(cp):
    return (0x0591 <= cp <= 0x05BD) or cp == 0x05BF or cp in (0x05C1, 0x05C2, 0x05C4, 0x05C5, 0x05C7)


def normalize(s):
    """NFKC, strip niqqud + quotes, fold Hebrew final letters, lowercase ASCII, punctuation -> space."""
    if not s:
        return ""
    s = unicodedata.normalize('NFKC', s)
    out = []
    for ch in s:
        cp = ord(ch)
        if _is_niqqud(cp) or ch in _DROP:
            continue
        if cp == 0x05BE:
            out.append(' ')
        elif 0x05D0 <= cp <= 0x05EA:
            out.append(_FINAL.get(ch, ch))
        elif 'A' <= ch <= 'Z':
            out.append(chr(cp + 32))
        elif ch.isalnum():
            out.append(ch)
        else:
            out.append(' ')
    return ' '.join(''.join(out).split())


def tokens(norm):
    return norm.split(' ') if norm else []


def has_hebrew(t):
    return any('\u05d0' <= c <= '\u05ea' for c in t)


def stem_raw(t):
    """Strip plural / feminine endings of a folded Hebrew token (מסעדות/מסעדה/מסעדת -> מסעד)."""
    n = len(t)
    if n >= 5 and (t.endswith('ימ') or t.endswith('ות') or t.endswith('ית')):
        return t[:-2]
    if n >= 4 and (t.endswith('ה') or t.endswith('ת')):
        return t[:-1]
    return t


def skeleton(t):
    """Drop vowel letters ו/י (except the first letter) -> collapses full/defective spelling (חנויות/חנות -> חנ)."""
    if len(t) <= 2:
        return t
    r = t[0] + ''.join(c for c in t[1:] if c not in 'וי')
    return r if len(r) >= 2 else t


def strip_prefixes(t):
    """Possible forms of a token without a leading preposition / article / conjunction (query side)."""
    res = []
    n = len(t)
    for p in TWO_PREFIXES:
        if t.startswith(p) and n - 2 >= 3:
            res.append(t[2:])
    if n - 1 >= 3 and t[0] in PREFIX_LETTERS:
        res.append(t[1:])
    seen, out = set(), []
    for x in res:
        if x not in seen:
            seen.add(x)
            out.append(x)
    return out


def word_keys(t):
    """Index keys for one normalised token: stem key + 'q'+skeleton key (+ article-stripped variants)."""
    keys = []
    if not has_hebrew(t):
        return [t]
    forms = [t]
    if len(t) >= 5 and (t[0] in 'הו'):
        forms.append(t[1:])
    if len(t) >= 6 and t[:2] in ('וה',):
        forms.append(t[2:])
    for f in forms:
        s = stem_raw(f)
        if s not in keys:
            keys.append(s)
        q = skeleton(s)
        if q != s and ('q' + q) not in keys:
            keys.append('q' + q)
    return keys


def index_text(text):
    """Space separated index keys for a free text (deduplicated, order preserved)."""
    seen, out = set(), []
    for t in tokens(normalize(text)):
        for k in word_keys(t):
            if k not in seen:
                seen.add(k)
                out.append(k)
    return ' '.join(out)


def stem_key(t):
    return stem_raw(t) if has_hebrew(t) else t
