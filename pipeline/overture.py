#!/usr/bin/env python3
"""Fetch the places of Israel from the newest Overture Maps release (monthly, public, CDLA-Permissive-2.0 / Apache-2.0).

Reads the public GeoParquet files over HTTPS with range requests. Only row groups that touch Israel are downloaded.
    python3 pipeline/overture.py data/overture.parquet [--release 2026-12-16.0]
"""
import argparse
import concurrent.futures as cf
import io
import re
import time
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

import pyarrow as pa
import pyarrow.compute as pc
import pyarrow.parquet as pq

BASE = 'https://overturemapswestus2.blob.core.windows.net/release'
BBOX = (34.2, 29.4, 35.95, 33.4)
COLUMNS = ['id', 'names', 'basic_category', 'taxonomy', 'confidence', 'operating_status', 'websites', 'phones', 'addresses', 'sources', 'bbox']


def get(url, headers=None, tries=5):
    for n in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=headers or {}), timeout=120) as r:
                return r.read(), r.headers
        except Exception:
            if n == tries - 1:
                raise
            time.sleep(2 ** n)


def listing(**query):
    names, marker = [], ''
    while True:
        q = urllib.parse.urlencode(dict(restype='container', comp='list', maxresults=5000, marker=marker, **query))
        root = ET.fromstring(get(f'{BASE}?{q}')[0])
        names += [n.text for n in root.iter('Name')]
        marker = getattr(root.find('NextMarker'), 'text', None)
        if not marker:
            return names


def latest():
    found = [n.rstrip('/') for n in listing(delimiter='/')]
    found = [n for n in found if re.fullmatch(r'\d{4}-\d{2}-\d{2}\.\d+', n)]
    if not found:
        raise RuntimeError('no Overture release found')
    return max(found, key=lambda v: [int(x) for x in re.split(r'[-.]', v)])


class Remote(io.RawIOBase):
    """Read-only seekable file over HTTP range requests."""

    def __init__(self, url):
        self.url, self.pos = url, 0
        self.size = int(get(url, {'Range': 'bytes=0-0'})[1]['Content-Range'].split('/')[1])

    def readable(self): return True
    def seekable(self): return True
    def tell(self): return self.pos

    def seek(self, offset, whence=0):
        self.pos = offset + (0 if whence == 0 else self.pos if whence == 1 else self.size)
        return self.pos

    def read(self, n=-1):
        end = self.size if n is None or n < 0 else min(self.size, self.pos + n)
        if end <= self.pos:
            return b''
        data = get(self.url, {'Range': f'bytes={self.pos}-{end - 1}'})[0]
        if len(data) != end - self.pos:
            raise IOError('short read')
        self.pos = end
        return data

    def readinto(self, b):
        data = self.read(len(b))
        b[:len(data)] = data
        return len(data)


def one(name):
    url = f'{BASE}/{name}'
    f = pq.ParquetFile(Remote(url), pre_buffer=True)
    schema = f.metadata.schema
    at = {schema.column(i).path: i for i in range(len(schema))}
    west, south, east, north = BBOX
    hit = []
    for g in range(f.metadata.num_row_groups):
        rg = f.metadata.row_group(g)
        st = {k: rg.column(at[f'bbox.{k}']).statistics for k in ('xmin', 'xmax', 'ymin', 'ymax')}
        if all(s is not None and s.has_min_max for s in st.values()):
            if st['xmin'].min > east or st['xmax'].max < west or st['ymin'].min > north or st['ymax'].max < south:
                continue
        hit.append(g)
    have = set(f.schema_arrow.names)
    parts = []
    for g in hit:
        t = f.read_row_group(g, columns=[c for c in COLUMNS if c in have])
        b = t['bbox'].combine_chunks()
        x, y = b.field('xmin'), b.field('ymin')
        keep = pc.and_(pc.and_(pc.greater_equal(x, west), pc.less_equal(x, east)), pc.and_(pc.greater_equal(y, south), pc.less_equal(y, north)))
        t = t.filter(keep)
        if t.num_rows:
            parts.append(t)
    return name, f.metadata.num_row_groups, len(hit), parts


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('out', type=Path)
    ap.add_argument('--release')
    a = ap.parse_args()
    release = a.release or latest()
    files = [n for n in listing(prefix=f'{release}/theme=places/type=place/') if n.endswith('.parquet')]
    if not files:
        raise RuntimeError(f'no place files in {release}')
    tables = []
    with cf.ThreadPoolExecutor(6) as pool:
        for name, groups, hit, parts in pool.map(one, files):
            print(name.rsplit('/', 1)[1][:12], 'row groups', groups, 'read', hit, 'rows', sum(p.num_rows for p in parts), flush=True)
            tables += parts
    table = pa.concat_tables(tables, promote_options='default')
    if table.num_rows < 50000:
        raise RuntimeError(f'only {table.num_rows} places, refusing to continue')
    a.out.parent.mkdir(parents=True, exist_ok=True)
    pq.write_table(table.replace_schema_metadata({'release': release}), a.out, compression='zstd')
    print(release, table.num_rows)


if __name__ == '__main__':
    main()
