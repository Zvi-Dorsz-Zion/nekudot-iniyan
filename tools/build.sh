#!/bin/sh
# Builds the signed APK using ONLY the supplied toolchain jars (aapt2, Kotlin 1.9.22 compiler + stdlib + trove4j, android.jar, R8/D8).
# Extra tools that the jars do not contain: a JDK (jar/keytool), zipalign + apksigner (Ubuntu build-tools) and the
# JetBrains annotations jar that the Kotlin compiler JVM itself needs on its classpath.
#   usage: sh tools/build.sh   (downloads and verifies the database, see database/data.json)
set -e
ROOT=$(cd "$(dirname "$0")/.." && pwd)
UP=${UPLOADS:-/mnt/user-data/uploads}
ANDROID_JAR=$UP/android.jar
STDLIB=$UP/kotlin-stdlib-1_9_22.jar
KCOMP=$UP/kotlin-compiler-1_9_22.jar
TROVE=$UP/trove4j.jar
R8=$UP/r8lib.jar
AAPT2_JAR=$UP/aapt2-8_2_0-10154469-linux.jar
ANN=${ANNOTATIONS_JAR:-/usr/share/java/org.jetbrains.annotations-java8.jar}
mkdir -p "$ROOT/build"
B=$(mktemp -d "$ROOT/build/apk.XXXXXX")
VERSION_NAME=${VERSION_NAME:-1.1.6}
VERSION_CODE=${VERSION_CODE:-8}
mkdir -p "$B/tools" "$B/classes" "$B/dex"

echo "== 0. assets: version stamp of the data database"
python3 "$ROOT/tools/prepare_db.py" --assets
XZ=${XZ_JAR:?Set XZ_JAR to xz-1.9.jar (org.tukaani:xz)}

echo "== 1. aapt2 (from the supplied jar)"
unzip -o -q "$AAPT2_JAR" aapt2 -d "$B/tools" && chmod +x "$B/tools/aapt2"
"$B/tools/aapt2" compile --dir "$ROOT/app/res" -o "$B/res.zip"
"$B/tools/aapt2" link -o "$B/base.apk" -I "$ANDROID_JAR" --manifest "$ROOT/app/AndroidManifest.xml" -R "$B/res.zip" \
    -A "$ROOT/app/assets" --min-sdk-version 19 --target-sdk-version 34 --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
    --auto-add-overlay

echo "== 2. Kotlin 1.9.22 compiler (from the supplied jars)"
java -Xmx2g -Xss8m -cp "$KCOMP:$STDLIB:$TROVE:$ANN" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 1.8 \
    -Xno-param-assertions -Xno-call-assertions -Xno-receiver-assertions -cp "$ANDROID_JAR:$STDLIB:$XZ" -d "$B/classes" \
    "$ROOT"/app/src/core/*.kt "$ROOT"/app/src/android/*.kt
( cd "$B/classes" && jar cf ../classes.jar . )

echo "== 3. D8 (inside the supplied r8lib.jar)"
java -cp "$R8" com.android.tools.r8.D8 --release --min-api 19 --lib "$ANDROID_JAR" --output "$B/dex" "$B/classes.jar" "$STDLIB" "$XZ"
ls -la "$B/dex"

echo "== 4. pack + zipalign + sign"
python3 "$ROOT/tools/pack_apk.py" "$B/base.apk" "$B/unaligned.apk" "$B"/dex/classes*.dex
zipalign -f -p 4 "$B/unaligned.apk" "$B/aligned.apk"

: "${KEYSTORE:?Set KEYSTORE to a keystore outside the repository}"
# The project key has no password. Set STORE_PASS and KEY_PASS only for a key that has one.
export STORE_PASS="${STORE_PASS:-}" KEY_PASS="${KEY_PASS:-}"
OUT="$ROOT/nekudot-iniyan-$VERSION_NAME.apk"
test ! -e "$OUT" || exit 1
apksigner sign --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --ks "$KEYSTORE" --ks-pass env:STORE_PASS --key-pass env:KEY_PASS --out "$OUT" "$B/aligned.apk"
apksigner verify --verbose "$OUT"
zipalign -c -p 4 "$OUT"
