# How parallel / dual-space apps work — research for Mi Parallel 1.0

Date: 2026-12-13. Scope: the techniques behind "run a second copy of an app" products on Android, the features
they ship, and what Mi Parallel takes from each (code only from Apache-2.0 / MIT sources; GPL code studied, never copied).

## 1. Three families of techniques

| Family | How it works | Examples | Isolation | Needs |
|---|---|---|---|---|
| **App virtualization** (container inside one host app) | The guest APK is *not installed*. The host declares a pool of stub components (activities, services, providers, receivers in processes `:p0…:pN`) in its own manifest. The guest's code is loaded with a class loader into a stub process; every binder call to system services (ActivityManager, PackageManager, Notification, Location, Account, …) goes through a dynamic proxy that rewrites package names, UIDs and component names so Android believes the host is calling. Native hooks redirect file paths (`/data/data/<guest>` → the host's per-space folder) and patch a few JNI functions. | Parallel Space (LBE "multiDroid"), Dual Space, Multiple Accounts, 2Accounts / Water Clone, DualSpace Lite, Super Clone, VirtualApp, VirtualXposed, BlackBox / NewBlackbox | per space, enforced by the host (same Linux UID as the host for all guests) | nothing (no root), but many permissions in the host's manifest |
| **Work profile / managed profile** | The host becomes the profile owner of an Android *managed profile* (`DevicePolicyManager`) and asks the OS to install / enable the existing app in that profile (`installExistingPackage`). The OS runs it as a separate Android user. | Island (Apache-2.0), Insular (Apache-2.0), Shelter (GPL-3.0), vendor "Dual apps" (system-level, whitelist) | OS-level: separate user, storage, accounts | one profile per device (only one work profile), a one-time setup, OEM support |
| **Repackaging** | The APK is rewritten (new package name, renamed authorities / permissions, re-signed) and installed as a new app next to the original. | App Cloner, Mi Cloner (Mi Parallel's "Clone as separate app"), Lucky Patcher cloner | OS-level: a real separate app | the installed copy has a different signature → Google sign-in, Play Integrity, licensing and signature checks may fail |

### 1.1 Virtualization in detail (VirtualApp / BlackBox lineage)

Sources: VirtualApp README ([asLody/VirtualApp](https://github.com/asLody/VirtualApp/blob/master/README_eng.md)),
VA basic principles ([rk700.github.io](http://rk700.github.io/2017/03/15/virtualapp-basic)), BlackBox DeepWiki overview
([deepwiki.com/builuc1998/BlackBox](https://deepwiki.com/builuc1998/BlackBox)), NewBlackbox source
([github.com/ALEX5402/NewBlackbox](https://github.com/ALEX5402/NewBlackbox)).

- **Process model**: the host's main process (UI), a *server* process (`:black` in BlackBox, `:x` in VA) that runs the
  virtual system services (BPackageManagerService, BActivityManagerService, user, account, location, notification,
  job, storage managers), and guest processes `:p0…:p49` backed by stub components declared in the manifest.
- **Binder proxies**: `IActivityManager`, `IPackageManager`, `INotificationManager`, `ILocationManager`, … are replaced in
  the guest process by `java.lang.reflect.Proxy` objects (the singleton inside `ActivityManager`/`ActivityThread` is
  swapped). Calls are rewritten (guest package → host package, virtual UID → host UID) or answered by the virtual
  services directly.
- **Stub components**: to start a guest activity the host starts a free stub activity in a free `:pN` process with the
  real target in the intent; `ActivityThread`'s handler (`mH` callback) / `Instrumentation` swaps the stub for the real
  activity when it is created. Same idea for services, providers (proxy providers), receivers (one host receiver that
  dispatches) and jobs (`ProxyJobService`).
- **IO redirection** (native, Dobby / xhook-style inline or PLT hooks on `open`, `stat`, `access`, `mkdir`, …) maps the
  guest's hard-coded paths into the host's per-space data folder; this is what gives every space its own data.
- **Package install** inside the container = parse the APK (`PackageParser`), store its metadata, extract native libs;
  for an app that is already installed on the phone the system's `ApplicationInfo` (with its split APKs and native
  library dir) can be used in place, so nothing is copied.
- **32/64-bit**: a host process is either 32- or 64-bit; a guest must match. Parallel Space shipped a separate
  "64Bit Support" companion app for this ([Google Play](https://play.google.com/store/apps/details?id=com.lbe.parallel.intl.arm64)),
  merged into the main app from 4.0.9421. BlackBox-style engines run guests in the host's ABI (Mi Parallel ships
  arm64-v8a + armeabi-v7a; on a 64-bit phone 64-bit apps run).
- **Google services in the space**: VA/BlackBox can "install" the phone's GMS / GSF / Play Store into a space so
  Google sign-in and FCM work there (BlackBox `GmsCore.installGApps(userId)`). Parallel Space notes the first GMS init
  in the space drains battery for a while ([FAQ](http://parallel-app.com/faq_en.php?lan=en)).
- **Limits**: apps with anti-virtualization checks (banking, some games), `REQUIRE_SECURE_ENV`
  (Parallel Space Lite refuses them, [Google Play](https://play.google.com/store/apps/details/Parallel_Space_Lite_Dual_App?id=com.parallel.space.lite)),
  hidden-API changes in every Android release, and OEM battery killers (Parallel Space FAQ: keep it running in the
  background for timely messages).

### 1.2 Work profile (Island / Shelter)

Sources: [island.oasisfeng.com](https://island.oasisfeng.com/), [PeterCxy/Shelter](https://github.com/PeterCxy/Shelter/),
[AOSP managed profiles](https://source.android.com/docs/devices/admin/managed-profiles).

- Uses the OS: separate user, separate storage, accounts, contacts; apps can be frozen (suspended) on demand.
- Only **one** work profile per device, so only one extra copy; a profile cannot be created on some OEM builds or when a
  company profile already exists.
- Island and Insular are Apache-2.0, Shelter is GPL-3.0. Mi Cloner 1.6–1.7.1 had such a "Container" engine; it was
  removed in 1.7.2 and only the cleanup of an old profile is left in Mi Parallel (Settings).

### 1.3 Repackaging (App Cloner / Mi Cloner)

Mi Parallel keeps Mi Cloner 2.2.1's full engine (research/01, 06, 14, 16 in this repo): ARSCLib manifest/resource edits,
same-length package rename, dex string rewrite, loader runtime for Flutter/React Native/Unity, per-clone fixed signing
keys, device profiles, data export/import. It is offered as **"Clone as separate app"** for apps that misbehave in the
virtual space (or when the user wants a real launcher icon with its own name, notification channel and device profile).

## 2. Feature survey

| Feature | Parallel Space | Dual Space / Multiple Accounts / 2Accounts | Super Clone / App Cloner | Island / Shelter | Mi Parallel 1.0 |
|---|---|---|---|---|---|
| Second account without installing | ✓ (virtual) | ✓ (virtual) | ✗ (repackage) | ✗ (profile copy) | ✓ Space (virtual) |
| Separate installed copy | ✗ | ✗ | ✓ | ✓ | ✓ Clone as separate app |
| Incognito installation (app only inside the space, hidden) | ✓ ([Play listing](https://play.google.com/store/apps/details?hl=en&id=com.lbe.parallel.intl)) | partly | ✗ | ✓ | ✓ add an APK file that is not installed on the phone; hide apps from the grid |
| App lock | ✓ (pattern / PIN / fingerprint) | ✓ | ✓ | – | ✓ fingerprint / screen lock per app (space) + Mi Cloner's PIN/pattern lock for clones |
| Notifications from the copy | ✓ | ✓ | ✓ | ✓ (OS) | ✓ (runtime forwards guest notifications; "keep running" switch) |
| Google services in the space | ✓ | ✓ | n/a | ✓ (OS) | ✓ per-space switch (when the phone has GMS) |
| 32/64-bit | companion app (old), now built in | varies | n/a | OS | host ABI (arm64-v8a + armeabi-v7a in one APK) |
| Location spoofing | Pro | some | App Cloner premium | – | ✓ fake GPS per app per space |
| Device identity spoofing | – | some | App Cloner premium | – | ✓ device profiles for clones (939 models); runtime spoofing hooks in the space |
| Multiple spaces / more than 2 accounts | 2 (FAQ: no 3rd) | several (paid) | unlimited | 1 | unlimited spaces (virtual users), unlimited clones |
| Data isolation | per space | per space | per app | per profile | per space; per clone |
| Home-screen shortcuts | ✓ | ✓ | ✓ | ✓ | ✓ pinned shortcut per app per space (through the lock) |
| Screenshots in FLAG_SECURE apps | – | – | App Cloner option | – | ✓ engine switch; clone option "Allow screenshots" |
| Root hiding | – | – | – | – | ✓ engine switch |
| Ads / tracking | ads, subscriptions | ads | ads / premium | none | none; no network calls except the optional update check |

Security note: virtualization hosts hold many permissions and every guest shares the host's UID. Public reviews warn
against using virtualization containers for important accounts ([Shelter comparison notes](https://github.com/alipymanbu/APK/blob/main/%E5%AE%98%E7%BD%91%E7%89%88/shelter/%E5%92%8C%E8%87%AA%E5%B8%A6%E5%BA%94%E7%94%A8%E5%88%86%E8%BA%AB%E5%8F%8AIsland%E7%9A%84%E5%8C%BA%E5%88%AB.md)).
Mi Parallel states this in the README and keeps the work-profile route documented.

## 3. Licensing of the engines

| Project | License | Used in Mi Parallel |
|---|---|---|
| asLody/VirtualApp (open version up to 2017) | LGPL-3.0 → GPL-3.0, licence later removed; commercial since 2017 ([court record](https://www.cnsoftwarelaw.com/copyright/2022/0423/219.html)) | **not used** (GPL / disputed) |
| android-hacker/VirtualXposed | GPL-3.0 ([repo](https://github.com/android-hacker/VirtualXposed)) | not used |
| BlackBox (niunaijun → FBlackBox/BlackBox, BlackBoxing/BlackBox) | Apache-2.0 ([FBlackBox README](https://github.com/FBlackBox/BlackBox/blob/2.1.0/README_EN.md)) | base of NewBlackbox |
| ALEX5402/NewBlackbox | Apache-2.0 | **adapted as module `:bcore`** (+ `:black-reflection`, `:black-compiler`) |
| Dobby (jmpews) | Apache-2.0 | prebuilt static lib inside `:bcore` native code |
| xDL (hexhacking) | MIT | inside `:bcore` native code |
| tiann/FreeReflection | MIT | dependency of `:bcore` |
| Island / Insular | Apache-2.0 | studied (work profile) |
| Shelter | GPL-3.0 | studied only |

Risk worth knowing: BlackBox's original author removed his repository after VirtualApp's company claimed its structure
resembled VirtualApp ([nnjun/BlackBox README](https://github.com/nnjun/BlackBox)); the Apache-2.0 forks stayed public.

## 4. What Mi Parallel 1.0 changed in the adapted runtime

- Removed NewBlackbox's remote log upload (`LogSender` posted logcat to a third-party server, chat id hard-coded in
  `ClientConfiguration.getLogSenderChatId`) and the continuous `logcat` dump to `Downloads/logs` in the main process.
- The runtime is started from `MiClonerApp.attachBaseContext/onCreate`; the runtime's own processes skip the rest of
  Mi Parallel's start-up. A failure leaves the app working with the Space tab showing why.
- Mi Parallel's UI: Space tab (grid, "+", long-press options, spaces as chips, per-space colour), launch activity with
  biometric / screen-lock gate, pinned shortcuts (`space_<user>_<pkg>`), fake location, Google services switch,
  engine switches (keep alive, screenshots, hide root).

## 5. Known gaps / next steps

- The virtual runtime is best effort: each Android release changes hidden APIs; apps with strong anti-tamper or
  anti-virtualization checks refuse to run. "Clone as separate app" is the fallback.
- Only the host's ABI is available (no 32-bit guest on a 64-bit-only phone).
- No split-bundle (.apks/.xapk) install into the space yet (installed apps with splits work, since their system
  `ApplicationInfo` is reused); an APK file must be a single APK.
- The work-profile container is not part of 1.0 (removed upstream in Mi Cloner 1.7.2).
