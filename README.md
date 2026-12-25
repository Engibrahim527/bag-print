# مصمم طبعات الأكياس

تطبيق أندرويد (Kotlin) لتصميم طبعات العلاكات (أكياس التسوق) بالعربي.

- الحزمة: `com.ibrahim.bagprint`
- النسخة: 3.1 (versionCode 24)
- أندرويد: minSdk 26، targetSdk 35

## الملفات

الكود في `app/src/main/java/com/ibrahim/bagprint/`، والخطوط العربية في `app/src/main/assets/fonts/` (الرخصة في `OFL.txt`).

## البناء

`build.sh` يبني APK بدون Gradle (kotlinc ثم dx ثم aapt2 ثم apksigner). مساراته مكتوبة لبيئة البناء الأصلية وتحتاج أدواتها في `/home/user/tools`.

مفتاح التوقيع غير موجود في المستودع. التحديث فوق نسخة مثبتة يتطلب التوقيع بالمفتاح نفسه.
