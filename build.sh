#!/bin/bash
# Builds the APK without the Android Gradle plugin: kotlinc -> dx -> aapt2 -> zipalign -> apksigner
set -e
T=/home/user/tools
APP=/home/user/bagprint/app/src/main
OUT=/home/user/bagprint/build
rm -rf $OUT && mkdir -p $OUT/classes $OUT/dex $OUT/res
LIBS=$T/stdlib-dx.jar:$T/qrcodegen-dx.jar
echo "== kotlin"
java -Dfile.encoding=UTF-8 -Xmx3g -cp "$T/kc/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-reflect -no-stdlib \
  -classpath $T/aj/android-all.jar:$LIBS -jvm-target 1.8 -Xlambdas=class -Xsam-conversions=class -Xstring-concat=inline \
  -nowarn -d $OUT/classes $APP/java 2>&1 | grep -v "JAVA_TOOL_OPTIONS" || true
test -f $OUT/classes/com/ibrahim/bagprint/MainActivity.class
echo "== dex"
dalvik-exchange --dex --min-sdk-version=26 --output=$OUT/dex/classes.dex $OUT/classes $T/stdlib-dx.jar $T/qrcodegen-dx.jar
echo "== resources"
aapt2 compile --dir $APP/res -o $OUT/res/res.zip
aapt2 link -o $OUT/base.apk --manifest $APP/AndroidManifest.xml -I /usr/lib/android-sdk/platforms/android-23/android.jar \
  --min-sdk-version 26 --target-sdk-version 35 -A $APP/assets --no-compress-regex '\.ttf$' $OUT/res/res.zip
cp $OUT/base.apk $OUT/unsigned.apk
(cd $OUT/dex && zip -q ../unsigned.apk classes.dex)
zipalign -f 4 $OUT/unsigned.apk $OUT/aligned.apk
apksigner sign --ks $T/debug.jks --ks-pass pass:android --out $OUT/bag-print.apk $OUT/aligned.apk 2>&1 | grep -v JAVA_TOOL || true
apksigner verify $OUT/bag-print.apk 2>&1 | grep -v JAVA_TOOL || true
ls -la $OUT/bag-print.apk
