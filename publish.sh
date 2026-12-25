#!/bin/bash
# Usage: publish.sh <folder: apk, or a clone of a public bag-print-app repo> "<what is new>"
# Copies the signed APK there and writes version.json. Commit and push that repo afterwards.
set -eo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"; T="${TOOLS:-/home/user/tools}"; APK="$ROOT/build/bag-print.apk"
# every update must be signed with this key, or phones refuse it
KEY=b3aed40722515f576dc28f87cb7d8498b717c3cf83bd732af7e7f4f166c52bb0
CERT="$("$T/sdk/build-tools/35.0.0/apksigner" verify --print-certs "$APK" 2>/dev/null)"
grep -q "$KEY" <<<"$CERT" || { echo "wrong signing key"; exit 1; }
B="$("$T/sdk/build-tools/35.0.0/aapt2" dump badging "$APK")"; B="${B%%$'\n'*}"
CODE="$(sed -E "s/.*versionCode='([0-9]+)'.*/\1/" <<<"$B")"; NAME="$(sed -E "s/.*versionName='([^']+)'.*/\1/" <<<"$B")"
cp "$APK" "$1/bag-print-v$NAME.apk"
SHA="$(sha256sum "$APK" | cut -d' ' -f1)" CODE="$CODE" NAME="$NAME" NOTES="$2" python3 -c "
import json,os
e=os.environ
print(json.dumps({'code':int(e['CODE']),'name':e['NAME'],'apk':'bag-print-v'+e['NAME']+'.apk','sha256':e['SHA'],'notes':e['NOTES']},ensure_ascii=False,indent=1))" > "$1/version.json"
cat "$1/version.json"
