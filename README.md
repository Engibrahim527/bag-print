# مصمم طبعات الأكياس

تطبيق أندرويد (Kotlin) لتصميم طبعات العلاكات (أكياس التسوق) بالعربي.

- الحزمة: `com.ibrahim.bagprint.v32` (تُثبَّت بجانب 3.1)
- النسخة: 3.2 (versionCode 25)
- أندرويد: minSdk 26، targetSdk 35

## الملفات

الكود في `app/src/main/java/com/ibrahim/bagprint/`، والخطوط العربية في `app/src/main/assets/fonts/` (الرخصة في `OFL.txt`).

## البناء

`build.sh` يبني APK بدون Gradle (kotlinc ثم d8 ثم aapt2 ثم apksigner). المتغير `TOOLS` مجلد الأدوات، و`KEYSTORE` ملف مفتاح التوقيع.

`test/run.sh` يشغّل شاشة التطبيق بدون هاتف (Robolectric) ويحفظ صورها في `build/shots`.

مفتاح التوقيع غير موجود في المستودع. التحديث فوق نسخة مثبتة يتطلب التوقيع بالمفتاح نفسه.
