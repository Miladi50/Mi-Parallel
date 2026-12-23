## Mi Parallel 1.16.0 · می پارالل ۱٫۱۶٫۰

- **Personal data privacy (Engine Phase C):** added **Hide contacts & call log** and **Hide SMS & calendar** (returns empty cursors with real column schemas instead of crashing on revoked permissions).
- **Sensor & telemetry privacy:** added **Block camera & microphone** (Java-level via `ISensorPrivacyManager` and `IAppOpsManager` `MODE_IGNORED` strictly for camera/mic ops) and **Normalize battery & memory info** (coarsened sticky battery intent & `ActivityManager.MemoryInfo` values).

---

## Mi Parallel 1.15.0 · می پارالل ۱٫۱۵٫۰

- **Privacy & stealth (Engine Phase B):** added **Unique Android ID per space** (opt-in so existing logins stay intact), **Incognito keyboard** (`IME_FLAG_NO_PERSONALIZED_LEARNING`), **Hide screenshot & recording alerts** (Android 14–15), **Hide VPN status** (`TRANSPORT_VPN` / `NET_CAPABILITY_NOT_VPN` in Java `NetworkCapabilities`), **Hide mock location flag** (`mock_location` + `Location.setMock(false)`), and **Block auto-start broadcasts**.
- **Display & region per space:** added **Force dark mode**, plus per-space **Language**, **Time zone** (Java + native `TZ`), **Screen orientation** (Auto / Portrait / Landscape), and **Font size** scale.

---

## Mi Parallel 1.14.0 · می پارالل ۱٫۱۴٫۰

- **Per-space device IDs (`SpaceIdGen`):** replaced hardcoded `"BlackBox_Wifi"` / `"ac:62:5a:82:65:c4"` and `md5(hostPkg)` IMEI/MEID/IMSI/Serial with deterministic, realistic per-space values (valid Luhn IMEI, locally-administered MAC/BSSID, neutral SSID, alphanumeric serial).
- **Privacy & stealth switches:** added **Hide developer options & USB debugging**, **Protect clipboard** (allows in-app copy/paste while blocking external reads), **Isolate apps in the space**, expanded **Hide root** with modern root/hooking managers (Magisk, KernelSU, APatch, LSPosed, etc.), and activated `NativeCore.hideXposed()`.
- **Behavior, battery & comfort:** added **Skip opening screen**, **Disable vibration**, **Allow screen to sleep** (`FLAG_KEEP_SCREEN_ON`), **Save battery (block WakeLocks)** toggle, **Background start alerts** toggle, and configurable **Shared phone folders** (`Pictures`, `DCIM`, `Download`).
- **Space actions:** added **Freeze space (stop all apps)** and **Fake location for this space** directly in space settings.

---

## Mi Parallel 1.13.0 · می پارالل ۱٫۱۳٫۰

- **Smarter PIN lock:** requires confirming your current PIN before changing or removing it, plus configurable auto-lock after leaving the app (Off / Immediately / 1 minute / 5 minutes).
- **Split APK bundles:** install `.apks`, `.xapk`, and `.apkm` multi-APK bundles directly into spaces with ABI filtering, zip-slip protection, size caps, and automatic temp cleanup.
- **Backup & Restore:** export/import a space's (or single app's) settings, custom appearance, engine configs, and internal data via Storage Access Framework.
- **Per-app customization:** choose a custom icon image, ring colour, and corner badge (emoji or short text) for each copy — reflected in the grid, cards, and home-screen shortcuts.
- **Notification upgrades:** one-switch **Mute this space** and live notification count badges on app icons inside spaces.
- **Repo polish:** added GitHub description and topics.

---

## Mi Parallel 1.12.3 · می پارالل ۱٫۱۲٫۳

- **PIN hardening:** upgraded `PinHash` to `PBKDF2WithHmacSHA256` (30,000 iterations) with seamless backward compatibility and automatic upgrade for legacy SHA-256 PINs, persisted clock-safe cooldown backoff (`PinBackoff`), and off-main-thread verification/hashing in `VerifiedPinPad` and `SettingsScreen`.
- **Space deletion stability:** fixed `ConcurrentModificationException` and lock-order deadlock risk in `BPackageManagerService.deleteUser()`.
- **CI & docs:** fixed `play-info.sh` to pass `--extra user:i:1` when installing GMS in space 1, and refreshed `README.md` and `docs/release-notes.md`.

---

## Mi Parallel 1.12.2 · می پارالل ۱٫۱۲٫۲

- **Per-space isolation:** `AntiDetectConfig` and `DeviceProfile` are now stored per space (`userId/pkg`) and cleaned up on app removal or space deletion.
- **Google Play services reliability:** optional Google apps (`com.android.vending`, etc.) install best-effort instead of rolling back working Play services.
- **Notifications, JobScheduler & ActivityManager:** isolated notification channels/groups per package + space, fixed notification ID collisions, synchronized `BJobManagerService` and `BNotificationManagerService`, guarded null `AppConfig` / `WeakReference` accesses, and stopped double-invoking failed `IActivityManager` calls.
- **Stability & cleanup:** CRC32 stamp + error-safe caching in `SpaceUiConfig`, safer `CrashWatcher` executor/pruning, bounded `logcat` capture in `LogStore`, error + retry state in `DevicePickerSheet`, and 74 duplicate permissions removed from `bcore/src/main/AndroidManifest.xml` (plus `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`).

---

## Mi Parallel 1.12.1 · می پارالل ۱٫۱۲٫۱

- **Security & lock hardening:** enforced global PIN + fail-closed per-app lock in `SpaceLaunchActivity` and `ShareIntoSpaceActivity`, blocked private host URI authorities in share forwarding, confined crash log viewer paths, and locked down internal proxy components (`android:exported="false"`).
- **Stability:** fixed `ProxyPendingActivity$P49` process mapping, copy-paste Binder stubs (`IFingerprintManagerProxy`, `ISystemUpdateProxy`, `IWifiScannerProxy`), native `IO` / `UnixFileSystemHook` / `JniHook` UB and leaks, `AddQueue` / `SpaceStore` races, and `SelfUpdater` redirect validation and cleanup.

---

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
