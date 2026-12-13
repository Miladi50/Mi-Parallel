# Parallel-space apps on Android — comparison and decisions (Mi Parallel 1.1)

Date: 2026-12-13. Scope: how "run a second copy of an app" products work, what they ship, and what Mi Parallel 1.1 takes
from each. Code is only taken from Apache-2.0 / MIT sources; GPL code is studied, never copied. Product behaviour below is
from public listings, FAQs and READMEs (linked); features change between versions, so treat the matrix as a snapshot.

## 1. Three families

| Family | How it works | Products | Isolation | Cost |
|---|---|---|---|---|
| **App virtualization** (container in one host app) | The guest APK is not installed. The host declares stub components in processes `:p0…:pN`; the guest's code runs in a stub process, system-service binders are proxied (package names / UIDs rewritten), native hooks redirect file paths into a per-space folder. | Parallel Space, Dual Space, Multiple Accounts, 2Accounts, Super Clone, Parallel U, VirtualApp, VirtualXposed, BlackBox forks, **Mi Parallel** | per space, enforced by the host (all guests share the host's Linux UID) | no root; breaks on hidden-API changes; apps with anti-virtualization checks refuse to run |
| **Work profile / second user** (OS feature) | A profile-owner app creates an Android managed profile and enables the existing app inside it (`installExistingPackage`); vendors do the same with a hidden second user. | Island, Insular, Shelter, Xiaomi Dual Apps / Second Space, Samsung Secure Folder / Dual Messenger | OS-level (separate Android user) | one work profile per device; vendor features are whitelists |
| **Repackaging** | The APK is rewritten (new package name, re-signed) and installed next to the original. | App Cloner (and Mi Cloner, Mi Parallel's predecessor) | a real separate app | different signature → Google sign-in, Play Integrity and licence checks often fail |
| *(Full VM)* | A complete Android image runs inside an app (own kernel userspace / container). | VMOS | strongest | heavy (GBs, RAM, battery), old Android inside |

Sources: VirtualApp README ([asLody/VirtualApp](https://github.com/asLody/VirtualApp/blob/master/README_eng.md)),
NewBlackbox ([ALEX5402/NewBlackbox](https://github.com/ALEX5402/NewBlackbox)), BlackBox ([FBlackBox/BlackBox](https://github.com/FBlackBox/BlackBox)),
Island ([island.oasisfeng.com](https://island.oasisfeng.com/)), Shelter ([PeterCxy/Shelter](https://github.com/PeterCxy/Shelter/)),
AOSP managed profiles ([source.android.com](https://source.android.com/docs/devices/admin/managed-profiles)),
Parallel Space FAQ ([parallel-app.com](http://parallel-app.com/faq_en.php?lan=en)) and Play listing
([com.lbe.parallel.intl](https://play.google.com/store/apps/details?id=com.lbe.parallel.intl)).

## 2. Feature matrix

✓ = yes, ~ = partly / paid / some versions, ✗ = no, – = not applicable.

| Product | Technique | No install of the copy | >2 copies | App lock | Hide / incognito | Fake location | Device profile | GMS in copy | Logs / crash info | Ads / tracking | Licence |
|---|---|---|---|---|---|---|---|---|---|---|---|
| Parallel Space (LBE) | virtualization | ✓ | ~ | ✓ | ✓ incognito install | ~ (Pro) | ✗ | ✓ | ✗ | ads, subscription | closed |
| Dual Space | virtualization | ✓ | ~ | ✓ | ~ | ✗ | ✗ | ✓ | ✗ | ads | closed |
| Multiple Accounts | virtualization | ✓ | ~ | ✓ | ~ | ✗ | ✗ | ✓ | ✗ | ads | closed |
| 2Accounts | virtualization | ✓ | ~ | ✓ | ✗ | ✗ | ✗ | ✓ | ✗ | ads | closed |
| Super Clone | virtualization (+ shortcut icons) | ✓ | ✓ | ✓ | ~ | ~ | ~ | ✓ | ✗ | ads / premium | closed |
| Parallel U | virtualization | ✓ | ~ | ✓ | ~ | ✗ | ✗ | ✓ | ✗ | ads | closed |
| VirtualApp | virtualization SDK | ✓ | ✓ | – | – | ✓ (SDK) | ✓ (SDK) | ✓ | dev only | – | LGPL/GPL early, commercial since 2017 |
| VirtualXposed | VirtualApp + Xposed | ✓ | ✓ | ✗ | ✗ | via modules | via modules | ~ | ✗ | none | GPL-3.0 |
| BlackBox / NewBlackbox | virtualization engine | ✓ | ✓ | – | – | ✓ | ~ | ✓ | dev only | none (NewBlackbox had a log uploader) | Apache-2.0 |
| App Cloner | repackaging | ✗ | ✓ | ✓ | – | ~ (premium) | ✓ (premium) | ~ (signature) | ✗ | premium | closed |
| Island / Insular | work profile | ✗ (OS copy) | 1 | – | ✓ freeze | ✗ | ✗ | ✓ (OS) | ✗ | none | Apache-2.0 |
| Shelter | work profile | ✗ (OS copy) | 1 | – | ✓ freeze | ✗ | ✗ | ✓ (OS) | ✗ | none | GPL-3.0 |
| Xiaomi Dual Apps / Second Space | system second user | ✗ (OS copy) | 1 | ✓ (system) | ✓ Second Space | ✗ | ✗ | ✓ | ✗ | – | system |
| Samsung Secure Folder / Dual Messenger | Knox profile / second user | ✗ (OS copy) | 1 | ✓ | ✓ | ✗ | ✗ | ✓ | ✗ | – | system |
| VMOS | full Android VM | ✓ | ~ | ✗ | ✓ | ✓ | ✓ | ~ | ✗ | ads / VIP | closed |
| **Mi Parallel 1.1** | virtualization (NewBlackbox-based `:bcore`) | ✓ | ✓ unlimited spaces | ✓ per app (biometric / screen lock) + PIN for the app | ✓ APK added only to the space; hide from grid | ✓ per app per space | engine ready (`NativeCore.setSpoofProps`), UI planned | ✓ per-space switch | ✓ event log, crash files, filters, share report, crash notification | none; only the optional update check | Apache-2.0 parts + own code |

## 3. What users of these apps complain about (and what 1.1 does)

| Recurring problem (reviews / FAQs) | 1.1 decision |
|---|---|
| "The app does not open / freezes" with no explanation | Engine root causes fixed (targetSdk 28 host, HiddenApiBypass, no crash swallowing). Launch splash shows the stage and turns into an error with **View log**; crashes notify with **View log**. |
| No idea what is happening while an app is being added | Add queue with per-app icon, stage (check APK → copy / native libs → register), progress and result; multi-select. |
| Messages arrive late | "Keep running" engine switch (daemon service); OEM battery settings still apply. |
| Ads, trackers, upsells | None. No analytics; logs stay on the phone until the user shares them. |
| 32/64-bit companion apps | One APK, host ABI (arm64-v8a + armeabi-v7a). |
| Banking / anti-cheat apps detect the container | Documented limitation; root hiding and FLAG_SECURE switches are opt-in. Per-guest property spoofing is wired natively and only activated per guest (never in the host). |

## 4. Decisions for 1.1

1. **Parallel space only.** The repackaging cloner (Mi Cloner engine, installer, sandbox, data helper, ID probe) is
   removed; it doubled the app's size and confused users about which mode to use. A work-profile mode is not added:
   it gives only one copy and depends on OEM support.
2. **Engine**: keep the NewBlackbox lineage (Apache-2.0). VirtualApp/VirtualXposed (GPL / commercial) are not used.
3. **Transparency over magic**: every stage writes to `files/space_logs` (events, crashes, per-app state); the UI reads
   these files for progress, splash and Logs.
4. **Anti-detection is opt-in and per app.** Host-wide hooks caused crashes (e.g. property hooks in the host process on
   Android 12), so spoofing is only applied inside the guest process that asked for it.
5. **No network** except the update check against GitHub releases.

## 5. Licensing of engines

| Project | Licence | Use in Mi Parallel |
|---|---|---|
| VirtualApp (asLody) | LGPL-3.0 → GPL-3.0 early, commercial since 2017 | not used |
| VirtualXposed | GPL-3.0 | not used |
| BlackBox (FBlackBox / niunaijun forks) | Apache-2.0 | base of NewBlackbox |
| NewBlackbox (ALEX5402) | Apache-2.0 | adapted as `:bcore`, `:black-reflection`, `:black-compiler` |
| Dobby / xDL | Apache-2.0 / MIT | native hooks inside `:bcore` |
| HiddenApiBypass (LSPosed) | Apache-2.0 | hidden-API exemption |
| Island / Insular | Apache-2.0 | studied only |
| Shelter | GPL-3.0 | studied only |

## 6. Known gaps

- Apps with strong anti-tamper / anti-virtualization checks may still refuse to run.
- Only the host ABI is available (no 32-bit guests on 64-bit-only phones).
- Split bundles (.apks / .xapk) cannot be added as files yet; installed apps with splits work.
- Device profile per app: the native hook exists (`NativeCore.setSpoofProps`), the picker UI is planned for a later version.
