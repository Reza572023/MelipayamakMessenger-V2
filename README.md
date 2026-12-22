# پیام‌رسان ملی‌پیامک — نسخه اندروید (Kotlin + Jetpack Compose)

این پروژه کامل اندروید بر اساس فایل‌های `build.gradle.kts` (AGP 8.5.2 و Kotlin 1.9.24) و `AndroidManifest.xml` شما ساخته شده و با **اندروید ۸ به بالا (minSdk 26)** سازگار است.

## ویژگی‌های کامل پیاده‌سازی‌شده
- **نام برنامه:** پیام‌رسان ملی‌پیامک با آیکون اختصاصی (Adaptive Icon) و صفحه شروع (SplashScreen)
- **طراحی فارسی راست‌چین (RTL):** پالت زمردی Material 3 در حالت روشن و تاریک
- **اتصال کامل به Firebase Auth و Firestore:** هماهنگ با پایگاه‌داده `ai-studio-5a92e007-6976-4dbf-bae6-9b4dae9969f8` در پروژه `original-phoenix-03zd3`
- **تمام بخش‌های برنامه:** ورود گوگل، گفتگوها با شمارشگر پیامک فارسی/لاتین، مخاطبین، ارسال گروهی و قالب‌ها، و تنظیمات
- **امنیت کلیدهای API:** هیچ کلید محرمانه ملی‌پیامک در APK ذخیره نمی‌شود؛ ارسال پیامک از طریق بک‌اند امن HTTPS با توکن Firebase Auth انجام می‌شود.

---

## روش ۱: دریافت فایل واقعی APK در ۲ دقیقه بدون نصب Android Studio (GitHub Actions)

1. در [GitHub](https://github.com) یک مخزن جدید (ترجیحاً Private) بسازید و تمام فایل‌های داخل این ZIP را در آن آپلود کنید.
2. از کنسول Firebase پروژه `original-phoenix-03zd3`، یک اپ اندروید با پکیج `com.melipayamak.messenger` بسازید و فایل `google-services.json` را دانلود کنید و در مسیر `app/google-services.json` قرار دهید (یا محتوای Base64 آن را در Secret با نام `GOOGLE_SERVICES_JSON_BASE64` ثبت کنید).
3. وارد تب **Actions** شوید؛ ورک‌فلو **Build Melipayamak Android APK** اجرا می‌شود.
4. در بخش **Artifacts** فایل **MelipayamakMessenger-Debug-APK** یا **MelipayamakMessenger-Release-APK** را دانلود، از حالت فشرده خارج و فایل `.apk` را مستقیماً روی گوشی اندروید نصب کنید.

## روش ۲: ساخت APK با Android Studio روی کامپیوتر

1. فایل ZIP را Extract کرده و پوشه را در **Android Studio Ladybug** یا جدیدتر باز کنید.
2. فایل `google-services.json` را داخل پوشه `app/` بگذارید.
3. از منوی **Build > Build Bundle(s) / APK(s) > Build APK(s)** فایل APK قابل نصب بسازید.

## افزودن فونت فارسی وزیرمتن (اختیاری)
فایل‌های `vazirmatn_regular.ttf` و `vazirmatn_bold.ttf` را در مسیر `app/src/main/res/font/` قرار دهید تا به‌صورت خودکار در تمام صفحات اعمال شوند.
