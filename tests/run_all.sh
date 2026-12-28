#!/bin/sh
# Re-runs every automated check against the real database that ships in the APK.
#   1. golden test : Kotlin text normalisation == Python pipeline normalisation (every string of the database)
#   2. engine test : 46 end-to-end checks of the search engine (natural language, typos, phones, filters, autocomplete, hostile input)
# The engine runs on the JVM and talks to SQLite through tests/sqlbridge.py (the very same SQL the app issues on Android).
set -e
cd "$(dirname "$0")/.."
DB=${DB:-build/poi.db}
[ -s "$DB" ] || python3 tools/prepare_db.py --unpack
export DB
KC=${KOTLINC:-tools/kotlinc.sh}
STD=${STDLIB:-/mnt/user-data/uploads/kotlin-stdlib-1_9_22.jar}
export LC_ALL=C.UTF-8 LANG=C.UTF-8
rm -rf build/jvm build/test && mkdir -p build/jvm build/test
$KC -jvm-target 1.8 -cp "$STD" -d build/jvm app/src/core/*.kt
$KC -jvm-target 1.8 -cp "$STD:build/jvm" -d build/test tests/Bridge.kt tests/EngineTest.kt tests/EngineAssertTest.kt tests/GoldenTest.kt tests/NationalTest.kt tests/KashrutTest.kt tests/SearchFixesTest.kt
J="java -Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp build/test:build/jvm:$STD"
python3 - <<'PY'
import os, sqlite3, sys
sys.path.insert(0, 'pipeline')
import hebrew_text as H, thesaurus as TH
c = sqlite3.connect(os.environ['DB']); S = set()
for col in ('name', 'alt', 'addr'):
    S.update(v for (v,) in c.execute(f"select distinct {col} from poi where {col} is not null"))
for t in ('category', 'city', 'sub'):
    S.update(v for (v,) in c.execute(f"select name from {t}"))
th = TH.load('pipeline/thesaurus.txt')
S.update(th['stop'] + th['near'])
for a, b in th['alias']: S.update((a, b))
for cc in th['concepts']: S.update(cc['trig'] + cc['exp'] + cc['cat'] + cc['sub'])
S.update(['שָׁלוֹם עוֹלָם', 'גמ"ח', "ג'אפו", 'צה״ל', 'ד"ר כהן', 'בית-שמש', 'בני־ברק', 'ABC  Pizza', 'İstanbul Çafé', '٣٤٥ عربي', 'Привет мир', '🍕 פיצה', 'ﬡﬢ', 'אבג\u200fדה', 'O\'Brien', 'x\u05beמ'])
with open('tests/golden.tsv', 'w', encoding='utf-8') as f:
    for s in sorted(S):
        raw = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
        f.write(f"{raw}\t{H.normalize(raw)}\t{H.index_text(raw)}\n")
PY
echo "== golden"; $J GoldenTestKt tests/golden.tsv
echo "== engine"; $J EngineAssertTestKt "$DB" app/assets/thesaurus.txt

echo "== national"; $J NationalTestKt "$DB" app/assets/thesaurus.txt
echo "== kashrut"; $J KashrutTestKt "$DB" app/assets/thesaurus.txt
echo "== search fixes"; $J SearchFixesTestKt "$DB" app/assets/thesaurus.txt
echo "== database"; python3 tests/test_database.py "$DB"
python3 tests/test_directory.py
