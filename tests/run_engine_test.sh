#!/bin/sh
# usage: tests/run_engine_test.sh "query1" "near:query2" ...
cd "$(dirname "$0")/.."
export LC_ALL=C.UTF-8 LANG=C.UTF-8
exec java -Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp build/test:build/jvm:${STDLIB:-/mnt/user-data/uploads/kotlin-stdlib-1_9_22.jar} EngineTestKt ${DB:-app/assets/poi.db} app/assets/thesaurus.txt "$@"
