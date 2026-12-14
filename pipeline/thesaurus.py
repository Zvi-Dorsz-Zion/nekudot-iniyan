# -*- coding: utf-8 -*-
"""Parser for thesaurus.txt (same format is parsed by the Kotlin app: core/Thesaurus.kt)."""


def load(path):
    stop, near, alias, concepts = [], [], [], []
    mode, cur = None, None
    with open(path, encoding='utf-8') as f:
        for line in f:
            line = line.rstrip('\n')
            if not line.strip() or line.lstrip().startswith('#'):
                continue
            if line.startswith('@'):
                parts = line[1:].split(None, 1)
                mode = parts[0]
                if mode == 'concept':
                    cur = {'id': parts[1].strip(), 'cat': [], 'sub': [], 'trig': [], 'exp': [], 'sug': None}
                    concepts.append(cur)
                continue
            if mode == 'stop':
                stop += line.split()
            elif mode == 'near':
                near += line.split()
            elif mode == 'alias':
                a, _, b = line.partition('=')
                alias.append((a.strip(), b.strip()))
            elif mode == 'concept':
                k, _, v = line.partition(':')
                k, v = k.strip(), v.strip()
                if k in ('cat', 'sub', 'trig'):
                    cur[k] = [x.strip() for x in v.split('|') if x.strip()]
                elif k == 'exp':
                    cur['exp'] = v.split()
                elif k == 'sug':
                    cur['sug'] = v
    return {'stop': stop, 'near': near, 'alias': alias, 'concepts': concepts}


def concept_words(c):
    """expansion words of a concept = exp words + single-word triggers (order preserved, unique)"""
    seen, out = set(), []
    for w in c['exp'] + [t for t in c['trig'] if ' ' not in t]:
        if w not in seen:
            seen.add(w)
            out.append(w)
    return out


def category_keywords(th):
    """category name -> list of (words, sub_filter_list) from every concept that lists the category"""
    m = {}
    for c in th['concepts']:
        words = concept_words(c)
        for cat in c['cat']:
            m.setdefault(cat, []).append((words, c['sub']))
    return m
