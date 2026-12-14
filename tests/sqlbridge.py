#!/usr/bin/env python3
"""Test helper: lets the JVM tests run the app's real SQL against poi.db through Python's sqlite3 (no Android needed)."""
import sqlite3, sys
db = sqlite3.connect(sys.argv[1])
def unesc(s):
    out, i = [], 0
    while i < len(s):
        if s[i] == '\\' and i + 1 < len(s):
            out.append({'t': '\t', 'n': '\n', '\\': '\\'}.get(s[i + 1], s[i + 1])); i += 2
        else:
            out.append(s[i]); i += 1
    return ''.join(out)
def esc(s):
    return s.replace('\\', '\\\\').replace('\t', '\\t').replace('\n', '\\n').replace('\r', '')
for line in sys.stdin:
    line = line.rstrip('\n')
    parts = [unesc(p) for p in line.split('\t')]
    sql, args = parts[0], parts[1:]
    try:
        cur = db.execute(sql, args)
        for row in cur.fetchall():
            sys.stdout.write('\t'.join('\\N' if v is None else esc(str(v)) for v in row) + '\n')
    except Exception as e:
        sys.stdout.write('\\X' + esc(str(e)) + '\n')
    sys.stdout.write('\\E\n')
    sys.stdout.flush()
