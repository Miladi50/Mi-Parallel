## Mi Parallel 1.1.0 · می پارالل ۱٫۱٫۰

Mi Parallel is now **only a parallel space** — smaller, simpler and much more reliable.

### New
- **Reliable engine:** apps that froze or never opened on Android 12–15 now start (host targetSdk 28, hidden-API
  exemption via HiddenApiBypass, crashes are no longer swallowed, property spoofing only inside the guest that asks).
  Verified on Android 11, 14 and 15 emulators with real apps.
- **Add-app progress:** each app shows its icon, stage (checking APK → copying & native libraries → registering) and
  progress; pick several apps at once and follow every one; failures have **View log** and **Retry**.
- **Launch splash:** the app's icon while it starts, closing as soon as its first screen is up; a clear error with
  **View log** if it fails, crashes or takes too long.
- **Logs:** new screen with filters by app, space and level, search, crash reports, and **Share report** (zip with the
  event log, crash files, app states and a logcat capture). A crash of an app in the space posts a notification with
  **View log**.
- **New icon** (adaptive + themed/monochrome) and splash.
- Settings reorganised: Appearance (themes, text size, layout, contrast, motion, font, language), Security (app PIN),
  Notifications, Updates, Logs, About.

### Removed
- The repackaging cloner ("Clone as separate app"), its installer, sandbox, backups and Shizuku integration.
  Clones made with Mi Cloner keep working as normal apps.

### Notes
- Installs over 1.0.0 (same package and signing key). ARM (arm64-v8a + armeabi-v7a), Android 8.0+.
- Apps with strong anti-tamper / anti-virtualization checks may still refuse to run in any container app.

---

<div dir="rtl">

- **فقط فضای موازی:** کلون‌ساز قدیمی حذف شد؛ برنامه کوچک‌تر، ساده‌تر و بسیار پایدارتر است.
- **موتور پایدار:** برنامه‌هایی که روی اندروید ۱۲ تا ۱۵ گیر می‌کردند یا باز نمی‌شدند حالا اجرا می‌شوند (آزموده روی اندروید ۱۱، ۱۴ و ۱۵).
- **پیشرفت افزودن:** آیکون، مرحله و درصد هر برنامه؛ انتخاب چندتایی؛ «دیدن گزارش» و «تلاش دوباره» برای خطاها.
- **صفحهٔ شروع:** آیکون برنامه تا باز شدن اولین صفحه؛ خطای روشن با «دیدن گزارش».
- **گزارش‌ها:** فیلتر برنامه، فضا و سطح، جستجو، گزارش‌های خطا و اشتراک گزارش کامل؛ اعلان خطا با «دیدن گزارش».
- **آیکون تازه** و تنظیمات مرتب‌شده.
- روی نسخهٔ ۱٫۰٫۰ نصب می‌شود (همان بسته و کلید امضا).

</div>
