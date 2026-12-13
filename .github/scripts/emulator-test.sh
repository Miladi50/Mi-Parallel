#!/usr/bin/env bash
# Mi Parallel emulator smoke test. Usage: emulator-test.sh <apk dir> <output dir>
# Exit code 0 only when the in-repo guest app launched inside the parallel space and showed its activity.
set -u
APKS="$1"; OUT="$2"; mkdir -p "$OUT"
HOST=com.milad.miparallel
URI=content://com.milad.miparallel.spacetest
GUEST=com.miladi.mptest.guest
SUMMARY="$OUT/summary.txt"
: > "$SUMMARY"
log() { echo "$*" | tee -a "$SUMMARY"; }
call() { adb shell content call --uri "$URI" --method "$@" 2>&1 | tr -d '\r'; }

adb shell getprop ro.build.version.sdk | tee "$OUT/sdk.txt"
adb logcat -c || true
adb logcat -v threadtime > "$OUT/logcat.txt" 2>&1 &
LOGCAT_PID=$!

log "== install"
adb install -r -g "$APKS/miparallel.apk" 2>&1 | tee -a "$SUMMARY"
# the guest test app ships as base + a dex-carrying split, so it exercises the split class-path code
if [ -f "$APKS/guest.apk" ] && [ -f "$APKS/guest-split.apk" ]; then
  adb install-multiple -r "$APKS/guest.apk" "$APKS/guest-split.apk" 2>&1 | tee -a "$SUMMARY"
  log "guest splits on device: $(adb shell pm path $GUEST | tr '\r\n' ' ')"
else
  adb install -r "$APKS/guest.apk" 2>&1 | tee -a "$SUMMARY"
fi
for f in "$APKS"/*.apk; do
  case "$(basename "$f")" in miparallel.apk|guest.apk|guest-split.apk) continue;; esac
  adb install -r "$f" 2>&1 | tee -a "$SUMMARY"
done

log "== start Mi Parallel"
adb shell am start -W -n "$HOST/com.milad.micloner.MainActivity" 2>&1 | tee -a "$SUMMARY"
sleep 10
adb exec-out screencap -p > "$OUT/00-home.png" || true
log "status: $(call status)"

PKGS="$GUEST"
for p in org.billthefarmer.editor org.fossify.notes; do
  adb shell pm path "$p" > /dev/null 2>&1 && PKGS="$PKGS $p"
done

log "== add to the space"
for p in $PKGS; do
  log "add $p: $(call add --arg "$p")"
  log "install state $p: $(call state --arg "$p" --extra channel:s:install)"
done
log "space apps: $(call list)"

GUEST_OK=0
i=1
for p in $PKGS; do
  log "== launch $p"
  adb shell input keyevent KEYCODE_HOME; sleep 1
  adb shell am start -n "$HOST/com.milad.micloner.MainActivity" > /dev/null 2>&1; sleep 3
  log "launch: $(call launch --arg "$p")"
  for t in $(seq 1 25); do
    st=$(call state --arg "$p")
    case "$st" in *activity_resumed*|*crashed*|*failed*) break;; esac
    sleep 1
  done
  sleep 4
  log "launch state $p: $(call state --arg "$p")"
  adb shell dumpsys activity activities > "$OUT/activities-$i-$p.txt" 2>&1
  grep -E "mResumedActivity|topResumedActivity|ResumedActivity" "$OUT/activities-$i-$p.txt" | head -3 | tee -a "$SUMMARY"
  adb exec-out screencap -p > "$OUT/0$i-$p.png" || true
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 && adb pull /sdcard/ui.xml "$OUT/ui-$i-$p.xml" > /dev/null 2>&1
  adb shell ps -A -o PID,NAME 2>/dev/null | grep "$HOST" | tee -a "$SUMMARY"
  if [ "$p" = "$GUEST" ]; then
    if grep -q "MP_GUEST_OK" "$OUT/ui-$i-$p.xml" 2>/dev/null; then
      GUEST_OK=1; log "RESULT guest UI visible: PASS"
      grep -o 'text="[^"]*"' "$OUT/ui-$i-$p.xml" | head -20 | tee -a "$SUMMARY"
    else
      log "RESULT guest UI visible: FAIL"
    fi
  else
    st=$(call state --arg "$p")
    case "$st" in *activity_resumed*|*activity_created*) log "RESULT $p: PASS ($st)";; *) log "RESULT $p: FAIL ($st)";; esac
  fi
  i=$((i+1))
done

# ---- 1.3: the guest's own report tells us whether split dex loaded and what a detection check would see ----
guest_report() { adb logcat -d -s MPGuestTest 2>/dev/null | tr -d '\r' | grep "GUEST_REPORT" | tail -1; }
REP="$(guest_report)"
log "guest report (bypass off): $REP"
SPLIT_OK=0
case "$REP" in *"split=ok (split-dex-ok)"*) SPLIT_OK=1; log "RESULT split dex on guest class path: PASS";; *) log "RESULT split dex on guest class path: FAIL";; esac

# ---- 1.4: per-app locale (ILocaleManager proxy). On SDK 33+ the guest calls LocaleManager
# .setApplicationLocales() uncaught in onCreate (the 70mai / AndroidX AppCompat crash path). Before 1.4
# that threw SecurityException (CHANGE_CONFIGURATION) and the activity never resumed; now it must succeed
# and resume. The service does not exist before Tiramisu, so older emulators skip the probe. ----
SDK=$(tr -d '\r' < "$OUT/sdk.txt" 2>/dev/null)
LOCALE_OK=1
if [ "${SDK:-0}" -ge 33 ] 2>/dev/null; then
  case "$REP" in
    *MP_LOCALE_OK*) LOCALE_OK=1; log "RESULT setApplicationLocales (per-app locale) on SDK $SDK: PASS";;
    *) LOCALE_OK=0; log "RESULT setApplicationLocales (per-app locale) on SDK $SDK: FAIL";;
  esac
else
  log "RESULT setApplicationLocales: SKIP (SDK ${SDK:-?} < 33)"
fi

log "== relaunch the guest with Bypass detection ON"
adb logcat -c || true
log "bypass: $(call bypass --arg "$GUEST" --extra on:b:true)"
adb shell input keyevent KEYCODE_HOME; sleep 1
adb shell am start -n "$HOST/com.milad.micloner.MainActivity" > /dev/null 2>&1; sleep 2
log "launch: $(call launch --arg "$GUEST")"
for t in $(seq 1 25); do
  st=$(call state --arg "$GUEST")
  case "$st" in *activity_resumed*|*crashed*|*failed*) break;; esac
  sleep 1
done
sleep 4
log "launch state (bypass on): $(call state --arg "$GUEST")"
adb exec-out screencap -p > "$OUT/90-bypass.png" || true
adb shell uiautomator dump /sdcard/ui2.xml > /dev/null 2>&1 && adb pull /sdcard/ui2.xml "$OUT/ui-bypass.xml" > /dev/null 2>&1
REP2="$(guest_report)"
log "guest report (bypass on): $REP2"
BYPASS_OK=0
case "$REP2" in
  *"MP_GUEST_OK"*|*"split=ok"*|*"files=ok"*)
    # the guest still runs; now check the detection-relevant reads were filtered
    case "$REP2" in
      *"MP_MAPS_HITS=0"*) MAPS_OK=1;; *) MAPS_OK=0;;
    esac
    case "$REP2" in
      *"MP_MOUNTS_HITS=0"*) MOUNTS_OK=1;; *) MOUNTS_OK=0;;
    esac
    case "$REP2" in
      *"MP_INSTALLER=com.android.vending"*) INST_OK=1;; *) INST_OK=0;;
    esac
    log "bypass checks: maps=$MAPS_OK mounts=$MOUNTS_OK installer=$INST_OK"
    [ "$MAPS_OK" = 1 ] && [ "$MOUNTS_OK" = 1 ] && [ "$INST_OK" = 1 ] && BYPASS_OK=1
    ;;
esac
case "$(call state --arg "$GUEST")" in *activity_resumed*) BYPASS_RUNS=1;; *) BYPASS_RUNS=0;; esac
log "RESULT guest runs with bypass on: $([ "$BYPASS_RUNS" = 1 ] && echo PASS || echo FAIL)"
log "RESULT detection reads filtered with bypass on: $([ "$BYPASS_OK" = 1 ] && echo PASS || echo FAIL)"
log "bypass off again: $(call bypass --arg "$GUEST" --extra on:b:false)"

# ---- 1.4: Add-to-space must never silently do nothing. Two checks, both gating.
# (a) the REAL button path: drive the app's own UI with uiautomator — tap Add, pick an app, tap the
#     confirm button — and require the app to end up in the space. This is the path that used to drop
#     the add when the sheet's coroutine scope was cancelled on dismiss.
# (b) the queue itself under rapid repeated taps: every tap is either queued or deduped against a job
#     already in flight, no job is left hanging, and the package ends up installed. ----
UI_PKG=org.fossify.notes
UI_LABEL=Notes
ADDUI_OK=skip
uidump() { adb shell uiautomator dump /sdcard/u.xml > /dev/null 2>&1 && adb pull /sdcard/u.xml "$1" > /dev/null 2>&1; }
uitap() {  # uitap <dumpfile> <text>
  COORD=$(python3 .github/scripts/uitap.py "$1" "$2" 2>>"$SUMMARY") || return 1
  adb shell input tap $COORD
}
if adb shell pm path "$UI_PKG" > /dev/null 2>&1; then
  log "== add through the real UI ($UI_PKG)"
  log "remove from space first: $(call uninstall --arg "$UI_PKG")"
  log "dismiss the welcome card: $(call onboarded)"
  adb shell am force-stop "$HOST"; sleep 1
  adb shell input keyevent KEYCODE_HOME; sleep 1
  adb shell am start -n "$HOST/com.milad.micloner.MainActivity" > /dev/null 2>&1; sleep 4
  uidump "$OUT/ui-add-0.xml"
  # The space screen shows either the grid (an "Add" tile) or, on a fresh install, the welcome card
  # whose button is "Add apps". Both open the same sheet.
  if uitap "$OUT/ui-add-0.xml" "Add apps" || uitap "$OUT/ui-add-0.xml" "Add"; then
    sleep 3; uidump "$OUT/ui-add-1.xml"
    if uitap "$OUT/ui-add-1.xml" "Search"; then
      adb shell input text "$UI_LABEL"; sleep 2
      # close the keyboard, or the first tap on the list just dismisses the IME instead of picking the app
      adb shell input keyevent KEYCODE_ESCAPE; sleep 1
    fi
    uidump "$OUT/ui-add-2.xml"
    if uitap "$OUT/ui-add-2.xml" "$UI_LABEL"; then
      sleep 1; uidump "$OUT/ui-add-3.xml"
      # the confirm button counts what is selected, so "Add 1 app" is the proof that the tap registered
      if ! uitap "$OUT/ui-add-3.xml" "Add 1 app"; then
        log "the app row did not select (confirm button still reads 'Add apps')"
        uitap "$OUT/ui-add-3.xml" "Add apps" || true
      fi
      for t in $(seq 1 20); do
        case "$(call list)" in *"$UI_PKG"*) break;; esac
        sleep 1
      done
      sleep 2
      adb exec-out screencap -p > "$OUT/91-add-ui.png" || true
      log "queue after UI add: $(call jobs)"
      case "$(call list)" in
        *"$UI_PKG"*) ADDUI_OK=1; log "RESULT add through the real UI: PASS";;
        *) ADDUI_OK=0; log "RESULT add through the real UI: FAIL (tapped Add, app not in the space)";;
      esac
    else
      ADDUI_OK=0; log "RESULT add through the real UI: FAIL (app row '$UI_LABEL' not found in the sheet)"
    fi
  else
    ADDUI_OK=0; log "RESULT add through the real UI: FAIL (no Add button on the space screen)"
  fi
  adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 1
fi

log "== rapid repeated Add taps through the add queue"
ADDQ_OK=1
call uninstall --arg "$UI_PKG" > /dev/null 2>&1
for n in 1 2 3 4 5; do log "addq $UI_PKG #$n: $(call addq --arg "$UI_PKG")"; done
log "addq $GUEST: $(call addq --arg "$GUEST")"
for t in $(seq 1 30); do
  J="$(call jobs)"
  case "$J" in *WAITING*|*PREPARING*|*VERIFY*|*COPY*|*REGISTER*) sleep 1;; *) break;; esac
done
log "queue: $(call jobs)"
case "$(call jobs)" in *FAILED*) ADDQ_OK=0;; esac
case "$(call list)" in *"$UI_PKG"*) ;; *) ADDQ_OK=0;; esac
log "RESULT repeated Add taps all resolve and install: $([ "$ADDQ_OK" = 1 ] && echo PASS || echo FAIL)"

# ---- 1.5: the new per-app features, each proved by the guest itself.
# (a) device profile: pick a model from the ported catalogue and require the guest to report that model.
# (b) reset to factory: the guest writes a file, a database and a shared pref on every launch; after a reset
#     its data directory must be empty and the next launch must report MP_MARK=fresh.
# (c) selection-mode group actions: stop, clear and remove several apps at once.
PROFILE_OK=0
RESET_OK=0
GROUP_OK=0
relaunch_guest() {
  adb shell input keyevent KEYCODE_HOME; sleep 1
  adb shell am start -n "$HOST/com.milad.micloner.MainActivity" > /dev/null 2>&1; sleep 2
  call launch --arg "$GUEST" > /dev/null
  for t in $(seq 1 25); do
    case "$(call state --arg "$GUEST")" in *activity_resumed*|*crashed*|*failed*) break;; esac
    sleep 1
  done
  sleep 3
}

log "== device profile from the catalogue"
adb logcat -c || true
# a one-word model code keeps the value intact through adb's shell; it is the Galaxy S23 in the catalogue
log "profile: $(call profile --arg "$GUEST" --extra model:s:SM-S911B)"
relaunch_guest
REP3="$(guest_report)"
log "guest report (profile on): $REP3"
case "$REP3" in *MP_MODEL=SM-S911B*) PROFILE_OK=1;; esac
case "$REP3" in *MP_MANUFACTURER=samsung*) ;; *) PROFILE_OK=0;; esac
log "RESULT guest reports the chosen device: $([ "$PROFILE_OK" = 1 ] && echo PASS || echo FAIL)"
log "profile off: $(call profile --arg "$GUEST" --extra model:s:off)"

log "== reset to factory"
relaunch_guest   # make sure the guest has written its files
log "data files before reset: $(call datafiles --arg "$GUEST")"
log "reset: $(call reset --arg "$GUEST")"
AFTER="$(call datafiles --arg "$GUEST")"
log "data files after reset: $AFTER"
adb logcat -c || true
relaunch_guest
REP4="$(guest_report)"
log "guest report (after reset): $REP4"
case "$AFTER" in *files=0*) RESET_OK=1;; esac
case "$REP4" in *MP_MARK=fresh*) ;; *) RESET_OK=0;; esac
case "$(call state --arg "$GUEST")" in *activity_resumed*) ;; *) RESET_OK=0;; esac
log "RESULT reset to factory empties the clone and it still runs: $([ "$RESET_OK" = 1 ] && echo PASS || echo FAIL)"

log "== selection-mode group actions"
log "group stop: $(call group --arg "$UI_PKG,org.billthefarmer.editor" --extra action:s:stop)"
log "group clear: $(call group --arg "$UI_PKG,org.billthefarmer.editor" --extra action:s:clear)"
log "group remove: $(call group --arg "$UI_PKG,org.billthefarmer.editor" --extra action:s:remove)"
GL="$(call list)"
log "space apps after group remove: $GL"
case "$GL" in
  *"$UI_PKG"*|*org.billthefarmer.editor*) GROUP_OK=0; log "RESULT group remove: FAIL (apps still in the space)";;
  *) GROUP_OK=1; log "RESULT group remove: PASS";;
esac

# ---- 1.4 DIAGNOSTIC (non-gating): 724 / ir.sep.sesoot, DexProtector-packed. Add it to the space on x86_64
# and capture the EXACT native cause of the JNI_OnLoad failure (or prove it launches). Run twice: with the
# bypass off (the default) and with it on (filtered /proc + the guest's own data-dir path), so the report
# says whether the protector's status code moves. Never fails the build. ----
DP=ir.sep.sesoot
dp_try() {  # dp_try <tag>
  adb logcat -c || true
  adb shell input keyevent KEYCODE_HOME; sleep 1
  adb shell am start -n "$HOST/com.milad.micloner.MainActivity" >/dev/null 2>&1; sleep 2
  log "[diag/$1] launch $DP: $(call launch --arg "$DP")"
  for t in $(seq 1 30); do
    st=$(call state --arg "$DP")
    case "$st" in *activity_resumed*|*crashed*|*failed*) break;; esac
    sleep 1
  done
  sleep 3
  DPSTATE="$(call state --arg "$DP")"
  log "[diag/$1] launch state $DP: $DPSTATE"
  adb exec-out screencap -p > "$OUT/95-$DP-$1.png" || true
  adb logcat -d > "$OUT/logcat-$DP-$1.txt" 2>&1 || true
  grep -iE "dexprotector|JNI_OnLoad|app_create_failed|apk_probe|datadir_alias|bind_failed|$DP|UnsatisfiedLink|SIGABRT|libc :|abort|FORTIFY|tamper|integrity|frida|ptrace" "$OUT/logcat-$DP-$1.txt" | grep -ivE "OpenGLRenderer|Choreographer" > "$OUT/diag-$DP-$1.txt" || true
  case "$DPSTATE" in
    *activity_resumed*) log "[diag/$1] RESULT 724 launched: PASS";;
    *) log "[diag/$1] RESULT 724 launched: FAIL ($DPSTATE)";;
  esac
}
if adb shell pm path "$DP" >/dev/null 2>&1; then
  log "== [diag] 724 ($DP) DexProtector"
  # CONTROL FIRST: does 724 run on this emulator at all, outside the parallel space? DexProtector also
  # refuses to initialise on emulators, so without this control a failure inside the space proves nothing.
  adb logcat -c || true
  adb shell am force-stop "$DP" >/dev/null 2>&1
  adb shell monkey -p "$DP" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  sleep 12
  adb logcat -d > "$OUT/logcat-$DP-native.txt" 2>&1 || true
  grep -iE "dexprotector|JNI_OnLoad|UnsatisfiedLink|$DP|FATAL|MessageGuard" "$OUT/logcat-$DP-native.txt" | grep -ivE "OpenGLRenderer|Choreographer" > "$OUT/diag-$DP-native.txt" || true
  NATIVE_PID="$(adb shell pidof "$DP" | tr -d '\r')"
  NATIVE_TOP="$(adb shell dumpsys activity activities 2>/dev/null | grep -m1 -E 'topResumedActivity|mResumedActivity' | tr -d '\r')"
  log "[diag/native] 724 outside the space: pid='${NATIVE_PID:-none}' top='$NATIVE_TOP'"
  case "$NATIVE_TOP" in
    *"$DP"*) log "[diag/native] RESULT 724 runs natively on this emulator: PASS (so a failure inside the space is ours)";;
    *) log "[diag/native] RESULT 724 runs natively on this emulator: FAIL (DexProtector refuses on the emulator itself — an in-space failure here proves nothing)";;
  esac
  adb shell am force-stop "$DP" >/dev/null 2>&1
  log "[diag] add $DP: $(call add --arg "$DP")"
  log "[diag] install state $DP: $(call state --arg "$DP" --extra channel:s:install)"
  dp_try off
  log "[diag] bypass on: $(call bypass --arg "$DP" --extra on:b:true)"
  dp_try bypass
  log "[diag] bypass off again: $(call bypass --arg "$DP" --extra on:b:false)"
  call events --extra lines:i:300 > "$OUT/events-$DP.txt" || true
  grep -h "apk_probe" "$OUT"/diag-$DP-*.txt "$OUT/events-$DP.txt" 2>/dev/null | tail -4 | tee -a "$SUMMARY"
else
  log "== [diag] 724 ($DP) not on device — DexProtector diagnostic skipped"
fi

log "== crash notification"
log "fakecrash: $(call fakecrash --arg "$GUEST")"
adb shell dumpsys notification --noredact 2>/dev/null | grep -E "pkg=com.milad.miparallel|android.title=" | head -10 | tee -a "$SUMMARY"

log "== events"
call events --extra lines:i:400 > "$OUT/events.txt"
kill $LOGCAT_PID 2>/dev/null || true
grep -E "MiParallel|MPGuestTest|AndroidRuntime|FATAL|hiddenapi|BlackBox|DEBUG" "$OUT/logcat.txt" > "$OUT/logcat-filtered.txt" || true
log "== done (guest ok=$GUEST_OK split=$SPLIT_OK locale=$LOCALE_OK bypass_runs=$BYPASS_RUNS bypass_filtered=$BYPASS_OK addui=$ADDUI_OK addq=$ADDQ_OK profile=$PROFILE_OK reset=$RESET_OK group=$GROUP_OK)"
# The build is green only when the engine works with the bypass off (the default), the per-app locale
# call succeeds (SDK 33+), the guest still runs with the bypass on, and Add works both through the real
# button and under rapid repeated taps.
[ "$GUEST_OK" = 1 ] && [ "$SPLIT_OK" = 1 ] && [ "$LOCALE_OK" = 1 ] && [ "$BYPASS_RUNS" = 1 ] \
  && [ "$ADDQ_OK" = 1 ] && { [ "$ADDUI_OK" = 1 ] || [ "$ADDUI_OK" = skip ]; } \
  && [ "$PROFILE_OK" = 1 ] && [ "$RESET_OK" = 1 ] && [ "$GROUP_OK" = 1 ]
