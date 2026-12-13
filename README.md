# Mi Parallel · می پارالل

**Run a second (third, fourth…) copy of any Android app — in a parallel space, or as a separate installed clone.**
Kotlin + Jetpack Compose (Material 3 Expressive) · Persian & English · right-to-left · Vazirmatn. Version **1.0.0**.

[⬇ Download the latest APK](https://github.com/Miladi50/Mi-Parallel/releases/latest) · [فارسی](#فارسی)

---

## English

Mi Parallel is built on the full engine of **Mi Cloner 2.2.1** (by the same author) and adds a true **parallel space**:
apps added to the space are not installed again — their original APK runs inside Mi Parallel, with its own data and
accounts, in as many spaces as you like.

### Two ways to make a copy

| | **Parallel space** (default) | **Clone as separate app** |
|---|---|---|
| What happens | The original app runs inside Mi Parallel; nothing is installed or copied | A renamed copy (new package name) is built on the phone and installed next to the original |
| Data | Separate per space | Separate per clone |
| Google sign-in / push | Works in many apps (turn on *Google services* for the space) | Often breaks (different signature) |
| Customization | name, lock, hide, fake location, shortcut | everything: name, icon, version, device profile, permissions, ads/screenshots, … |
| Best for | messengers, social apps, most games | apps that refuse to run in a container, or when you want a real separate app |

### Parallel space
- **Space home:** a launcher-style grid of the apps in the space — tap to open, **+** to add, long-press for options.
- **Multiple spaces:** create as many spaces as you need (each is its own set of accounts), with a name and colour; the
  space colour rings every icon so you always know which copy you are opening.
- **Add apps** from the phone (multi-select, search, system apps on request) or from an **APK file** that is not
  installed on the phone (*incognito install*).
- **Options per app:** open, home-screen shortcut, **lock** (fingerprint / screen lock), rename, **hide** from the grid,
  **fake GPS location**, force stop, clear data, remove, or switch to *Clone as separate app*.
- **Per space:** Google Play services in the space, rename, colour, empty / delete.
- **Engine switches:** keep running in background (timely messages), allow screenshots, hide root, storage access.
- Runs apps in the phone's ABI (arm64-v8a or armeabi-v7a). Android 8.0+.

### Clone as separate app (Mi Cloner engine)
Everything from Mi Cloner 2.2.1 is here: on-device repackaging with ARSCLib + apksig (v2/v3, 16 KB alignment), split
sets in one session, same-length package rename with dex/res rewrite, the Loader runtime for Flutter / React Native /
Unity, compatibility hints, name & icon editor (crop, tint, hue, mirror, badge, 8 shapes, adaptive/monochrome), version
& SDK edits, **device profiles** (939 models, 23 brands) and privacy switches, batch cloning, app lock, groups & folders,
encrypted `.micloner` backups, clone **data export/import** (`.mcdata`), clone recovery with fixed per-clone keys,
**Shizuku** (silent install, freeze, OBB copy, test launch), update detection & rollback, Remove ads / Allow
screenshots / signature-check bypass options, diagnostics, 17+ colour themes, light/dark/AMOLED, contrast levels,
calm or expressive motion. Full list: [`docs/MI-CLONER-README.md`](docs/MI-CLONER-README.md).

### Install
1. Download `MiParallel-v1.0.0.apk` from [Releases](https://github.com/Miladi50/Mi-Parallel/releases/latest).
2. Open it and allow "Install unknown apps" for your browser / file manager when Android asks.
3. Open Mi Parallel → **Space** → **+** → pick the apps you want twice → tap an app to open its second copy.
4. Optional: in the space settings turn on *Google services in this space* for apps that sign in with Google.

Mi Parallel installs next to Mi Cloner (different package `com.miladi.miparallel` and signing key).

### Good to know
- The parallel space is a best-effort container (like Parallel Space / Dual Space): some apps with strong
  anti-tamper or anti-virtualization checks (banking, some games) refuse to run. Use *Clone as separate app* for them.
- Apps in a space share Mi Parallel's Android permissions; Android asks for a permission when an app in the space
  first needs it. Don't put your most sensitive accounts in any container app.
- Mi Parallel sends nothing about you or your apps anywhere. The only network use is the optional update check
  (GitHub releases). The upstream runtime's remote log upload was removed.

### Build
JDK 17 and the Android SDK (platforms 35 + 37.2, build-tools 35.0.0, NDK 29.0.13846066).
```bash
git clone https://github.com/Miladi50/Mi-Parallel.git && cd Mi-Parallel
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew :engine:test :app:assembleRelease
```
Release signing: env `MC_KEYSTORE_PATH`, `MC_KEYSTORE_PASSWORD`, `MC_KEY_ALIAS`, `MC_KEY_PASSWORD` (CI reads them from
repository secrets) or `keystore/release.properties`; otherwise the debug key is used.
CI: [`.github/workflows/build.yml`](.github/workflows/build.yml) builds and signs the release APK on every push,
uploads it as an artifact, and publishes a GitHub Release for `v*` tags (or a commit message with `[release]`).

### Project layout
| Module | What it is |
|---|---|
| `app/` | Compose UI; `space/` = parallel-space glue, `ui/space/` = Space tab |
| `bcore/`, `black-reflection/`, `black-compiler/` | Parallel-space runtime adapted from NewBlackbox / BlackBox (Apache-2.0) |
| `engine/` | Pure-JVM cloning engine (repackage), unit-tested |
| `clonestub/`, `cloneloader/` | Helper dex and loader runtime injected into clones |
| `installer/`, `sandbox/`, `data/`, `idprobe/` | Installer sessions & Shizuku, old work-profile cleanup, DataStore, ID Probe |
| `docs/research-parallel.md` | How parallel-space apps work and what Mi Parallel took from each |

Credits and licences: [`NOTICE`](NOTICE). Device-profile data for Huawei/Honor from
[KHwang9883/MobileModels](https://github.com/KHwang9883/MobileModels) (CC BY-NC-SA 4.0).
All rights reserved © Milad.

---

<div dir="rtl">

## فارسی

**می پارالل** نسخهٔ دوم (و سوم و چهارم…) هر برنامهٔ اندرویدی را اجرا می‌کند — در یک **فضای موازی**، یا به‌صورت یک
**کلون نصب‌شدهٔ جداگانه**. ساخته‌شده با کاتلین و Jetpack Compose (Material 3 Expressive)، فارسی و انگلیسی، کاملاً راست‌به‌چپ،
با فونت وزیرمتن. نسخهٔ **۱٫۰٫۰**.

می پارالل روی موتور کامل **Mi Cloner 2.2.1** (از همین سازنده) ساخته شده و یک **فضای موازی واقعی** به آن اضافه می‌کند:
برنامه‌هایی که به فضا اضافه می‌کنید دوباره نصب نمی‌شوند؛ خود برنامهٔ اصلی داخل می پارالل با داده و حساب جداگانه اجرا
می‌شود، در هر تعداد فضا که بخواهید.

### دو روش ساخت نسخهٔ دوم

| | **فضای موازی** (پیش‌فرض) | **کلون به‌عنوان برنامهٔ جدا** |
|---|---|---|
| چه اتفاقی می‌افتد | برنامهٔ اصلی داخل می پارالل اجرا می‌شود؛ چیزی نصب یا کپی نمی‌شود | یک نسخه با نام بستهٔ جدید روی گوشی ساخته و کنار برنامهٔ اصلی نصب می‌شود |
| داده‌ها | جدا برای هر فضا | جدا برای هر کلون |
| ورود با گوگل / اعلان پوش | در بسیاری از برنامه‌ها کار می‌کند (سرویس‌های گوگل را برای فضا روشن کنید) | معمولاً کار نمی‌کند (امضای متفاوت) |
| شخصی‌سازی | نام، قفل، پنهان‌سازی، موقعیت جعلی، میان‌بر | همه‌چیز: نام، آیکون، نسخه، پروفایل دستگاه، مجوزها، تبلیغات/اسکرین‌شات و… |
| مناسب برای | پیام‌رسان‌ها، شبکه‌های اجتماعی، بیشتر بازی‌ها | برنامه‌هایی که در فضا اجرا نمی‌شوند یا وقتی یک برنامهٔ واقعاً جدا می‌خواهید |

### فضای موازی
- **صفحهٔ فضا:** شبکه‌ای مثل لانچر از برنامه‌های داخل فضا — لمس برای باز کردن، **+** برای افزودن، نگه‌داشتن برای گزینه‌ها.
- **چند فضا:** هر تعداد فضا با نام و رنگ دلخواه (هر فضا مجموعه‌ای جدا از حساب‌ها)؛ رنگ فضا دور آیکون‌ها دیده می‌شود.
- **افزودن برنامه** از برنامه‌های گوشی (انتخاب چندتایی، جستجو، برنامه‌های سیستمی) یا از **فایل APK** که روی گوشی نصب نیست
  (*نصب ناشناس*).
- **گزینه‌های هر برنامه:** باز کردن، میان‌بر صفحهٔ اصلی، **قفل** (اثرانگشت / قفل صفحه)، تغییر نام، **پنهان کردن**،
  **موقعیت GPS جعلی**، توقف اجباری، پاک کردن داده‌ها، حذف، یا رفتن به «کلون به‌عنوان برنامهٔ جدا».
- **برای هر فضا:** سرویس‌های گوگل پلی داخل فضا، تغییر نام، رنگ، خالی کردن / حذف.
- **تنظیمات موتور:** اجرا در پس‌زمینه (رسیدن به‌موقع پیام‌ها)، اجازهٔ اسکرین‌شات، پنهان کردن روت، دسترسی حافظه.
- اندروید ۸ به بالا؛ پردازندهٔ ARM (arm64-v8a یا armeabi-v7a).

### کلون به‌عنوان برنامهٔ جدا (موتور Mi Cloner)
همهٔ امکانات Mi Cloner 2.2.1 موجود است: بسته‌بندی دوباره روی خود گوشی، تغییر نام بسته با بازنویسی کد، موتور Loader برای
Flutter / React Native / Unity، ویرایشگر نام و آیکون، ویرایش نسخه و SDK، **پروفایل دستگاه** (۹۳۹ مدل)، کلون گروهی، قفل،
گروه‌ها و پوشه‌ها، پشتیبان رمزگذاری‌شده، خروجی/ورودی دادهٔ کلون، بازیابی کلون‌ها، **Shizuku**، تشخیص به‌روزرسانی و
بازگشت به نسخهٔ قبل، حذف تبلیغات و اجازهٔ اسکرین‌شات، تم‌های رنگی، حالت روشن/تیره/AMOLED. فهرست کامل:
[`docs/MI-CLONER-README.md`](docs/MI-CLONER-README.md).

### نصب
۱. فایل `MiParallel-v1.0.0.apk` را از [Releases](https://github.com/Miladi50/Mi-Parallel/releases/latest) دانلود کنید.<br>
۲. بازش کنید و وقتی اندروید پرسید، «نصب برنامه‌های ناشناس» را برای مرورگر یا فایل‌منیجر مجاز کنید.<br>
۳. می پارالل را باز کنید ← **فضا** ← **+** ← برنامه‌هایی را که دوتا می‌خواهید انتخاب کنید ← روی برنامه بزنید تا نسخهٔ دومش باز شود.<br>
۴. اختیاری: در تنظیمات فضا «سرویس‌های گوگل در این فضا» را برای برنامه‌هایی که با گوگل وارد می‌شوند روشن کنید.

می پارالل کنار Mi Cloner نصب می‌شود (نام بستهٔ `com.miladi.miparallel` و کلید امضای جدا).

### نکته‌ها
- فضای موازی مثل Parallel Space و Dual Space یک محیط مجازی است: بعضی برنامه‌ها با محافظت قوی (بانک‌ها، برخی بازی‌ها) داخلش
  اجرا نمی‌شوند؛ برای آن‌ها «کلون به‌عنوان برنامهٔ جدا» را بزنید.
- برنامه‌های داخل فضا از مجوزهای اندرویدی می پارالل استفاده می‌کنند؛ حساس‌ترین حساب‌هایتان را در هیچ برنامهٔ کانتینری نگذارید.
- می پارالل هیچ اطلاعاتی از شما یا برنامه‌هایتان جایی نمی‌فرستد؛ تنها استفاده از اینترنت، بررسی اختیاری به‌روزرسانی از GitHub است.
  ارسال لاگ به سرور در موتور اصلی حذف شده است.

همهٔ حقوق محفوظ است © میلاد. اعتبارها و مجوزها در [`NOTICE`](NOTICE).

</div>
