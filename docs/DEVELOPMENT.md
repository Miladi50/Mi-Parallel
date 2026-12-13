# Mi Parallel — developer notes

## Modules
| Module | What it is |
|---|---|
| `app/` | Compose UI and the glue to the runtime |
| `bcore/`, `black-reflection/`, `black-compiler/` | Parallel-space runtime adapted from NewBlackbox / BlackBox (Apache-2.0) |
| `data/` | DataStore settings (`micloner` file name kept so settings survive updates) |
| `testapp/` | Tiny guest app used by the emulator smoke test (shows `MP_GUEST_OK`) |

## App structure (`app/src/main/java/com/milad/micloner/`)
- `MainActivity.kt` — `MiParallelApp` (starts the runtime in every process; `:black` runs `CrashWatcher`) and `MainActivity`.
- `space/` — `SpaceEngine` (runtime attach/create), `SpaceStore` (spaces, apps, per-app settings, shortcuts),
  `AddQueue` (add jobs, stages from `state/<user>_<pkg>.install`), `SpaceLaunchActivity` (app lock + launch splash,
  stages from `state/<user>_<pkg>.launch`), `SpaceTestProvider` (adb-only test hook).
- `core/` — `LogStore` (events/crashes/report zip), `CrashWatcher` (crash file → notification), `Notifications`,
  `InstalledApps`, `V150Prefs` (appearance), `update/` (self-update from GitHub releases).
- `ui/` — `Root.kt` (tabs Space / Logs / Settings, PIN gate, deep links), `space/`, `logs/`, `settings/`, `theme/`, `components/`.

## Runtime logs (`files/space_logs/`, written by `SpaceLog` in every process)
`events.log` (tab separated: time, level, process, pid, type, user, package, message), `crashes/*.txt`,
`state/<user>_<pkg>.{install,launch}` (time, state, detail, process).
Install states: `verify → copy → register → done | failed`. Launch states: `requested → process_start → binding →
app_created → activity_resumed | failed | crashed`.

## Build
JDK 17, Android SDK (platforms 35 + 37.2, build-tools 35.0.0, NDK 29.0.13846066).
`./gradlew :app:assembleRelease` (add `-Pmp.abis=x86_64` for the emulator build, `-Pmp.skipNative=true` for a
compile-only check without the NDK).

## CI
`.github/workflows/build.yml`: signed release APK on every push (artifact), emulator smoke test on API 30 / 34 / 35
(`.github/scripts/emulator-test.sh`: adds the test guest and two F-Droid apps through `SpaceTestProvider`, launches them through the launch splash, checks `activity_resumed` and the guest UI, and checks that a crash report is turned into a notification via `fakecrash`), GitHub Release for `v*` tags, `workflow_dispatch` with `release=true`, or a push to
`main` whose message contains `[release]`.

## Icon
`tools/icon/gen_icon.py` (adaptive icon: background, foreground, monochrome; artwork scaled 0.88 into the safe zone) and
`tools/icon/gen_splash.py` (splash icons + notification glyph).
