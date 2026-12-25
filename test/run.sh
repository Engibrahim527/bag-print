#!/bin/bash
# Runs ScreensTest with Robolectric (TOOLS/robo). Build first.
set -e
ROOT="$(cd "$(dirname "$0")/.." && pwd)"; T="${TOOLS:-/home/user/tools}"; O="$ROOT/build/test"; R="$T/robo"
rm -rf "$O"; mkdir -p "$O/com/android/tools"
cat > "$O/com/android/tools/test_config.properties" <<P
android_merged_manifest=$ROOT/app/src/main/AndroidManifest.xml
android_merged_assets=$ROOT/app/src/main/assets
android_resource_apk=$ROOT/build/unsigned.apk
android_custom_package=com.ibrahim.bagprint
P
CP="$ROOT/build/classes:$T/lib/kotlin-stdlib.jar:$T/lib/qrcodegen.jar:$(ls "$R"/libs/*.jar | grep -v kotlin-stdlib | tr '\n' ':')"
java -Dfile.encoding=UTF-8 -cp "$T/kc/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-reflect -no-stdlib -nowarn -jvm-target 1.8 \
  -classpath "$T/sdk/platforms/android-35/android.jar:$CP" -d "$O" "$ROOT/test/ScreensTest.kt"
SHOTS="$ROOT/build/shots" java --add-modules=jdk.httpserver -Xmx2g --add-opens=java.base/java.io=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED --add-opens=java.base/java.util=ALL-UNNAMED -Drobolectric.offline=true -Drobolectric.dependency.dir="$R/aj" -cp "$O:$CP$T/sdk/platforms/android-35/android.jar" org.junit.runner.JUnitCore com.ibrahim.bagprint.ScreensTest
