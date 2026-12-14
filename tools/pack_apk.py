#!/usr/bin/env python3
"""pack_apk.py base.apk out.apk classes.dex [classes2.dex ...]
Repacks the aapt2 output + dex files into an APK. resources.arsc is stored uncompressed (required for targetSdk >= 30);
everything else is deflated. zipalign + apksigner run afterwards (tools/build.sh)."""
import sys, zipfile, os

base, out, dexes = sys.argv[1], sys.argv[2], sys.argv[3:]
if os.path.exists(out):
    os.remove(out)
with zipfile.ZipFile(base) as zin, zipfile.ZipFile(out, 'w') as zout:
    def put(name, data, stored=False):
        zi = zipfile.ZipInfo(name, date_time=(2026, 1, 1, 0, 0, 0))
        zi.external_attr = 0o644 << 16
        zi.compress_type = zipfile.ZIP_STORED if stored else zipfile.ZIP_DEFLATED
        zout.writestr(zi, data, compress_type=zi.compress_type, compresslevel=None if stored else 9)
    # AndroidManifest.xml first, as the platform tools expect
    names = zin.namelist()
    order = ['AndroidManifest.xml'] + [n for n in names if n != 'AndroidManifest.xml']
    for n in order:
        put(n, zin.read(n), stored=(n == 'resources.arsc'))
    for d in dexes:
        put(os.path.basename(d), open(d, 'rb').read())
print('packed', len(order) + len(dexes), 'entries ->', out)
