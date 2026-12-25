# مصمم طبعات الأكياس

تطبيق أندرويد (Kotlin) لتصميم طبعات العلاكات (أكياس التسوق) بالعربي.

- الحزمة: `com.ibrahim.bagprint.v32` (تُثبَّت بجانب 3.1)
- النسخة: 4.1 (versionCode 29)
- أندرويد: minSdk 26، targetSdk 35

## الملفات

الكود في `app/src/main/java/com/ibrahim/bagprint/`، والخطوط العربية في `app/src/main/assets/fonts/` (الرخصة في `OFL.txt`).

## البناء

`build.sh` يبني APK بدون Gradle (kotlinc ثم d8 ثم aapt2 ثم apksigner). المتغير `TOOLS` مجلد الأدوات، و`KEYSTORE` ملف مفتاح التوقيع.

`test/run.sh` يشغّل شاشة التطبيق بدون هاتف (Robolectric) ويحفظ صورها في `build/shots`.

مفتاح التوقيع غير موجود في المستودع. التحديث فوق نسخة مثبتة يتطلب التوقيع بالمفتاح نفسه.

## نشر تحديث

ارفع رقم النسخة في `AndroidManifest.xml`، ثم ابنِ بنفس المفتاح، ثم `publish.sh apk "الجديد"` وارفع المستودع. التطبيق يقرأ `apk/version.json` من هذا المستودع ما دام عاماً، أو `version.json` من مستودع عام باسم `bag-print-app`.

## الرسومات والأيقونات
الرسومات الجاهزة وأيقونات الواجهة (`ArtLib.kt`) من [Phosphor Icons](https://phosphoricons.com) برخصة MIT، نصّها في `licenses/phosphor.txt`.
