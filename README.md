# MeliPayamak Messenger · پیام‌رسان ملی‌پیامک

[فارسی](#fa) · [English](#en) · [GitHub Actions](https://github.com/Reza572023/MelipayamakMessenger-V2/actions)

**Android 8.0+ (API 26) · Kotlin 1.9.24 · Jetpack Compose · Material 3 · AGP 8.5.2**

<a id="fa"></a>
<div dir="rtl" lang="fa">

## فارسی

پیام‌رسان ملی‌پیامک یک برنامه اندرویدی برای مدیریت گفتگوهای پیامکی، مخاطبین و ارسال گروهی از طریق سرویس ملی‌پیامک است. رابط فارسی برنامه با Jetpack Compose ساخته شده و از چیدمان راست‌به‌چپ پشتیبانی می‌کند.

### امکانات

- ورود با حساب گوگل از طریق Firebase Authentication و همگام‌سازی داده‌ها با Cloud Firestore
- نمایش گفتگوها و شمارش بخش‌های پیامک برای متن‌های فارسی و لاتین
- مدیریت مخاطبین، ارسال گروهی و استفاده از قالب‌های پیامک
- تنظیمات برنامه، آیکون تطبیقی و صفحه شروع اختصاصی
- طراحی Material 3 با رنگ‌بندی زمردی در حالت روشن و تاریک

### ارسال پیامک و امنیت

برنامه درخواست ارسال پیامک را همراه با توکن Firebase Auth از طریق HTTPS به بک‌اند می‌فرستد. کلید محرمانه ملی‌پیامک روی سرور نگهداری می‌شود و در فایل APK قرار نمی‌گیرد. برای ارسال پیامک، بک‌اند باید در دسترس باشد و توکن کاربر را اعتبارسنجی کند.

### پیکربندی Firebase

۱. در [کنسول Firebase](https://console.firebase.google.com/) یک برنامه اندرویدی با نام بسته `com.melipayamak.messenger` ثبت کنید.

۲. ورود با گوگل را در بخش Authentication فعال کنید و اثر انگشت SHA-1 گواهی امضای نسخه موردنظر را به تنظیمات برنامه اضافه کنید. فایل به‌روز `google-services.json` را دانلود کنید.

۳. مطمئن شوید شناسه پایگاه داده Firestore در برنامه با پایگاه داده پروژه شما مطابقت دارد. اگر از پروژه Firebase دیگری استفاده می‌کنید، تنظیمات بک‌اند را نیز بررسی کنید.

۴. برای ساخت محلی، فایل را در مسیر `app/google-services.json` قرار دهید. برای ساخت در GitHub Actions از روش زیر استفاده کنید. فایل پیکربندی محلی را در مخزن عمومی کامیت نکنید.

### روش اول: دریافت APK با GitHub Actions

برای این روش به نصب Android Studio نیازی ندارید. برای تنظیم Secret به دسترسی مدیریتی مخزن یا مجوز مناسب نیاز دارید.

۱. در تنظیمات مخزن به مسیر **Settings → Secrets and variables → Actions → New repository secret** بروید.

۲. یک Secret با نام `GOOGLE_SERVICES_JSON_BASE64` بسازید. برای تبدیل فایل به Base64 در ویندوز، PowerShell را در پوشه حاوی فایل باز کنید و دستور زیر را اجرا کنید. نتیجه در کلیپ‌بورد کپی می‌شود؛ آن را در قسمت **Secret** قرار دهید.

<div dir="ltr">

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path .\google-services.json).Path)) | Set-Clipboard
```

</div>

۳. در تب [Actions](https://github.com/Reza572023/MelipayamakMessenger-V2/actions) گردش‌کار **Build Melipayamak Android APK** را باز کنید. اگر دکمه **Run workflow** فعال است، آن را بزنید؛ در غیر این صورت، اجرا طبق رویدادهای تعریف‌شده در فایل گردش‌کار انجام می‌شود.

۴. پس از اجرای موفق، در بخش **Artifacts** خروجی `MelipayamakMessenger-Debug-APK` یا در صورت وجود `MelipayamakMessenger-Release-APK` را دانلود و فایل ZIP را استخراج کنید.

۵. برای آزمایش، فایل APK نسخه Debug را روی دستگاه اندرویدی نصب کنید. نسخه Release فقط در صورت امضای معتبر قابل نصب است.

### روش دوم: ساخت APK با Android Studio

۱. مخزن را با دستور زیر دریافت کنید و پوشه اصلی پروژه را در Android Studio باز کنید.

<div dir="ltr">

```bash
git clone https://github.com/Reza572023/MelipayamakMessenger-V2.git
cd MelipayamakMessenger-V2
```

</div>

۲. مطمئن شوید فایل `app/google-services.json` در جای درست قرار دارد. برای Gradle از JDK 17 استفاده کنید و منتظر پایان همگام‌سازی پروژه بمانید.

۳. در ترمینال Android Studio، از پوشه اصلی پروژه دستور مناسب سیستم‌عامل خود را اجرا کنید.

**ویندوز (PowerShell)**

<div dir="ltr">

```powershell
.\gradlew.bat assembleDebug
```

</div>

**لینوکس و macOS**

<div dir="ltr">

```bash
./gradlew assembleDebug
```

</div>

۴. مسیر معمول فایل خروجی: `app/build/outputs/apk/debug/app-debug.apk`

برای انتشار نسخه امضاشده، در Android Studio گزینه **Build → Generate Signed Bundle / APK** را انتخاب کنید. فایل کلید امضا و رمزهای آن را در مخزن قرار ندهید.

</div>

---

<a id="en"></a>

## English

MeliPayamak Messenger is an Android app for managing SMS conversations, contacts, and bulk messaging through the MeliPayamak service. Built with Jetpack Compose, it features a Persian interface with right-to-left layout support.

### Features

- Google sign-in through Firebase Authentication and data synchronization with Cloud Firestore
- Conversation view with an SMS segment counter for Persian and Latin text
- Contact management, bulk messaging, and reusable SMS templates
- App settings, an adaptive icon, and a custom splash screen
- Emerald Material 3 color scheme with light and dark themes

### SMS delivery and security

The app sends SMS requests to a backend over HTTPS with a Firebase Auth token. The MeliPayamak API secret stays on the server and is not bundled in the APK. SMS delivery requires a running backend that verifies the user's token.

### Configure Firebase

1. Register an Android app in the [Firebase console](https://console.firebase.google.com/) with the package name `com.melipayamak.messenger`.
2. Enable Google sign-in under Authentication and add the SHA-1 fingerprint of the signing certificate for your build. Download the updated `google-services.json` file.
3. Check that the Firestore database ID in the app matches your project's database. If you switch Firebase projects, review the backend configuration as well.
4. For local builds, place the file at `app/google-services.json`. For GitHub Actions, follow the steps below. Keep the local configuration file out of the public repository.

### Option 1: Get an APK with GitHub Actions

No Android Studio installation is required. You need permission to manage repository secrets to configure the build.

1. In the repository, go to **Settings → Secrets and variables → Actions → New repository secret**.
2. Name the secret `GOOGLE_SERVICES_JSON_BASE64`. On Windows, open PowerShell in the directory containing `google-services.json` and run the following command. Paste the copied value into the **Secret** field.

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path .\google-services.json).Path)) | Set-Clipboard
```

3. Open **Build Melipayamak Android APK** in the [Actions tab](https://github.com/Reza572023/MelipayamakMessenger-V2/actions). Select **Run workflow** if available. Otherwise, the workflow runs on the events defined in its configuration file.
4. After a successful run, download `MelipayamakMessenger-Debug-APK` or, if available, `MelipayamakMessenger-Release-APK` under **Artifacts**. Extract the ZIP archive.
5. Install the debug APK on your Android device for testing. A release APK must be signed before it can be installed.

### Option 2: Build an APK with Android Studio

1. Clone the repository and open the project root in Android Studio.

```bash
git clone https://github.com/Reza572023/MelipayamakMessenger-V2.git
cd MelipayamakMessenger-V2
```

2. Check that `app/google-services.json` is in place. Set the Gradle JDK to JDK 17 and wait for Gradle sync to finish.
3. In the Android Studio terminal, run the command for your operating system from the project root.

**Windows (PowerShell)**

```powershell
.\gradlew.bat assembleDebug
```

**Linux and macOS**

```bash
./gradlew assembleDebug
```

4. The default output path is `app/build/outputs/apk/debug/app-debug.apk`.

For a signed release, select **Build → Generate Signed Bundle / APK** in Android Studio. Keep the signing keystore and its passwords out of the repository.
