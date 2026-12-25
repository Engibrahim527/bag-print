#!/bin/bash
# Builds the APK without Gradle: kotlinc -> d8 -> aapt2 -> zipalign -> apksigner.
# TOOLS holds the SDK (sdk/), the Kotlin compiler jars (kc/) and the libraries (lib/).
# KEYSTORE is the signing key; without it only build/unsigned-aligned.apk is made.
set -eo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
T="${TOOLS:-/home/user/tools}"
APP="$ROOT/app/src/main"; OUT="$ROOT/build"
BT="$T/sdk/build-tools/35.0.0"; AJ="$T/sdk/platforms/android-35/android.jar"
rm -rf "$OUT"; mkdir -p "$OUT/classes" "$OUT/dex"
echo "== kotlin"
java -Dfile.encoding=UTF-8 -Xmx3g -cp "$T/kc/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-reflect -no-stdlib \
  -classpath "$AJ:$T/lib/kotlin-stdlib.jar:$T/lib/qrcodegen.jar" -jvm-target 1.8 -nowarn -d "$OUT/classes" "$APP/java"
echo "== dex"
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
"$BT/d8" --release --min-api 26 --lib "$AJ" --output "$OUT/dex" "$T/lib/kotlin-stdlib.jar" "$T/lib/qrcodegen.jar" @"$OUT/classes.txt"
echo "== resources"
"$BT/aapt2" compile --dir "$APP/res" -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/unsigned.apk" --manifest "$APP/AndroidManifest.xml" -I "$AJ" \
  --min-sdk-version 26 --target-sdk-version 35 -A "$APP/assets" --no-compress-regex '\.ttf$' "$OUT/res.zip"
(cd "$OUT/dex" && zip -q ../unsigned.apk classes*.dex)
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/unsigned-aligned.apk"
if [ -z "$KEYSTORE" ]; then echo "KEYSTORE not set: unsigned APK only"; exit 0; fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass "pass:${KEYSTORE_PASS:-android}" --out "$OUT/bag-print.apk" "$OUT/unsigned-aligned.apk"
"$BT/apksigner" verify --print-certs "$OUT/bag-print.apk"
