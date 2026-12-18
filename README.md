<p align="center"><img src="tools/icon/preview.png" width="420" alt="Mi Parallel icon"></p>

# Mi Parallel · می پارالل

**Run a second (third, fourth…) copy of your Android apps side by side in a private parallel space — nothing extra is
installed on your phone.**
Kotlin + Jetpack Compose (Material 3 Expressive) · Persian & English · right-to-left · Vazirmatn. Version **1.1.0**.

[⬇ Download the latest APK](https://github.com/Miladi50/Mi-Parallel/releases/latest) · [فارسی](#فارسی)

---

## English

Apps you add to Mi Parallel are not installed again: their original APK runs inside Mi Parallel, with its own data and
accounts, in as many spaces as you like.

### Features
- **Space home:** a launcher-style grid — tap to open, **+** to add, long-press for options.
- **Multiple spaces**, each its own set of accounts, with a name and colour (the colour rings every icon).
- **Add apps** from the phone (multi-select, search, system apps on request) or from an **APK file** that is not
  installed on the phone. Each app shows its **icon, stage and progress**; failures have **View log** and **Retry**.
- **Launch splash** with the app's icon until its first screen is up; a clear error with **View log** if it fails.
- **Per app:** home-screen shortcut, **lock** (fingerprint / screen lock), rename, **hide** from the grid,
  **fake GPS location**, force stop, clear data, remove, view its log.
- **Per space:** Google Play services in the space, rename, colour, empty / delete.
- **Engine switches:** keep running in background, allow screenshots, hide root, storage access.
- **Logs:** filter by app, space and level, search, crash reports, and **Share report**. A crash of an app in the space
  notifies you with **View log**.
- **Appearance:** 17+ themes and your own, light / dark / AMOLED, wallpaper colours, contrast, text size, layout style,
  calm or expressive motion, Vazirmatn or system font. **App lock** with a PIN for Mi Parallel itself.
- No ads, no analytics. The only network use of Mi Parallel itself is the optional update check (GitHub releases).

### Install
1. Download `MiParallel-v1.1.0.apk` from [Releases](https://github.com/Miladi50/Mi-Parallel/releases/latest).
2. Open it and allow "Install unknown apps" when Android asks. 1.1.0 installs over 1.0.0.
3. Open Mi Parallel → **+** → pick the apps you want twice → tap an app to open its second copy.
4. Optional: in the space settings (⚙ on the Space screen) turn on *Google services* for apps that sign in with Google.

### Good to know
- A parallel space is a best-effort container (like Parallel Space or Dual Space): apps with strong anti-tamper or
  anti-virtualization checks (some banking apps, some games) may refuse to run.
- Apps in a space share Mi Parallel's Android permissions; don't put your most sensitive accounts in any container app.
- ARM phones (arm64-v8a / armeabi-v7a), Android 8.0+. 32-bit-only apps need a phone that still runs 32-bit code.
- 1.1.0 removed the old "Clone as separate app" mode. See [`docs/research-parallel.md`](docs/research-parallel.md) for
  how Mi Parallel compares with other apps and why.

### Build
JDK 17 and the Android SDK (platforms 35 + 37.2, build-tools 35.0.0, NDK 29.0.13846066).
```bash
git clone https://github.com/Miladi50/Mi-Parallel.git && cd Mi-Parallel
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew :app:assembleRelease
```
Release signing: env `MC_KEYSTORE_PATH`, `MC_KEYSTORE_PASSWORD`, `MC_KEY_ALIAS`, `MC_KEY_PASSWORD` (CI reads them from
repository secrets) or `keystore/release.properties`; otherwise the debug key is used. CI builds the signed APK on every
push, runs an emulator smoke test (Android 11 / 14 / 15) and publishes releases. Developer notes:
[`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md).

### Credits
Parallel-space runtime adapted from [NewBlackbox](https://github.com/ALEX5402/NewBlackbox) /
[BlackBox](https://github.com/FBlackBox/BlackBox) (Apache-2.0). Full list in [`NOTICE`](NOTICE).

---

<div dir="rtl">

## فارسی

**نسخهٔ دوم (سوم، چهارم…) برنامه‌هایتان را کنار هم در یک فضای موازی خصوصی اجرا کنید؛ چیزی اضافه روی گوشی نصب نمی‌شود.**
کاتلین و Jetpack Compose (Material 3 Expressive)، فارسی و انگلیسی، کاملاً راست‌به‌چپ، قلم وزیرمتن. نسخهٔ **۱٫۱٫۰**.

برنامه‌هایی که به می پارالل اضافه می‌کنید دوباره نصب نمی‌شوند: همان APK اصلی داخل می پارالل، با داده و حساب جدا، در هر تعداد فضایی که بخواهید اجرا می‌شود.

### امکانات
- **صفحهٔ فضا:** شبکهٔ برنامه‌ها مثل لانچر؛ لمس برای باز کردن، **+** برای افزودن، نگه داشتن برای گزینه‌ها.
- **چند فضا**، هر کدام مجموعه‌ای جدا از حساب‌ها، با نام و رنگ.
- **افزودن برنامه** از گوشی (انتخاب چندتایی، جستجو) یا از **فایل APK** نصب‌نشده؛ هر برنامه **آیکون، مرحله و پیشرفت** خودش را نشان می‌دهد و در صورت خطا «دیدن گزارش» و «تلاش دوباره» دارد.
- **صفحهٔ شروع** با آیکون برنامه تا باز شدن اولین صفحه؛ خطای روشن با «دیدن گزارش».
- **برای هر برنامه:** میان‌بر صفحهٔ اصلی، **قفل** (اثر انگشت / قفل صفحه)، تغییر نام، **پنهان کردن**، **موقعیت جعلی GPS**، توقف، پاک کردن داده، حذف، دیدن گزارش.
- **برای هر فضا:** سرویس‌های گوگل، تغییر نام، رنگ، خالی کردن / حذف.
- **گزارش‌ها:** فیلتر برنامه، فضا و سطح، جستجو، گزارش‌های خطا و **اشتراک گزارش**؛ خطای برنامه‌ها با اعلان «دیدن گزارش» اطلاع داده می‌شود.
- **ظاهر:** بیش از ۱۷ پوسته و پوسته‌های خودتان، روشن / تیره / AMOLED، رنگ‌های والپیپر، کنتراست، اندازهٔ متن، سبک چیدمان، حرکت آرام یا پرانرژی؛ **قفل برنامه** با PIN.
- بدون تبلیغ و بدون آمار؛ خود می پارالل فقط برای بررسی اختیاری به‌روزرسانی (انتشارهای گیت‌هاب) آنلاین می‌شود.

### نصب
۱. `MiParallel-v1.1.0.apk` را از [انتشارها](https://github.com/Miladi50/Mi-Parallel/releases/latest) دانلود کنید.
۲. بازش کنید و «نصب برنامه‌های ناشناس» را اجازه دهید. نسخهٔ ۱٫۱٫۰ روی ۱٫۰٫۰ نصب می‌شود.
۳. می پارالل ← **+** ← برنامه‌ها را انتخاب کنید ← روی برنامه بزنید تا نسخهٔ دومش باز شود.
۴. اختیاری: در تنظیمات فضا «سرویس‌های گوگل» را برای برنامه‌هایی که با گوگل وارد می‌شوند روشن کنید.

### بهتر است بدانید
- فضای موازی مثل Parallel Space یا Dual Space یک محیط «تا جای ممکن» است: برخی برنامه‌های بانکی و بازی‌ها با بررسی‌های ضدمجازی‌سازی اجرا نمی‌شوند.
- برنامه‌های داخل فضا مجوزهای اندرویدی می پارالل را به اشتراک دارند؛ حساس‌ترین حساب‌هایتان را در هیچ برنامهٔ کانتینری نگذارید.
- گوشی‌های ARM، اندروید ۸ به بالا. حالت قدیمی «کلون به‌عنوان برنامهٔ جدا» در ۱٫۱٫۰ حذف شد.

</div>
