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
  # 1.7: record an installer for the guest (Play when the system accepts it) so the space can be checked to report it
  if ! adb install-multiple -r -i com.android.vending "$APKS/guest.apk" "$APKS/guest-split.apk" 2>&1 | tee -a "$SUMMARY" | grep -q Success; then
    adb install-multiple -r "$APKS/guest.apk" "$APKS/guest-split.apk" 2>&1 | tee -a "$SUMMARY"
  fi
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
# 1.6: the isolated-service bind reports asynchronously; take it now, before any "logcat -c" below
ISO_LINE="$(adb logcat -d -s MPGuestTest 2>/dev/null | tr -d '\r' | grep 'GUEST_ISO MP_' | tail -1)"
# 1.8: renderer churn (bind isolated service, kill it while bound, unbind, next); report comes after ~6 rounds
CHURN_LINE=""
for t in $(seq 1 30); do
  CHURN_LINE="$(adb logcat -d -s MPGuestTest 2>/dev/null | tr -d '\r' | grep 'MP_ISO_CHURN' | tail -1)"
  [ -n "$CHURN_LINE" ] && break
  [ "${SDK:-0}" -ge 29 ] 2>/dev/null || break
  sleep 1
done
adb logcat -d -s MPGuestTest 2>/dev/null | tr -d '\r' | grep 'GUEST_ISO_CHURN' | tail -8 | tee -a "$SUMMARY"
adb logcat -d 2>/dev/null | tr -d '\r' | grep -E '\[(stale_service|slot_conflict|bind_refused)\]' | tail -6 | cut -c1-300 | tee -a "$SUMMARY"
# 1.7: Pairip-style licence bind and the engine's route to the phone's Play Store; also taken before any "logcat -c"
sleep 2
LIC_CALL="$(adb logcat -d -s MPGuestTest 2>/dev/null | tr -d '\r' | grep GUEST_LIC_CALL | tail -1)"
sleep 8   # the probe waits up to 8 s for an answer before it reports MP_LIC_TIMEOUT
LIC_LINE="$(adb logcat -d -s MPGuestTest 2>/dev/null | tr -d '\r' | grep 'GUEST_LIC ' | grep -o 'MP_LIC_[A-Z_]*[^|]*' | tr '\n' ' ')"
ROUTE_LINE="$(adb logcat -d 2>/dev/null | tr -d '\r' | grep '\[play_route\]' | grep 'licensing' | tail -1)"
GUEST_HANGS="$(call events --extra lines:i:300 | grep -P "\thang\t" | grep -c "$GUEST")"
HOST_INST="$(adb shell dumpsys package $GUEST 2>/dev/null | tr -d '\r' | grep -m1 -o 'installerPackageName=[^ ]*' | cut -d= -f2)"
[ -z "$HOST_INST" ] && HOST_INST=null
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
# ---- 1.11: what a normal app does in the background, proved by the guest itself (gating):
#   a broadcast PendingIntent and a service PendingIntent it sends itself, an AlarmManager alarm (3 s) and a
#   JobScheduler job (Android 14+ passes a namespace first — the old hook refused every job there).
PI_OK=0
for t in $(seq 1 20); do
  grep -q "MP_ALARM_FIRED_OK" "$OUT/logcat.txt" 2>/dev/null && break
  sleep 1
done
PI_LINES="$(grep -o 'GUEST_PI MP_[A-Z_]*[=A-Za-z0-9 .:,()-]*' "$OUT/logcat.txt" 2>/dev/null | sort | uniq -c | tr '\n' ';')"
log "INFO guest background probes: $PI_LINES"
PI_BC=0; PI_SV=0; PI_AL=0; PI_JS=0; PI_JR=0
grep -q "MP_PI_BCAST_OK fill=yes" "$OUT/logcat.txt" && PI_BC=1
grep -q "MP_PI_SERVICE_OK" "$OUT/logcat.txt" && PI_SV=1
grep -q "MP_ALARM_FIRED_OK" "$OUT/logcat.txt" && PI_AL=1
grep -q "MP_JOB_SCHEDULE=1" "$OUT/logcat.txt" && PI_JS=1
grep -q "MP_JOB_RUN_OK" "$OUT/logcat.txt" && PI_JR=1
[ "$PI_BC" = 1 ] && [ "$PI_SV" = 1 ] && [ "$PI_AL" = 1 ] && [ "$PI_JS" = 1 ] && PI_OK=1
log "RESULT guest broadcast PendingIntent (with fill-in extras) reaches its receiver in the space: $([ "$PI_BC" = 1 ] && echo PASS || echo FAIL)"
log "RESULT guest service PendingIntent starts its service in the space: $([ "$PI_SV" = 1 ] && echo PASS || echo FAIL)"
log "RESULT guest AlarmManager alarm fires into the space: $([ "$PI_AL" = 1 ] && echo PASS || echo FAIL)"
log "RESULT guest JobScheduler.schedule() accepted (RESULT_SUCCESS): $([ "$PI_JS" = 1 ] && echo PASS || echo FAIL)"
log "INFO guest job ran: $([ "$PI_JR" = 1 ] && echo yes || echo no)"
grep -P "\t(pending_fire|job_refused|alarm_refused)\t" <(call events --extra lines:i:200) | tail -6 | cut -c1-300 | tee -a "$SUMMARY"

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

# ---- 1.6 checks ---------------------------------------------------------------------------------------------
# (a) activity-alias launcher: the guest's only LAUNCHER entries are aliases (a disabled one first, like Firefox's
#     alternative icons); the launch above already went through them. It must have used the ENABLED alias.
# (b) RoleManager: the guest calls RoleManager.isRoleHeld(ROLE_BROWSER) uncaught in onCreate (Firefox's crash).
# (c) isolated service with an instance name: the Chromium/GeckoView renderer bind path.
ALIAS_OK=0; ROLE_OK=1; ISO_OK=1; ISO_CHURN_OK=1
case "$REP" in *"MP_LAUNCHED_AS=.Launcher"*) ALIAS_OK=1;; esac
log "RESULT launcher activity-alias (enabled one picked): $([ "$ALIAS_OK" = 1 ] && echo PASS || echo FAIL) [$(echo "$REP" | grep -o 'MP_LAUNCHED_AS=[^ ]*')]"
if [ "${SDK:-0}" -ge 29 ] 2>/dev/null; then
  case "$REP" in *MP_ROLE_OK*) ROLE_OK=1;; *) ROLE_OK=0;; esac
  log "RESULT RoleManager.isRoleHeld inside the space: $([ "$ROLE_OK" = 1 ] && echo PASS || echo FAIL)"
  case "$ISO_LINE" in *MP_ISO_OK*) ISO_OK=1;; *) ISO_OK=0;; esac
  log "RESULT bindIsolatedService with an instance name: $([ "$ISO_OK" = 1 ] && echo PASS || echo FAIL) [$ISO_LINE]"
  CH_OK_N="$(echo "$CHURN_LINE" | grep -o 'ok=[0-9]*' | cut -d= -f2)"
  if [ -n "$CH_OK_N" ] && [ "$CH_OK_N" -ge 5 ]; then ISO_CHURN_OK=1; else ISO_CHURN_OK=0; fi
  log "RESULT renderer churn (isolated service killed while bound, rebound 6x): $([ "$ISO_CHURN_OK" = 1 ] && echo PASS || echo FAIL) [${CHURN_LINE:-no report}]"
else
  log "RESULT RoleManager / bindIsolatedService: SKIP (SDK ${SDK:-?} < 29)"
fi

# (d) the phone updates an app that is in the space. Reinstalling moves its APK to a new /data/app/~~…/ dir — the
#     exact situation of Telegraph / blu / Digikala on the user's phone, which then silently refused to open.
#     Checked twice: while the engine runs (package broadcast) and after a cold engine start (start-up rescan).
UPD_RUN_OK=0; UPD_COLD_OK=0
reinstall_guest() {
  if [ -f "$APKS/guest-split.apk" ]; then adb install-multiple -r "$APKS/guest.apk" "$APKS/guest-split.apk" >/dev/null 2>&1
  else adb install -r "$APKS/guest.apk" >/dev/null 2>&1; fi
  log "guest path on the phone now: $(adb shell pm path $GUEST | head -1 | tr -d '\r')"
}
log "== the phone updates an app that is in the space (engine running)"
reinstall_guest; sleep 4
adb logcat -c || true
relaunch_guest
ST="$(call state --arg "$GUEST")"; log "launch state after update: $ST"
case "$ST" in *activity_resumed*) UPD_RUN_OK=1;; esac
log "RESULT app updated on the phone opens (engine running): $([ "$UPD_RUN_OK" = 1 ] && echo PASS || echo FAIL)"
log "== the phone updates an app that is in the space (cold engine start)"
adb shell am force-stop "$HOST"; sleep 1
reinstall_guest; sleep 2
adb shell am start -n "$HOST/com.milad.micloner.MainActivity" >/dev/null 2>&1; sleep 6
adb logcat -c || true
relaunch_guest
ST="$(call state --arg "$GUEST")"; log "launch state after update + cold start: $ST"
case "$ST" in *activity_resumed*) UPD_COLD_OK=1;; esac
log "RESULT app updated on the phone opens (cold engine start): $([ "$UPD_COLD_OK" = 1 ] && echo PASS || echo FAIL)"
call events --extra lines:i:60 | grep -E "app_updated|launch_failed" | tail -4 | tee -a "$SUMMARY"

# (e) hang watchdog: block Mi Parallel's main thread for 6 s and require a "hang" event with the stack, then "hang_end".
HANG_OK=0
log "== hang watchdog"
log "hang: $(call hang --extra ms:i:6000)"
sleep 10
HEV="$(call events --extra lines:i:300)"   # a hang event carries ~25-80 stack lines
echo "$HEV" | grep -E $'\thang(_end)?\t' | tail -3 | cut -c1-300 | tee -a "$SUMMARY"
if echo "$HEV" | grep -q $'\thang\t' && echo "$HEV" | grep -q $'\thang_end\t'; then HANG_OK=1; fi
log "RESULT main-thread hang is reported: $([ "$HANG_OK" = 1 ] && echo PASS || echo FAIL)"

# (f) web browsers in the space: Firefox (GeckoView) and Cromite (Chromium). Each must reach activity_resumed and not
#     crash, then open https://example.com in it. Gating when the APK could be downloaded.
BROWSERS_OK=1
PAGES_OK=0
PAGES_GATE_FAIL=""
FRE_SAME_FAIL=""
browser_test() {  # browser_test <package> <tag>
  local B="$1" T="$2"
  if ! adb shell pm path "$B" >/dev/null 2>&1; then log "RESULT browser $T: SKIP (not downloaded)"; return; fi
  log "== browser $T ($B)"
  local T0; T0="$(adb shell "date '+%Y-%m-%d %H:%M:%S'" | tr -d '\r')"
  log "add $B: $(call add --arg "$B")"
  log "install state $B: $(call state --arg "$B" --extra channel:s:install)"
  # 1.11.2: the gating first launches start from cleared data (a real first run, like a fresh add on the phone)
  case "$T" in firefox|cromite|brave|chromium) log "fresh data for $T: $(call reset --arg "$B")";; esac
  adb logcat -c || true
  adb shell input keyevent KEYCODE_HOME; sleep 1
  adb shell am start -n "$HOST/com.milad.micloner.MainActivity" >/dev/null 2>&1; sleep 2
  log "launch: $(call launch --arg "$B")"
  for t in $(seq 1 60); do
    st=$(call state --arg "$B")
    case "$st" in *activity_resumed*|*crashed*|*failed*) break;; esac
    sleep 1
  done
  sleep 12   # first-run screens, child processes
  local st1; st1="$(call state --arg "$B")"
  log "launch state $B: $st1"
  adb exec-out screencap -p > "$OUT/b1-$T-launch.png" || true
  # walk through first-run screens (Cromite "Continue", Firefox onboarding) so the page can show
  for k in 1 2 3 4 5 6 7 8; do
    uidump "$OUT/ui-fre-$T-$k.xml"
    if grep -q 'text="Choose your search engine"' "$OUT/ui-fre-$T-$k.xml" 2>/dev/null; then
      # Cromite's search-engine choice screen: pick one, then confirm
      uitap "$OUT/ui-fre-$T-$k.xml" "DuckDuckGo" || true; sleep 2
      uidump "$OUT/ui-fre-$T-$k-b.xml"; uitap "$OUT/ui-fre-$T-$k-b.xml" "Set as default" || break
      sleep 4; continue
    fi
    uitap "$OUT/ui-fre-$T-$k.xml" "Continue" || uitap "$OUT/ui-fre-$T-$k.xml" "Accept & continue" \
      || uitap "$OUT/ui-fre-$T-$k.xml" "Get started" || uitap "$OUT/ui-fre-$T-$k.xml" "Start browsing" \
      || uitap "$OUT/ui-fre-$T-$k.xml" "Use without an account" || uitap "$OUT/ui-fre-$T-$k.xml" "Stay signed out" \
      || uitap "$OUT/ui-fre-$T-$k.xml" "Don't allow" || uitap "$OUT/ui-fre-$T-$k.xml" "Maybe later" || uitap "$OUT/ui-fre-$T-$k.xml" "Later" \
      || uitap "$OUT/ui-fre-$T-$k.xml" "Not now" || uitap "$OUT/ui-fre-$T-$k.xml" "No, thanks" \
      || uitap "$OUT/ui-fre-$T-$k.xml" "No thanks" || uitap "$OUT/ui-fre-$T-$k.xml" "Not now" \
      || uitap "$OUT/ui-fre-$T-$k.xml" "Skip" || uitap "$OUT/ui-fre-$T-$k.xml" "Got it" || break
    sleep 4
  done
  # 1.11.2 GATE: the first run must end INSIDE the browser, in this same launch. Until 1.11.1 the harness opened the
  # page with a "view" intent right after the first-run walk, which brought the browser back even when finishing the
  # first run had dropped the user on Mi Parallel's home (device report 2026-12-18) - so it masked that bug.
  # Now, before anything is sent from outside: the foreground activity must be the browser's (its stub, in its own main
  # process), the browser's last resumed screen must not be a first-run screen, its main process must not have been
  # started twice, and the page is opened by typing into the browser's own address bar (no outside intent).
  local samelaunch=-
  case "$T" in firefox|cromite|brave|chromium)
    sleep 6
    adb shell dumpsys activity activities > "$OUT/fre-front-$T.txt" 2>&1
    adb exec-out screencap -p > "$OUT/v1112-fre-$T.png" || true
    uidump "$OUT/ui-after-fre-$T.xml"
    local front; front="$(grep -m1 -E 'mResumedActivity|topResumedActivity|ResumedActivity:' "$OUT/fre-front-$T.txt" | tr -d '\r')"
    local stn; stn="$(echo "$front" | grep -oE 'ProxyActivity\$P[0-9]+' | grep -oE '[0-9]+$')"
    local evf; evf="$(call events --extra lines:i:900 | awk -v t0="$T0" 'substr($0,1,19) >= t0')"
    local slotpkg=""
    [ -n "$stn" ] && slotpkg="$(echo "$evf" | grep -P '\tprocess_start\t' | grep -E "stub :p$stn\$" | tail -1 | cut -f7)"
    local stf; stf="$(call state --arg "$B")"
    local mainstarts; mainstarts="$(echo "$evf" | grep -P "\tprocess_start\t" | grep -cF "	$B → stub")"
    local reuse; reuse="$(echo "$evf" | grep -P '\tactivity_reuse\t' | grep -P "\t$B\t" | cut -f8 | tr '\n' '|' | cut -c1-400)"
    samelaunch=1
    case "$front" in *com.milad.micloner.MainActivity*|*LauncherActivity*|"") samelaunch=0;; esac
    [ "$slotpkg" = "$B" ] || samelaunch=0
    case "$stf" in *activity_resumed*) ;; *) samelaunch=0;; esac
    echo "$stf" | grep -qiE 'firstrun|FirstRun|Onboarding|Welcome' && samelaunch=0
    [ "$mainstarts" = 1 ] || samelaunch=0
    log "INFO $T after first run: front=[$(echo "$front" | grep -oE '[a-z.]+/[^ ]+' | head -1)] stub_owner=$slotpkg state=[$stf] main_process_starts=$mainstarts reuse=[$reuse]"
    log "RESULT first-run completes into the browser in the same launch ($T): $([ "$samelaunch" = 1 ] && echo PASS || echo FAIL)"
    [ "$samelaunch" = 1 ] || FRE_SAME_FAIL="$FRE_SAME_FAIL $T"
  ;; esac
  local typed=0
  if [ "$samelaunch" = 1 ]; then
    # open the page from the browser's own address bar
    local c=""
    c="$(python3 .github/scripts/uifind.py "$OUT/ui-after-fre-$T.xml" '(:id/(url_bar|search_box_text|search_box|omnibox_text_field|mozac_browser_toolbar_url_view|mozac_browser_toolbar_edit_url_view|toolbar_wrapper|toolbar_text))|^ADDRESSBAR_URL_BOX$' '^(Search or type (web address|URL)|Search or enter address|Search or type URL|Search the web|Search Brave or type a URL|Search or type a URL)$' 2>>"$SUMMARY")" || c=""
    if [ -n "$c" ]; then
      adb shell input tap $c; sleep 3
      adb shell input text "example.com"; sleep 1
      adb shell input keyevent KEYCODE_ENTER; typed=1
      log "typed example.com into $T's address bar at [$c]"
    else
      log "INFO $T: address bar not found in the UI dump; opening the page with a view intent instead"
    fi
  fi
  # (no --extra url: "content call" rejects a value containing ':'; the provider opens https://example.com/ by default)
  [ "$typed" = 1 ] || log "view: $(call view --arg "$B")"
  sleep 20
  adb exec-out screencap -p > "$OUT/b2-$T-page.png" || true
  adb shell uiautomator dump /sdcard/ub.xml >/dev/null 2>&1 && adb pull /sdcard/ub.xml "$OUT/ui-b-$T.xml" >/dev/null 2>&1
  # a prompt over the page (Chrome's notification-permission sheet, Brave's tips): dismiss it like a user, look again
  for k in 1 2; do
    if uitap "$OUT/ui-b-$T.xml" "No thanks" || uitap "$OUT/ui-b-$T.xml" "Not now" || uitap "$OUT/ui-b-$T.xml" "Maybe later" \
       || uitap "$OUT/ui-b-$T.xml" "Don't allow" || uitap "$OUT/ui-b-$T.xml" "Got it"; then
      sleep 6
      adb exec-out screencap -p > "$OUT/b2-$T-page.png" || true
      adb shell uiautomator dump /sdcard/ub.xml >/dev/null 2>&1 && adb pull /sdcard/ub.xml "$OUT/ui-b-$T.xml" >/dev/null 2>&1
    else break; fi
  done
  # 1.11: did the page really render? OCR the screenshot (Chromium's web content is not in the a11y tree) and count
  #       renderer deaths (the device symptom: sandboxed_process0 dying again and again, endless tab spinner).
  local ocr="" pageok=0
  if command -v tesseract >/dev/null 2>&1; then
    local img="$OUT/b2-$T-page.png"
    if command -v convert >/dev/null 2>&1; then convert "$img" -resize 300% -colorspace Gray "$OUT/ocr-in.png" 2>/dev/null && img="$OUT/ocr-in.png"; fi
    ocr="$(tesseract "$img" - 2>/dev/null | tr '\n' ' ')"
    echo "$ocr" > "$OUT/ocr-b-$T.txt"
    echo "$ocr" | grep -qiE "Example Domain|documentation examples|illustrative examples" && pageok=1
  fi
  # the page's own text only: the address bar always shows "example.com", also over Chromium's "Aw, Snap!" page
  grep -q "Example Domain" "$OUT/ui-b-$T.xml" 2>/dev/null && pageok=1
  echo "$ocr" | grep -qiE "Aw, Snap|Something went wrong while displaying" && pageok=0
  # 1.11.2: on the API 30 image Chromium trunk's GPU process (privileged_process0) sometimes stalls on its first
  # surface in the emulator's GL (no log for ~20 s, then Chromium's GPU watchdog restarts it); the tab stays blank
  # until then. Look once more after 25 s, as a user would, and say so. "Aw, Snap" still fails.
  if [ "$pageok" = 0 ] && command -v tesseract >/dev/null 2>&1; then
    local gpudied; gpudied=$(call events --extra lines:i:400 | grep -P "\t$B\t" | awk -v t0="$T0" 'substr($0,1,19) >= t0' | grep -P "\tprocess_died\t" | grep -c "privileged_process")
    sleep 25
    adb exec-out screencap -p > "$OUT/b3-$T-page-late.png" || true
    local img2="$OUT/b3-$T-page-late.png"
    if command -v convert >/dev/null 2>&1; then convert "$img2" -resize 300% -colorspace Gray "$OUT/ocr-in2.png" 2>/dev/null && img2="$OUT/ocr-in2.png"; fi
    local ocr2; ocr2="$(tesseract "$img2" - 2>/dev/null | tr '\n' ' ')"
    echo "$ocr2" > "$OUT/ocr-b-$T-late.txt"
    local late=0
    echo "$ocr2" | grep -qiE "Example Domain|documentation examples|illustrative examples" && late=1
    echo "$ocr2" | grep -qiE "Aw, Snap|Something went wrong while displaying" && late=0
    log "INFO $T page not shown at 20 s; at 45 s: $([ "$late" = 1 ] && echo rendered || echo still not rendered) (GPU process deaths so far: $gpudied)"
    pageok=$late
  fi
  local st2; st2="$(call state --arg "$B")"
  log "state after opening a page $B: $st2"
  # only this run's events (a relaunch must not count the first launch's renderer deaths)
  call events --extra lines:i:400 | grep -P "\t$B\t" | awk -v t0="$T0" 'substr($0,1,19) >= t0' > "$OUT/events-b-$T.txt" || true
  log "child processes of $B: $(grep -c process_start "$OUT/events-b-$T.txt") started: $(grep process_start "$OUT/events-b-$T.txt" | grep -oE "$B(:[A-Za-z0-9_]+)?" | sort -u | tr '\n' ' ')"
  log "INFO $T PendingIntents sent/opened by the engine (first-run completion): $(grep -cP '\tpending_(send|open)\t' "$OUT/events-b-$T.txt")"
  local crashes; crashes=$(grep -cP "\tcrash\t" "$OUT/events-b-$T.txt")
  grep -P "\t(crash|launch_failed|app_create_failed|crash_loop|hang)\t" "$OUT/events-b-$T.txt" | cut -c1-400 | head -6 | tee -a "$SUMMARY"
  local rdied; rdied=$(grep -P "\tprocess_died\t" "$OUT/events-b-$T.txt" | grep -c "sandboxed_process")
  log "INFO $T renderer deaths: $rdied; chromium flags: $(grep -cP '\tchromium_flags\t' "$OUT/events-b-$T.txt")"
  log "RESULT browser $T renders https://example.com (OCR/a11y): $([ "$pageok" = 1 ] && echo PASS || echo FAIL) [$([ "$typed" = 1 ] && echo "typed in its own address bar, same launch" || echo "view intent")]"
  [ "$samelaunch" = 1 ] && cp "$OUT/b2-$T-page.png" "$OUT/v1112-page-$T.png" 2>/dev/null
  [ "$samelaunch" = 1 ] && [ -f "$OUT/b3-$T-page-late.png" ] && cp "$OUT/b3-$T-page-late.png" "$OUT/v1112-page-$T.png" 2>/dev/null
  [ "$pageok" = 1 ] && PAGES_OK=$((PAGES_OK+1))
  LAST_PAGE_OK=$pageok; LAST_RDIED=$rdied
  # 1.11.1: the page itself is gating for the four browsers on first launch and for Brave's relaunch
  case "$T" in firefox|cromite|brave|chromium|brave-relaunch) [ "$pageok" = 1 ] || PAGES_GATE_FAIL="$PAGES_GATE_FAIL $T";; esac
  if grep -qE "Example Domain|example\.com" "$OUT/ui-b-$T.xml" 2>/dev/null; then log "INFO $T rendered https://example.com (text visible): YES"; else log "INFO $T rendered https://example.com (text visible): not in the accessibility tree"; fi
  case "$st1" in
    *activity_resumed*|*activity_created*)
      if [ "$crashes" = 0 ]; then log "RESULT browser $T reaches activity_resumed without crashing: PASS"
      else log "RESULT browser $T reaches activity_resumed without crashing: FAIL ($crashes crash event(s))"; BROWSERS_OK=0; fi;;
    *) log "RESULT browser $T reaches activity_resumed without crashing: FAIL ($st1)"; BROWSERS_OK=0;;
  esac
  call stop --arg "$B" >/dev/null
}
browser_test org.mozilla.firefox firefox
browser_test org.cromite.cromite cromite
browser_test com.brave.browser brave
# 1.11.1: Brave a second time (the user's case: the first launch works, the relaunch stayed on the splash while its
#         renderer was restarted again and again). Same steps as a first launch; only this run's events are counted.
BRAVE_RELAUNCH_OK=skip; BRAVE_RELAUNCH_DEATHS=-
if adb shell pm path com.brave.browser >/dev/null 2>&1; then
  browser_test com.brave.browser brave-relaunch
  BRAVE_RELAUNCH_OK=$LAST_PAGE_OK; BRAVE_RELAUNCH_DEATHS=$LAST_RDIED
  log "RESULT browser brave relaunch renders the page (renderer deaths $BRAVE_RELAUNCH_DEATHS): $([ "$BRAVE_RELAUNCH_OK" = 1 ] && echo PASS || echo FAIL)"
fi
# 1.11 diagnostics (informational, never gating): Brave restarts its renderer (sandboxed_process0) many times before
# one stays. Run it once more with verbose Chromium logging for the child-process code (logcat), and when its page did
# not render, once in single-process mode (no renderer process).
if adb shell pm path com.brave.browser >/dev/null 2>&1; then
  SAVED_BROWSERS_OK=$BROWSERS_OK; SAVED_PAGES_OK=$PAGES_OK
  BRAVE_FAILED=0; grep -q "RESULT browser brave renders.*PASS" "$SUMMARY" || BRAVE_FAILED=1
  [ "$BRAVE_RELAUNCH_OK" = 1 ] || BRAVE_FAILED=1
fi
if adb shell pm path com.brave.browser >/dev/null 2>&1 && [ "${BRAVE_FAILED:-0}" = 1 ]; then
  log "chromeflags: $(call chromeflags --arg "'--enable-logging;--vmodule=child_process_launcher_helper_android=2,render_process_host_impl=2,child_thread_impl=2,child_process_connection=2,renderer_main=2,content_main_runner_impl=2,child_process_launcher=2,spare_render_process_host_manager_impl=2'" --extra pkg:s:com.brave.browser)"
  browser_test com.brave.browser brave-verbose
  grep -E "chromium|cr_ChildProcess|cr_ChildProcessConn|ChildConnAllocator" "$OUT/logcat.txt" | grep -iE "child|render|spare|connection|launch" | tail -300 > "$OUT/brave-verbose-child.txt" || true
  if [ "$BRAVE_FAILED" = 1 ]; then
    log "chromeflags: $(call chromeflags --arg "'--single-process'" --extra pkg:s:com.brave.browser)"
    browser_test com.brave.browser brave-single
  fi
  log "chromeflags cleared: $(call chromeflags --extra pkg:s:com.brave.browser)"
  BROWSERS_OK=$SAVED_BROWSERS_OK; PAGES_OK=$SAVED_PAGES_OK
fi
browser_test org.chromium.chrome chromium
# 1.11.1 (informational): does a page still render with Chromium's renderer sandbox ON (no --no-sandbox)? If yes on
# every API, the --no-sandbox substitution can go. Results here never change the gate.
SB_SAVED_BROWSERS_OK=$BROWSERS_OK; SB_SAVED_PAGES_OK=$PAGES_OK
log "chromeflags: $(call chromeflags --arg "mp-keep-sandbox" --extra pkg:s:com.brave.browser)"
call stop --arg org.chromium.chrome >/dev/null
for SBB in "com.brave.browser brave-sandbox" "org.chromium.chrome chromium-sandbox"; do
  read -r SBP SBT <<< "$SBB"
  if adb shell pm path "$SBP" >/dev/null 2>&1; then
    browser_test "$SBP" "$SBT"
    log "INFO sandbox-on $SBT page=$LAST_PAGE_OK renderer deaths=$LAST_RDIED"
  fi
done
log "chromeflags cleared: $(call chromeflags --extra pkg:s:com.brave.browser)"
BROWSERS_OK=$SB_SAVED_BROWSERS_OK; PAGES_OK=$SB_SAVED_PAGES_OK

# ---- 1.7 checks ---------------------------------------------------------------------------------------------
# (a) install source: the guest must see the installer the phone recorded for it (Pairip's local installer check
#     reads getInstallSourceInfo().getInstallingPackageName()); getInstallerPackageName agrees.
# (b) Play's PackageInfo is the real one or absent, never the old signature-less fake (GMS SERVICE_INVALID).
# (c) a Pairip-style licence bind returns at once (no Play Store on google_apis images -> false), the engine routed it
#     to the phone's Play Store (not a copy in the space), and the guest's main thread never hung.
# (d) the default locale the guest saw at Application start is still the default in its activity, also when Mi
#     Parallel's own language differs from the guest's (SDK 33+: per-app locale on Mi Parallel) — Chrome Dev's kill.
INSTSRC_OK=1; VEND_OK=0; LIC_OK=0; LOCSTAB_OK=0
G_SRC="$(echo "$REP" | grep -o 'MP_INSTALL_SRC=[^ )]*' | cut -d= -f2)"
G_INS="$(echo "$REP" | grep -o 'MP_INSTALLER=[^ )]*' | cut -d= -f2)"
if [ "${SDK:-0}" -ge 30 ] 2>/dev/null; then
  [ "$G_SRC" = "$HOST_INST" ] && [ "$G_INS" = "$HOST_INST" ] || INSTSRC_OK=0
fi
log "RESULT install source reported as the phone recorded it (phone=$HOST_INST guest src=$G_SRC installer=$G_INS): $([ "$INSTSRC_OK" = 1 ] && echo PASS || echo FAIL)"
case "$REP" in *"MP_VENDING_FAKE=0"*) VEND_OK=1;; esac
log "RESULT Play PackageInfo real or absent, never the fake ($(echo "$REP" | grep -o 'MP_VENDING=[^ ]* MP_VENDING_FAKE=[01]')): $([ "$VEND_OK" = 1 ] && echo PASS || echo FAIL)"
LIC_MS="$(echo "$LIC_CALL" | grep -o 'call_ms=[0-9]*' | cut -d= -f2)"
if [ -n "$LIC_MS" ] && [ "$LIC_MS" -lt 2000 ] && [ -n "$ROUTE_LINE" ] && [ "${GUEST_HANGS:-1}" = 0 ]; then
  # answered = returned false at once, or connected / null binding / "DONE ret=true" (only logged once answered);
  # never MP_LIC_TIMEOUT (the bind was accepted but nobody answered — the dead in-space Play case)
  case "$LIC_CALL $LIC_LINE" in
    *MP_LIC_TIMEOUT*) LIC_OK=0;;
    *"MP_LIC_RET=false"*|*MP_LIC_CONNECTED*|*MP_LIC_NULL_BINDING*|*"MP_LIC_DONE ret=true"*) LIC_OK=1;;
  esac
fi
log "RESULT licence bind returns at once, routed to the phone's Play Store, no main-thread hang: $([ "$LIC_OK" = 1 ] && echo PASS || echo FAIL) [$LIC_CALL | $LIC_LINE | route: ${ROUTE_LINE:-none} | guest hangs: $GUEST_HANGS]"
case "$REP" in *MP_LOCALE_STABLE*) LOCSTAB_OK=1;; esac
log "INFO guest locale (default language): $(echo "$REP" | grep -o 'MP_LOCALE_[A-Z]* early=[^ ]* now=[^ )]*')"
if [ "${SDK:-0}" -ge 33 ] 2>/dev/null && [ "$LOCSTAB_OK" = 1 ]; then
  log "== guest locale while Mi Parallel itself uses another language (fa-IR,en-US)"
  adb shell cmd locale set-app-locales "$HOST" --locales fa-IR,en-US 2>&1 | tee -a "$SUMMARY"
  sleep 3
  call stop --arg "$GUEST" >/dev/null
  adb logcat -c || true
  relaunch_guest
  REPL="$(guest_report)"
  log "guest locale with Mi Parallel in fa-IR: $(echo "$REPL" | grep -o 'MP_LOCALE_[A-Z]* early=[^ ]* now=[^ )]*')"
  case "$REPL" in *MP_LOCALE_STABLE*) LOCSTAB_OK=1;; *) LOCSTAB_OK=0;; esac
  call events --extra lines:i:80 | grep -P "\tlocale\t" | tail -2 | cut -c1-300 | tee -a "$SUMMARY"
  adb shell cmd locale set-app-locales "$HOST" --locales "" >/dev/null 2>&1 || true
fi
log "RESULT guest default locale stable from Application start to activity: $([ "$LOCSTAB_OK" = 1 ] && echo PASS || echo FAIL)"

# ---- 1.9: AppOps typed results, manifest receivers, engine receiver count, Google services in a 2nd space ----------
# (a) the guest's own report: AppOps calls (SyncNotedAppOp on API 31+) and a manifest-declared receiver
APPOPS_OK=0; MANIFEST_RCV_OK=0
case "$REP" in *"MP_APPOPS=ok"*) APPOPS_OK=1;; esac
case "$REP" in *"MP_MANIFEST_RCV=ok"*) MANIFEST_RCV_OK=1;; esac
grep -q "MP_MANIFEST_RCV_OK" "$OUT/logcat.txt" 2>/dev/null && MANIFEST_RCV_OK=1
log "RESULT AppOps note/start/proxy/check return typed results (no ClassCastException): $([ "$APPOPS_OK" = 1 ] && echo PASS || echo FAIL) [$(echo "$REP" | grep -o 'appops=[^)]*)' | head -1)]"
log "RESULT guest broadcast reaches its manifest receiver through the shared proxy receiver: $([ "$MANIFEST_RCV_OK" = 1 ] && echo PASS || echo FAIL)"
# (b) the engine process (:black) must keep a bounded number of registered receivers however many installs happen.
#     v1.8 registered one receiver per guest manifest filter and leaked them on every install -> "Too many receivers,
#     total of 1000" on the user's phone, after which adding Google services to space 2 failed.
black_pid() { adb shell pidof "$HOST:black" 2>/dev/null | tr -d '\r' | awk '{print $1}'; }
rcv_count() {
  local p; p="$(black_pid)"
  if [ -z "$p" ]; then echo -1; return; fi
  # live receivers only: the "Registered Receivers:" section (history/resolver sections repeat old and per-action entries)
  adb shell dumpsys activity broadcasts 2>/dev/null | tr -d '\r' | awk '/Registered Receivers:/{f=1;next} /Receiver Resolver Table:/{f=0} f' \
    | grep -oE "^ *\* ReceiverList\{[0-9a-f]+ $p $HOST:black/" | sort -u | wc -l | tr -d ' '
}
RCV_OK=0; GMS2_OK=0
log "== engine receivers before: $(rcv_count)"
R0="$(rcv_count)"
for n in 1 2 3 4 5; do
  log "add guest to space 2 (#$n): $(call add --arg "$GUEST" --extra user:i:1)"
  call uninstall --arg "$GUEST" --extra user:i:1 >/dev/null
  if adb shell pm path org.mozilla.firefox >/dev/null 2>&1; then
    call add --arg org.mozilla.firefox --extra user:i:1 >/dev/null; call uninstall --arg org.mozilla.firefox --extra user:i:1 >/dev/null
  fi
done
G1="$(call gms --arg on --extra user:i:1)"; log "Google services on in space 2: $G1"
G2="$(call gms --arg off --extra user:i:1)"; log "Google services off in space 2: $G2"
G3="$(call gms --arg on --extra user:i:1)"; log "Google services on again in space 2: $G3"
R1="$(rcv_count)"
log "engine receivers after 10 add/remove + Google services on/off/on in space 2: $R1 (before $R0)"
adb shell dumpsys activity broadcasts > "$OUT/broadcasts-dump.txt" 2>&1
if [ "$R1" -ge 0 ] && [ "$R1" -le 40 ] && [ "$R0" -ge 0 ] && [ "$R1" -le $((R0 + 3)) ]; then RCV_OK=1; fi
log "RESULT engine receiver count stays bounded (before=$R0 after=$R1, limit 40): $([ "$RCV_OK" = 1 ] && echo PASS || echo FAIL)"
case "$G1|$G3" in *SKIP*) GMS2_OK=1; log "RESULT Google services in space 2: SKIP (no Google services on this image)";;
  *"result=OK"*"|"*"result=OK"*) GMS2_OK=1; log "RESULT Google services switch in space 2 (on/off/on): PASS";;
  *) log "RESULT Google services switch in space 2 (on/off/on): FAIL";; esac
call gms --arg off --extra user:i:1 >/dev/null
call events --extra lines:i:300 | grep -E $'\t(receivers|install_failed|monitor_failed|binder_threads)\t' | tail -8 | cut -c1-300 | tee -a "$SUMMARY"

# ---- 1.10: Chromium-style first run. The first-run screen sends a PendingIntent for the main activity and finishes
#      only when that activity resumes (FirstRunActivity.completeFirstRunExperience). Before 1.10 the engine answered the
#      guest's PendingIntent.send() with START_SUCCESS without sending it, so Brave's "Start browsing" and Chrome's
#      "Stay signed out" did nothing. The guest's FreHostActivity/FreActivity/FreDoneActivity reproduce that flow.
FRE_OK=0
log "== first-run screen completes through its PendingIntent"
adb logcat -c || true
call stop --arg "$GUEST" >/dev/null; sleep 1
# start from Mi Parallel in the foreground (right after HOME Android defers background activity starts ~5 s)
adb shell input keyevent KEYCODE_HOME; sleep 1
adb shell am start -n "$HOST/com.milad.micloner.MainActivity" >/dev/null 2>&1; sleep 3
log "fre: $(call fre --arg "$GUEST")"
sleep 7
uidump "$OUT/ui-fre-guest-1.xml"; adb exec-out screencap -p > "$OUT/fre-guest-1.png" || true
FRE_TAP=0
uitap "$OUT/ui-fre-guest-1.xml" "MP Start browsing" && FRE_TAP=1
sleep 7
uidump "$OUT/ui-fre-guest-2.xml"; adb exec-out screencap -p > "$OUT/fre-guest-2.png" || true
FRE_LOG="$(adb logcat -d -s MPGuestTest 2>/dev/null | tr -d '\r' | grep 'GUEST_FRE' | sed 's/.*GUEST_FRE/GUEST_FRE/' | tr '\n' '|')"
log "guest first-run log: $FRE_LOG"
call events --extra lines:i:120 | grep -P "\tpending_(send|open)\t" | tail -4 | cut -c1-300 | tee -a "$SUMMARY"
if [ "$FRE_TAP" = 1 ] && echo "$FRE_LOG" | grep -q "MP_FRE_DONE orig=orig-ok" \
   && grep -q 'MP_FRE_DONE' "$OUT/ui-fre-guest-2.xml" 2>/dev/null && ! grep -q 'MP_FRE_SCREEN' "$OUT/ui-fre-guest-2.xml" 2>/dev/null; then FRE_OK=1; fi
log "INFO fill-in extras reach the target: $(echo "$FRE_LOG" | grep -q 'fill=fill-ok' && echo yes || echo no); two PendingIntents with one request code stay distinct: $(echo "$FRE_LOG" | grep -q 'distinct=true' && echo yes || echo no)"
log "INFO synthetic first-run flow (guest FreHostActivity, non-gating): $([ "$FRE_OK" = 1 ] && echo PASS || echo FAIL) [tap=$FRE_TAP]"
# Gate on the REAL Chromium first run: Cromite's FirstRunActivity must send its completion PendingIntent through the
# engine and that PendingIntent must open Cromite's main activity (before 1.10 the send never left the guest).
CROMITE_FRE_OK=0
if ! adb shell pm path org.cromite.cromite >/dev/null 2>&1; then CROMITE_FRE_OK=skip
elif grep -P '\tpending_send\t' "$OUT/events-b-cromite.txt" 2>/dev/null | grep -q 'result=0' \
   && grep -P '\tpending_open\t' "$OUT/events-b-cromite.txt" 2>/dev/null | grep -q 'org.cromite.cromite/com.google.android.apps.chrome.Main'; then CROMITE_FRE_OK=1; fi
log "RESULT Chromium (Cromite) first-run completion PendingIntent sent and opens the browser's main activity: $([ "$CROMITE_FRE_OK" = 0 ] && echo FAIL || echo "PASS ($CROMITE_FRE_OK)")"
call stop --arg "$GUEST" >/dev/null

# ---- 1.11.2: "Add account to device". Chromium starts Settings.ACTION_ADD_ACCOUNT when AccountManager can't add the
#      account itself; the engine used to hand that to the phone, so the PHONE's Settings -> Accounts opened outside the
#      space (device report 2026-12-18). Now it stays in the space: (a) a type an app in the space authenticates opens
#      that authenticator's own screen in the space and returns to the guest when it closes; (b) a type nobody in the
#      space provides shows a message and the guest stays on screen. Never the phone's Settings.
ADDACCT_OK=1
for AT in com.miladi.mptest.account com.example.mp.none; do
  log "== add account ($AT)"
  adb shell input keyevent KEYCODE_HOME; sleep 1
  adb shell am start -n "$HOST/com.milad.micloner.MainActivity" >/dev/null 2>&1; sleep 3
  adb logcat -c || true
  log "addacct: $(call addacct --arg "$AT")"
  sleep 3
  adb shell dumpsys activity activities > "$OUT/addacct-$AT-a.txt" 2>&1
  adb exec-out screencap -p > "$OUT/addacct-$AT-a.png" || true
  sleep 7
  adb shell dumpsys activity activities > "$OUT/addacct-$AT-b.txt" 2>&1
  adb exec-out screencap -p > "$OUT/addacct-$AT-b.png" || true
  uidump "$OUT/ui-addacct-$AT.xml"
  AL="$(adb logcat -d -s MPGuestTest 2>/dev/null | tr -d '\r' | grep -E 'GUEST_(ADDACCT|ACCT_LOGIN)' | sed 's/.*GUEST_/GUEST_/' | tr '\n' '|')"
  AE="$(call events --extra lines:i:80 | grep -P '\taccount_(route|bind_failed|timeout)\t' | tail -4 | cut -f5,8 | tr '\n' '|' | cut -c1-500)"
  FR_A="$(grep -m1 -E 'mResumedActivity|topResumedActivity|ResumedActivity:' "$OUT/addacct-$AT-a.txt" | grep -oE '[a-z.]+/[^ ]+' | head -1)"
  FR_B="$(grep -m1 -E 'mResumedActivity|topResumedActivity|ResumedActivity:' "$OUT/addacct-$AT-b.txt" | grep -oE '[a-z.]+/[^ ]+' | head -1)"
  log "INFO add account $AT: guest=[$AL] events=[$AE] front@3s=[$FR_A] front@10s=[$FR_B]"
  ok=1
  case "$FR_A$FR_B" in *com.android.settings*|*Settings*) ok=0;; esac
  grep -q 'MP_ADDACCT_SCREEN' "$OUT/ui-addacct-$AT.xml" 2>/dev/null || ok=0
  echo "$AE" | grep -q 'kept in the space' || ok=0
  if [ "$AT" = com.miladi.mptest.account ]; then echo "$AL" | grep -q 'ACCT_LOGIN shown' || ok=0; fi
  log "RESULT add-account settings for $AT stay in the space and return to the app: $([ "$ok" = 1 ] && echo PASS || echo FAIL)"
  [ "$ok" = 1 ] || ADDACCT_OK=0
  call stop --arg "$GUEST" >/dev/null
done

# ---- 1.11.2: Google Play services ON in the space (the user's setup). (a) it must not crash-loop: Play services
#      sends broadcasts to UserHandle.ALL, which the system refused for Mi Parallel ("asks to run as user -1") and
#      Play services died every ~5 s on the phone; (b) Chrome's "Add account to device" for "com.google" then stays in
#      the space (Google's own sign-in screen when Play services is up, else a message) - never the phone's Settings.
GMSIN_OK=1
GI="$(call gms --arg on)"; log "Google services on in space 1: $GI"
case "$GI" in *SKIP*) log "RESULT Google services in the space do not crash-loop: SKIP";;
*)
  T1="$(adb shell "date '+%Y-%m-%d %H:%M:%S'" | tr -d '\r')"
  adb shell input keyevent KEYCODE_HOME; sleep 1
  adb shell am start -n "$HOST/com.milad.micloner.MainActivity" >/dev/null 2>&1; sleep 3
  adb logcat -c || true
  log "addacct com.google: $(call addacct --arg com.google)"
  sleep 12
  adb shell dumpsys activity activities > "$OUT/addacct-google.txt" 2>&1
  adb exec-out screencap -p > "$OUT/addacct-google.png" || true
  uidump "$OUT/ui-addacct-google.xml"
  sleep 30
  GEV="$(call events --extra lines:i:600 | awk -v t0="$T1" 'substr($0,1,19) >= t0')"
  GDIED="$(echo "$GEV" | grep -P '\tprocess_died\t' | grep -cP '\tcom.google.android.gms\t')"
  GCR="$(echo "$GEV" | grep -P '\tcrash\t' | grep -cP '\tcom.google.android.gms\t')"
  XU="$(grep -c 'asks to run as user -' "$OUT/logcat.txt")"
  FRG="$(grep -m1 -E 'mResumedActivity|topResumedActivity|ResumedActivity:' "$OUT/addacct-google.txt" | grep -oE '[a-z.]+/[^ ]+' | head -1)"
  log "INFO Google services in space 1 for 45 s: crashes=$GCR process deaths=$GDIED cross-user refusals in logcat (whole run)=$XU; add account com.google: front=[$FRG] events=[$(echo "$GEV" | grep -P '\taccount_(route|bind_failed|timeout)\t' | cut -f5,8 | tr '\n' '|' | cut -c1-500)]"
  [ "$GCR" = 0 ] || GMSIN_OK=0
  case "$FRG" in *com.android.settings*) GMSIN_OK=0;; esac
  log "RESULT Google services in the space do not crash-loop and 'add Google account' stays in the space: $([ "$GMSIN_OK" = 1 ] && echo PASS || echo FAIL)"
  adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 1
  call stop --arg "$GUEST" >/dev/null
  call gms --arg off >/dev/null
;; esac

# ---- 1.10: "Reset space to factory": every app in space N keeps its install but loses its data and accounts;
#      the same app in another space is untouched.
SRESET_OK=0
SP=2
log "== reset space to factory (space $((SP+1)))"
SR_PKGS="$GUEST"
for p in org.billthefarmer.editor org.fossify.notes; do adb shell pm path "$p" >/dev/null 2>&1 && SR_PKGS="$SR_PKGS $p"; done
for p in $SR_PKGS; do log "add $p to space $((SP+1)): $(call add --arg "$p" --extra user:i:$SP)"; done
for p in $SR_PKGS; do log "plant $p: $(call plant --arg "$p" --extra user:i:$SP)"; done
U0_F0="$(call datafiles --arg "$GUEST")"; U0_A0="$(call accounts --arg "$GUEST")"
log "space 1 guest before: $U0_F0 $U0_A0 | space $((SP+1)) guest before: $(call datafiles --arg "$GUEST" --extra user:i:$SP) $(call accounts --arg "$GUEST" --extra user:i:$SP)"
SR="$(call resetspace --extra user:i:$SP)"
log "resetspace: $SR"
SRESET_OK=1
case "$SR" in *"failed=0"*) ;; *) SRESET_OK=0;; esac
SR_LIST="$(call list --extra user:i:$SP)"
for p in $SR_PKGS; do
  f="$(call datafiles --arg "$p" --extra user:i:$SP)"
  log "after: $p in space $((SP+1)): $f"
  case "$f" in *"files=0"*) ;; *) SRESET_OK=0;; esac
  case "$SR_LIST" in *"$p"*) ;; *) SRESET_OK=0; log "  $p is no longer installed in the space";; esac
done
A2="$(call accounts --arg "$GUEST" --extra user:i:$SP)"
log "after: guest accounts in space $((SP+1)): $A2"
case "$A2" in *"accounts=0"*) ;; *) SRESET_OK=0;; esac
case "$U0_A0" in *"accounts=0"*|*"accounts=-1"*) SRESET_OK=0; log "  precondition: guest has no account in space 1 ($U0_A0)";; esac
case "$U0_F0" in *"files=0"*) SRESET_OK=0; log "  precondition: guest has no data in space 1";; esac
U0_F1="$(call datafiles --arg "$GUEST")"; U0_A1="$(call accounts --arg "$GUEST")"
log "space 1 guest after: $U0_F1 $U0_A1"
[ "$U0_F1" = "$U0_F0" ] && [ "$U0_A1" = "$U0_A0" ] || SRESET_OK=0
log "RESULT reset space to factory: all apps in space $((SP+1)) emptied (data + accounts), still installed, space 1 untouched: $([ "$SRESET_OK" = 1 ] && echo PASS || echo FAIL)"
call events --extra lines:i:80 | grep -P "\t(space_reset|app_reset)\t" | tail -6 | cut -c1-300 | tee -a "$SUMMARY"
for p in $SR_PKGS; do call uninstall --arg "$p" --extra user:i:$SP >/dev/null; done

log "== crash notification"
log "fakecrash: $(call fakecrash --arg "$GUEST")"
adb shell dumpsys notification --noredact 2>/dev/null | grep -E "pkg=com.milad.miparallel|android.title=" | head -10 | tee -a "$SUMMARY"

# ---- 1.8: Reports screen shows app names (labels), not package names ------------------------------------------
UI_LABEL_OK=0
log "== Reports screen (labels instead of package names)"
mkdir -p "$OUT/ui"
adb shell am force-stop "$HOST"; sleep 1
adb shell am start -n "$HOST/com.milad.micloner.MainActivity" --es open logs >/dev/null 2>&1; sleep 6
adb exec-out screencap -p > "$OUT/ui/reports-overview.png" || true
uidump "$OUT/ui/reports-overview.xml"
adb shell am start -n "$HOST/com.milad.micloner.MainActivity" --es open logs --es log_pkg "$GUEST" >/dev/null 2>&1; sleep 4
adb exec-out screencap -p > "$OUT/ui/reports-app.png" || true
uidump "$OUT/ui/reports-app.xml"
WH="$(adb shell wm size 2>/dev/null | tr -d '\r' | grep -o '[0-9]*x[0-9]*' | tail -1)"; SW="${WH%x*}"; SH="${WH#*x}"
if [ -n "$SW" ] && [ -n "$SH" ]; then
  adb shell input swipe $((SW/2)) $((SH*3/4)) $((SW/2)) $((SH/5)) 400 >/dev/null 2>&1; sleep 2
  adb exec-out screencap -p > "$OUT/ui/reports-app-timeline.png" || true
  adb shell am start -n "$HOST/com.milad.micloner.MainActivity" --es open logs >/dev/null 2>&1; sleep 3
  adb shell input swipe $((SW/2)) $((SH*3/4)) $((SW/2)) $((SH/5)) 400 >/dev/null 2>&1; sleep 2
  adb exec-out screencap -p > "$OUT/ui/reports-overview-apps.png" || true
fi
if grep -q 'text="MP Guest Test"' "$OUT/ui/reports-overview.xml" 2>/dev/null && grep -q 'MP Guest Test' "$OUT/ui/reports-app.xml" 2>/dev/null; then UI_LABEL_OK=1; fi
log "INFO reports overview texts: $(grep -o 'text="[^"]\{1,40\}"' "$OUT/ui/reports-overview.xml" 2>/dev/null | head -24 | tr '\n' ' ')"
log "RESULT Reports screen shows the app's name (MP Guest Test) in the overview and the app view: $([ "$UI_LABEL_OK" = 1 ] && echo PASS || echo FAIL)"
# 1.9: "Save to device" next to "Share report" (gating: the button is there); the SAF save itself is tried (info only)
SAVE_BTN_OK=0
grep -q 'text="Save to device"' "$OUT/ui/reports-overview.xml" 2>/dev/null && SAVE_BTN_OK=1
log "RESULT Reports screen has the Save to device button: $([ "$SAVE_BTN_OK" = 1 ] && echo PASS || echo FAIL)"
adb shell am force-stop "$HOST"; sleep 1
adb shell am start -n "$HOST/com.milad.micloner.MainActivity" --es open logs >/dev/null 2>&1; sleep 4
uidump "$OUT/ui/save-0.xml"
SAVE_FLOW="not tried"
if uitap "$OUT/ui/save-0.xml" "Save to device"; then
  sleep 5; uidump "$OUT/ui/save-1.xml"; adb exec-out screencap -p > "$OUT/ui/save-picker.png" || true
  if uitap "$OUT/ui/save-1.xml" "SAVE" || uitap "$OUT/ui/save-1.xml" "Save"; then
    sleep 4; uidump "$OUT/ui/save-2.xml"
    # Android 13+ asks before an app reads the device log (the report includes logcat, same as Share)
    if uitap "$OUT/ui/save-2.xml" "Allow one-time access"; then sleep 6; uidump "$OUT/ui/save-2.xml"; fi
    adb exec-out screencap -p > "$OUT/ui/save-done.png" || true
    if grep -q 'Report saved' "$OUT/ui/save-2.xml" 2>/dev/null; then SAVE_FLOW="snackbar 'Report saved' shown"
    else SAVE_FLOW="picker confirmed, snackbar not seen in the dump"; fi
  else SAVE_FLOW="picker opened, its Save button not found"; fi
fi
log "INFO save to device flow: $SAVE_FLOW"
adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true

# ---- 1.11 features, each proved on the emulator ----
uilong() {  # uilong <dumpfile> <text>: long-press a node
  COORD=$(python3 .github/scripts/uitap.py "$1" "$2" 2>>"$SUMMARY") || return 1
  set -- $COORD; adb shell input swipe $1 $2 $1 $2 900
}
mkdir -p "$OUT/ui"
# (a) per-app fake location: the guest must read the coordinates chosen in Mi Parallel
FAKELOC_OK=0
log "fakeloc: $(call fakeloc --arg "$GUEST" --extra lat:s:35.6892 --extra lng:s:51.3890)"
log "relaunch: $(call launch --arg "$GUEST")"
for t in $(seq 1 20); do
  L="$(adb logcat -d -s MPGuestTest 2>/dev/null | tr -d '\r' | grep 'GUEST_LOC' | tail -1)"
  case "$L" in *35.6892,51.3890*) FAKELOC_OK=1; break;; esac
  sleep 1
done
log "guest location: $L"
log "fakeloc off: $(call fakeloc --arg "$GUEST")"
log "RESULT per-app fake location reaches the app (Tehran preset 35.6892,51.3890): $([ "$FAKELOC_OK" = 1 ] && echo PASS || echo FAIL)"
# (b) per-app storage + clear cache (keeps data)
CACHE_OK=0
call stop --arg "$GUEST" >/dev/null
log "plant: $(call plant --arg "$GUEST")"
log "plantcache: $(call plantcache --arg "$GUEST")"
ST1="$(call storage --arg "$GUEST")"; log "storage before: $ST1"
CC="$(call clearcache --arg "$GUEST")"; log "clearcache: $CC"
ST2="$(call storage --arg "$GUEST")"; log "storage after: $ST2"
C1=$(echo "$ST1" | grep -o 'cache=[0-9]*' | cut -d= -f2); C2=$(echo "$ST2" | grep -o 'cache=[0-9]*' | cut -d= -f2)
F2=$(echo "$CC" | grep -o 'files=[0-9]*' | cut -d= -f2)
if [ "${C1:-0}" -ge 262144 ] && [ "${C2:-1}" = 0 ] && [ "${F2:-0}" -ge 1 ]; then CACHE_OK=1; fi
log "RESULT storage shows the cache and Clear cache empties it while app data stays: $([ "$CACHE_OK" = 1 ] && echo PASS || echo FAIL)"
# (c) home layouts: "Spaces as cards" (settings switch) and the default grid, plus the device picker with brand logos.
#     A phone-sized display for these screenshots (the default AVD screen is 320x640).
adb shell wm size 720x1520 >/dev/null 2>&1; adb shell wm density 320 >/dev/null 2>&1; sleep 2
LAYOUT_OK=0
log "layout: $(call layout --arg cards)"
adb shell am force-stop "$HOST"; sleep 1
adb shell am start -n "$HOST/com.milad.micloner.MainActivity" >/dev/null 2>&1; sleep 5
uidump "$OUT/ui/layout-cards.xml"
for k in 1 2; do
  grep -q 'content-desc="Space menu"' "$OUT/ui/layout-cards.xml" 2>/dev/null && grep -qE 'text="[0-9]+ spaces? ·' "$OUT/ui/layout-cards.xml" 2>/dev/null && break
  sleep 3; uidump "$OUT/ui/layout-cards.xml"
done
adb exec-out screencap -p > "$OUT/ui/layout-cards.png" || true
# the cards layout: header "N spaces · M apps" and a per-space card menu (the grid has neither)
if grep -q 'content-desc="Space menu"' "$OUT/ui/layout-cards.xml" 2>/dev/null && grep -qE 'text="[0-9]+ spaces? ·' "$OUT/ui/layout-cards.xml" 2>/dev/null; then LAYOUT_OK=1; fi
WH="$(adb shell wm size 2>/dev/null | tr -d '\r' | grep -o '[0-9]*x[0-9]*' | tail -1)"; SW="${WH%x*}"; SH="${WH#*x}"
[ -n "$SW" ] && { adb shell input swipe $((SW/2)) $((SH*3/4)) $((SW/2)) $((SH/4)) 400 >/dev/null 2>&1; sleep 2; adb exec-out screencap -p > "$OUT/ui/layout-cards-2.png" || true; uidump "$OUT/ui/layout-cards-2.xml"; }
log "INFO cards layout 'New space' card after scrolling: $(grep -c 'text="New space"' "$OUT/ui/layout-cards-2.xml" 2>/dev/null)"
# the settings page with the switch (the bottom bar's unselected tabs are icons without labels: open it by deep link)
adb shell am force-stop "$HOST"; sleep 1
adb shell am start -n "$HOST/com.milad.micloner.MainActivity" --es open settings >/dev/null 2>&1; sleep 5
uidump "$OUT/ui/nav.xml"
if grep -q 'text="Appearance"' "$OUT/ui/nav.xml"; then
  cp "$OUT/ui/nav.xml" "$OUT/ui/settings-0.xml"
  if uitap "$OUT/ui/settings-0.xml" "Appearance"; then
    sleep 2; uidump "$OUT/ui/settings-layout.xml"; adb exec-out screencap -p > "$OUT/ui/settings-layout.png" || true
    grep -q 'text="Home layout"' "$OUT/ui/settings-layout.xml" || LAYOUT_OK=0
    # switch back to the grid from the settings card itself
    uitap "$OUT/ui/settings-layout.xml" "App grid" && sleep 1
  else LAYOUT_OK=0; fi
else LAYOUT_OK=0; fi
log "layout after tapping App grid in settings: $(call layout)"
case "$(call layout)" in *layout=grid*) ;; *) LAYOUT_OK=0;; esac
adb shell am force-stop "$HOST"; sleep 1
adb shell am start -n "$HOST/com.milad.micloner.MainActivity" >/dev/null 2>&1; sleep 5
uidump "$OUT/ui/layout-grid.xml"
for k in 1 2; do
  grep -q 'MP Guest Test' "$OUT/ui/layout-grid.xml" 2>/dev/null && break
  sleep 3; uidump "$OUT/ui/layout-grid.xml"
done
adb exec-out screencap -p > "$OUT/ui/layout-grid.png" || true
log "RESULT home layout 'Spaces as cards' + settings switch back to the grid: $([ "$LAYOUT_OK" = 1 ] && echo PASS || echo FAIL)"
# device picker: long-press the guest -> Device profile -> brand list with logos
PICKER_OK=0
if uilong "$OUT/ui/layout-grid.xml" "MP Guest Test"; then
  sleep 2; uidump "$OUT/ui/options.xml"; adb exec-out screencap -p > "$OUT/ui/app-options.png" || true
  for k in 1 2 3; do
    grep -q 'text="Device profile"' "$OUT/ui/options.xml" && break
    adb shell input swipe $((SW/2)) $((SH*4/5)) $((SW/2)) $((SH*2/5)) 500 >/dev/null 2>&1; sleep 1; uidump "$OUT/ui/options.xml"
  done
  if uitap "$OUT/ui/options.xml" "Device profile"; then
    sleep 3; uidump "$OUT/ui/picker.xml"
    for k in 1 2; do
      grep -q 'content-desc="Samsung"' "$OUT/ui/picker.xml" 2>/dev/null && grep -q 'content-desc="Xiaomi"' "$OUT/ui/picker.xml" 2>/dev/null && break
      sleep 2; uidump "$OUT/ui/picker.xml"
    done
    adb exec-out screencap -p > "$OUT/ui/device-picker.png" || true
    grep -q 'content-desc="Samsung"' "$OUT/ui/picker.xml" && grep -q 'content-desc="Xiaomi"' "$OUT/ui/picker.xml" && PICKER_OK=1
  fi
fi
adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 1
log "RESULT device picker shows brands with logos (Samsung, Xiaomi logos): $([ "$PICKER_OK" = 1 ] && echo PASS || echo FAIL)"
# the app options sheet with the new Storage row (screenshot), then back to the default display
if uilong "$OUT/ui/layout-grid.xml" "MP Guest Test"; then
  sleep 2; uidump "$OUT/ui/options2.xml"
  for k in 1 2 3; do grep -q 'text="Storage"' "$OUT/ui/options2.xml" && break
    adb shell input swipe $((SW/2)) $((SH*4/5)) $((SW/2)) $((SH*2/5)) 500 >/dev/null 2>&1; sleep 1; uidump "$OUT/ui/options2.xml"; done
  adb exec-out screencap -p > "$OUT/ui/app-options-storage.png" || true
  if uitap "$OUT/ui/options2.xml" "Storage"; then sleep 2; adb exec-out screencap -p > "$OUT/ui/storage-dialog.png" || true; fi
  if uitap "$OUT/ui/options2.xml" "Fake location"; then :; fi
fi
adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell wm size reset >/dev/null 2>&1; adb shell wm density reset >/dev/null 2>&1

# ---- 1.12: Permission check, notifications from apps in the space, background-start fallback, an app's own
#      "App info" -> Mi Parallel's page, share into a chosen app x space, "Opening <App>" splash. Screenshots of the
#      new screens: $OUT/ui/v1120-*.png (phone-sized display). ----
adb shell wm size 720x1520 >/dev/null 2>&1; adb shell wm density 320 >/dev/null 2>&1; sleep 2
WH="$(adb shell wm size 2>/dev/null | tr -d '\r' | grep -o '[0-9]*x[0-9]*' | tail -1)"; SW="${WH%x*}"; SH="${WH#*x}"
shot() { adb exec-out screencap -p > "$OUT/ui/v1120-$1.png" 2>/dev/null || true; }
gl() { adb logcat -d -s MPGuestTest 2>/dev/null | tr -d '\r' | grep "$1" | sed "s/.*$1/$1/" | tail -${2:-1}; }
front() { adb shell dumpsys activity activities 2>/dev/null | tr -d '\r' | grep -m1 -E 'mResumedActivity|topResumedActivity|ResumedActivity:' | grep -oE '[a-z][a-z0-9_.]*/[^ }]+' | head -1; }
home_mp() { adb shell input keyevent KEYCODE_HOME; sleep 1; adb shell am start -n "$HOST/com.milad.micloner.MainActivity" >/dev/null 2>&1; sleep 3; }
shade_open() { adb shell cmd statusbar expand-notifications >/dev/null 2>&1; sleep 2; }
shade_close() { adb shell cmd statusbar collapse >/dev/null 2>&1; sleep 1; }
notif_dump() { adb shell dumpsys notification --noredact 2>/dev/null | tr -d '\r' > "$1"; }
call notifmute --arg "$GUEST" --extra on:b:true >/dev/null
BAD0=$(grep -c 'Bad notification' "$OUT/logcat.txt")

# (a) notifications posted by an app in the space: resource icons arrive as bitmaps, two tags with one id stay two
#     notifications, the custom layout one is posted, "<App> · <Space>" sub-text, nothing "Bad notification".
NOTIF_OK=0
log "== notifications from an app in the space"
home_mp; adb logcat -c || true
log "notif probe: $(call guestact --arg NotifProbeActivity)"
sleep 6
notif_dump "$OUT/notif-1.txt"
NP="$(gl GUEST_NOTIF)"
NT=$(grep -c 'android.title=String (MP_NOTIF_' "$OUT/notif-1.txt"); NRES=$(grep -c 'typ=RESOURCE.*com.miladi.mptest' "$OUT/notif-1.txt")
NSUB=$(grep -c 'android.subText=String (MP Guest Test · Space 1' "$OUT/notif-1.txt"); NBMP=$(grep -c 'typ=BITMAP' "$OUT/notif-1.txt")
BAD=$(( $(grep -c 'Bad notification' "$OUT/logcat.txt") - BAD0 ))
log "INFO notifications: guest=[$NP] titles=$NT bitmap_icons=$NBMP guest_resource_icons=$NRES subtext=$NSUB bad_notification(since 1.12 checks)=$BAD black_alive=$([ -n "$(black_pid)" ] && echo yes || echo no)"
shade_open; uidump "$OUT/ui/v1120-notifications.xml"
# 4+ notifications of one app are bundled by Android: open the bundle for the screenshot and the tap
if uitap "$OUT/ui/v1120-notifications.xml" "Expand"; then sleep 2; uidump "$OUT/ui/v1120-notifications.xml"; fi
shot notifications
NTAP=no
if uitap "$OUT/ui/v1120-notifications.xml" "MP_NOTIF_RES"; then sleep 6; gl GUEST_SECOND | grep -q 'from_notif=true' && NTAP=yes; fi
shade_close
log "INFO notification tap opens the app's screen in the space: $NTAP"
[ "$NT" -ge 4 ] && [ "$NRES" = 0 ] && [ "$NSUB" -ge 1 ] && [ "$NBMP" -ge 1 ] && [ "$BAD" = 0 ] && [ -n "$(black_pid)" ] && NOTIF_OK=1
log "RESULT notifications of an app in the space: 4 posted (tags kept), bitmap icons, '<App> · <Space>' sub-text, no Bad notification: $([ "$NOTIF_OK" = 1 ] && echo PASS || echo FAIL)"
# (b) per-app notifications switch
MUTE_OK=0
log "notif off: $(call notifmute --arg "$GUEST" --extra on:b:false)"
call guestact --arg NotifProbeActivity --extra k:s:only --extra v:s:MP_NOTIF_MUTED >/dev/null; sleep 5
notif_dump "$OUT/notif-2.txt"
M1=$(grep -c 'android.title=String (MP_NOTIF_MUTED' "$OUT/notif-2.txt")
log "notif on: $(call notifmute --arg "$GUEST" --extra on:b:true)"
call guestact --arg NotifProbeActivity --extra k:s:only --extra v:s:MP_NOTIF_UNMUTED >/dev/null; sleep 5
notif_dump "$OUT/notif-3.txt"
M2=$(grep -c 'android.title=String (MP_NOTIF_UNMUTED' "$OUT/notif-3.txt")
MEV="$(call events --extra lines:i:80 | grep -cP '\tnotif_muted\t')"
[ "$M1" = 0 ] && [ "$M2" -ge 1 ] && [ "$MEV" -ge 1 ] && MUTE_OK=1
log "RESULT per-app notifications switch (off: not shown + notif_muted event, on: shown): $([ "$MUTE_OK" = 1 ] && echo PASS || echo FAIL) [off=$M1 on=$M2 events=$MEV]"

# (c) background start: the app opens a screen 15 s after it went to the background (past Android's grace period).
#     Either the system lets it open, or Mi Parallel posts "Tap to open <App>" and the tap opens that screen.
BG_OK=0
log "== background start fallback"
# fresh app state: the notification tap above left a task whose root is SecondActivity; Android (and the engine) only
# bring such a task to front for an equal intent, which is not what this probe measures
call stop --arg "$GUEST" >/dev/null; sleep 2
home_mp; adb logcat -c || true
log "bgstart: $(call guestact --arg BgStartActivity --extra delay:i:15000)"
sleep 3; adb shell input keyevent KEYCODE_HOME; sleep 30
BGS="$(gl GUEST_BGSTART 2)"; BGSEC="$(gl GUEST_SECOND)"
notif_dump "$OUT/notif-bg.txt"
BGN=$(grep -c 'android.title=String (Tap to open MP Guest Test' "$OUT/notif-bg.txt")
BGE="$(call events --extra lines:i:120 | grep -P '\tbg_start_blocked\t' | tail -1 | cut -f5,8 | cut -c1-200)"
log "INFO background start: guest=[$BGS] second=[$BGSEC] fallback_notification=$BGN event=[$BGE] front=[$(front)]"
BGWAY=none
if echo "$BGSEC" | grep -q 'from_bg=true'; then BGWAY=opened_directly; BG_OK=1
elif [ "$BGN" -ge 1 ]; then
  shade_open; shot bgstart-notification; uidump "$OUT/ui/v1120-bgstart.xml"
  if uitap "$OUT/ui/v1120-bgstart.xml" "Tap to open MP Guest Test"; then
    sleep 8
    gl GUEST_SECOND | grep -q 'from_bg=true' && { BGWAY=fallback_tap_opened; BG_OK=1; } || BGWAY=fallback_tap_no_screen
  else BGWAY=fallback_not_tappable; fi
  shade_close
fi
log "RESULT background start: the screen opens or 'Tap to open' brings it up ($BGWAY): $([ "$BG_OK" = 1 ] && echo PASS || echo FAIL)"
call stop --arg "$GUEST" >/dev/null

# (d) the app's own "App info" / notification settings open Mi Parallel's page for it (not the phone's app info)
SETR_OK=1
for A in details notif; do
  log "== app settings from inside the space ($A)"
  home_mp; adb logcat -c || true
  if [ "$A" = notif ]; then call guestact --arg SettingsProbeActivity --extra k:s:action --extra v:s:notif >/dev/null
  else call guestact --arg SettingsProbeActivity >/dev/null; fi
  sleep 6
  F="$(front)"; uidump "$OUT/ui/v1120-app-page-$A.xml"; shot "app-page-$A"
  SE="$(call events --extra lines:i:60 | grep -P '\tsettings_route\t' | tail -1 | cut -f8 | cut -c1-160)"
  log "INFO app settings ($A): guest=[$(gl GUEST_SETTINGS)] front=[$F] event=[$SE]"
  ok=1
  case "$F" in com.milad.miparallel/*MainActivity*) ;; *) ok=0;; esac
  grep -q 'text="MP Guest Test"' "$OUT/ui/v1120-app-page-$A.xml" || ok=0
  grep -q 'text="Notifications"' "$OUT/ui/v1120-app-page-$A.xml" || ok=0
  log "RESULT app's own settings ($A) open Mi Parallel's page for the app in its space: $([ "$ok" = 1 ] && echo PASS || echo FAIL)"
  [ "$ok" = 1 ] || SETR_OK=0
  adb shell input keyevent KEYCODE_BACK; sleep 1
done

# (e) share into a chosen app x space: text through the picker, then a file from an app on the phone (its own
#     provider + read grant), which the app in the space must be able to read.
SHARE_OK=1
log "== share into the space"
home_mp; adb logcat -c || true
adb shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT MP_SHARE_HI -n "$HOST/com.milad.micloner.share.ShareIntoSpaceActivity" >/dev/null 2>&1
sleep 5; uidump "$OUT/ui/v1120-share-picker.xml"; shot share-picker
if uitap "$OUT/ui/v1120-share-picker.xml" "MP Guest Test"; then sleep 8; fi
ST="$(gl GUEST_SHARE)"; log "INFO share text: guest=[$ST]"
echo "$ST" | grep -q 'text=MP_SHARE_HI' || SHARE_OK=0
log "RESULT share text into an app in the space (picker -> app): $(echo "$ST" | grep -q 'text=MP_SHARE_HI' && echo PASS || echo FAIL)"
home_mp; adb logcat -c || true
adb shell am start -n "$GUEST/.ShareOutActivity" >/dev/null 2>&1
sleep 5; uidump "$OUT/ui/v1120-share-file.xml"
if uitap "$OUT/ui/v1120-share-file.xml" "MP Guest Test"; then sleep 8; fi
SF="$(gl GUEST_SHARE)"; shot share-received
log "INFO share file: sender=[$(gl GUEST_SHAREOUT)] guest=[$SF] event=[$(call events --extra lines:i:60 | grep -P '\tshare_into\t' | tail -1 | cut -f8 | cut -c1-160)]"
# the PHONE's copy of the file (the space's own copy of the same app has the same provider authority)
echo "$SF" | grep -q 'read=ok:hello-share-phone' || SHARE_OK=0
log "RESULT a file shared from a phone app is readable by the app in the space (phone's file, copied by Mi Parallel): $(echo "$SF" | grep -q 'read=ok:hello-share-phone' && echo PASS || echo FAIL)"
call stop --arg "$GUEST" >/dev/null

# (f) "Opening <App>" launch splash: a cold Firefox start (long enough to catch the splash); frames read by OCR
#     (informational: the splash may already be gone on a fast emulator)
SPL=org.mozilla.firefox; adb shell pm path "$SPL" >/dev/null 2>&1 || SPL="$GUEST"
home_mp; call stop --arg "$SPL" >/dev/null; sleep 1
call launch --arg "$SPL" --extra direct:b:true >/dev/null
SPLASH=no
for k in 1 2 3 4 5 6; do
  adb exec-out screencap -p > "$OUT/ui/opening-$k.png" 2>/dev/null
  if command -v tesseract >/dev/null 2>&1 && tesseract "$OUT/ui/opening-$k.png" - 2>/dev/null | grep -q 'Opening'; then cp "$OUT/ui/opening-$k.png" "$OUT/ui/v1120-opening.png"; SPLASH=yes; break; fi
done
[ "$SPLASH" = yes ] || cp "$OUT/ui/opening-1.png" "$OUT/ui/v1120-opening.png" 2>/dev/null
log "INFO launch splash 'Opening <App>' caught in a frame ($SPL): $SPLASH"
sleep 5; call stop --arg "$SPL" >/dev/null

# (g) Permission check: the home row and the checklist; every row's Fix opens a screen the phone has; after the
#     battery whitelist and "display over other apps" are granted the pending count drops by those two.
PERM_OK=1
log "== permission check"
P0="$(call perms)"; log "perms before: $P0"
for k in NOTIFICATIONS BATTERY OVERLAY STORAGE; do
  echo "$P0" | grep -q " $k=" || { PERM_OK=0; log "  row $k missing"; }
  echo "$P0" | grep -oE " $k=[A-Z]+(\(rec\))?@[^ ]+" | grep -q '@none' && { PERM_OK=0; log "  row $k: no settings screen resolves"; }
done
N0=$(echo "$P0" | grep -o 'pending=[0-9]*' | cut -d= -f2)
EXP=0; echo "$P0" | grep -q ' BATTERY=MISSING' && EXP=$((EXP+1)); echo "$P0" | grep -q ' OVERLAY=MISSING' && EXP=$((EXP+1))
adb shell am force-stop "$HOST"; sleep 1
adb shell am start -n "$HOST/com.milad.micloner.MainActivity" >/dev/null 2>&1; sleep 6
uidump "$OUT/ui/v1120-perm-home.xml"; shot perm-home
if [ "${N0:-0}" -gt 0 ]; then grep -q 'text="Permission check"' "$OUT/ui/v1120-perm-home.xml" || { PERM_OK=0; log "  home row not shown"; }; fi
adb shell am start -n "$HOST/com.milad.micloner.MainActivity" --es open permissions >/dev/null 2>&1; sleep 4
uidump "$OUT/ui/v1120-perm-sheet.xml"; shot perm-sheet
for t in "Notifications" "Unrestricted battery" "Display over other apps"; do grep -q "text=\"$t\"" "$OUT/ui/v1120-perm-sheet.xml" || { PERM_OK=0; log "  sheet row '$t' missing"; }; done
# the battery row's Fix opens the system's battery screen / dialog (not checked for which one: it differs per API)
if uitap "$OUT/ui/v1120-perm-sheet.xml" "Fix"; then sleep 3; log "INFO first Fix opened: $(front)"; shot perm-fix; adb shell input keyevent KEYCODE_BACK; sleep 2; fi
adb shell cmd deviceidle whitelist +"$HOST" >/dev/null 2>&1; adb shell appops set "$HOST" SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1
P1="$(call perms)"; log "perms after battery whitelist + overlay: $P1"
N1=$(echo "$P1" | grep -o 'pending=[0-9]*' | cut -d= -f2)
[ "$((N0 - N1))" = "$EXP" ] || { PERM_OK=0; log "  pending $N0 -> $N1, expected a drop of $EXP"; }
echo "$P1" | grep -q ' BATTERY=OK' && echo "$P1" | grep -q ' OVERLAY=OK' || PERM_OK=0
adb shell am force-stop "$HOST"; sleep 1
adb shell am start -n "$HOST/com.milad.micloner.MainActivity" --es open permissions >/dev/null 2>&1; sleep 4; shot perm-sheet-after
adb shell input keyevent KEYCODE_BACK; sleep 1
log "RESULT Permission check: rows + fix screens resolve, home row, pending drops by $EXP after granting battery + overlay ($N0 -> $N1): $([ "$PERM_OK" = 1 ] && echo PASS || echo FAIL)"
# settings entry + space settings switch + the app sheet's notifications switch (screenshots)
adb shell am start -n "$HOST/com.milad.micloner.MainActivity" --es open settings >/dev/null 2>&1; sleep 4; shot settings
adb shell am start -n "$HOST/com.milad.micloner.MainActivity" --es open app --es log_pkg "$GUEST" --ei space_user 0 >/dev/null 2>&1; sleep 4; shot app-sheet
adb shell input keyevent KEYCODE_BACK; sleep 1

# (h) an app that is NOT installed on the phone (added from its APK file): its notifications must still render
#     (its icon/layout only exist in Mi Parallel's private copy). Runs last: removes the test app from the phone.
APKNOTIF_OK=skip
log "== notifications of an app added from an APK file (not on the phone)"
adb uninstall "$GUEST" >/dev/null 2>&1; sleep 3
adb shell content write --uri "$URI/apk/guest-only.apk" < "$APKS/guest.apk" 2>&1 | tee -a "$SUMMARY"
AA="$(call addApk --arg guest-only.apk --extra user:i:1)"; log "addApk to space 2: $AA"
case "$AA" in *OK*)
  APKNOTIF_OK=0; adb logcat -c || true
  home_mp; log "notif probe space 2: $(call guestact --arg NotifProbeActivity --extra user:i:1)"
  sleep 7; notif_dump "$OUT/notif-apk.txt"
  AT=$(grep -c 'android.title=String (MP_NOTIF_' "$OUT/notif-apk.txt"); AS=$(grep -c 'android.subText=String (MP Guest Test · Space 2' "$OUT/notif-apk.txt")
  ARES=$(grep -c 'typ=RESOURCE.*com.miladi.mptest' "$OUT/notif-apk.txt"); ABAD=$(( $(grep -c 'Bad notification' "$OUT/logcat.txt") - BAD0 ))
  log "INFO APK-file app notifications: guest=[$(gl GUEST_NOTIF)] titles=$AT subtext=$AS guest_resource_icons=$ARES bad_notification(since 1.12 checks)=$ABAD fix events=[$(call events --extra lines:i:60 | grep -P '\tnotif_fix\t' | tail -2 | cut -f8 | tr '\n' '|' | cut -c1-200)]"
  shade_open; shot notifications-apk-app; shade_close
  [ "$AT" -ge 4 ] && [ "$AS" -ge 1 ] && [ "$ARES" = 0 ] && [ "$ABAD" = 0 ] && [ -n "$(black_pid)" ] && APKNOTIF_OK=1
;; esac
log "RESULT notifications of an app not installed on the phone render (bitmap icons, no Bad notification): $([ "$APKNOTIF_OK" = 0 ] && echo FAIL || echo "PASS ($APKNOTIF_OK)")"
adb shell wm size reset >/dev/null 2>&1; adb shell wm density reset >/dev/null 2>&1

log "== events"
call events --extra lines:i:400 > "$OUT/events.txt"
kill $LOGCAT_PID 2>/dev/null || true
grep -E "MiParallel|MPGuestTest|AndroidRuntime|FATAL|hiddenapi|BlackBox|DEBUG" "$OUT/logcat.txt" > "$OUT/logcat-filtered.txt" || true
log "== done (guest ok=$GUEST_OK split=$SPLIT_OK locale=$LOCALE_OK bypass_runs=$BYPASS_RUNS bypass_filtered=$BYPASS_OK addui=$ADDUI_OK addq=$ADDQ_OK profile=$PROFILE_OK reset=$RESET_OK group=$GROUP_OK alias=$ALIAS_OK role=$ROLE_OK iso=$ISO_OK upd_run=$UPD_RUN_OK upd_cold=$UPD_COLD_OK hang=$HANG_OK browsers=$BROWSERS_OK instsrc=$INSTSRC_OK vending=$VEND_OK lic=$LIC_OK locale_stable=$LOCSTAB_OK iso_churn=$ISO_CHURN_OK ui_labels=$UI_LABEL_OK appops=$APPOPS_OK manifest_rcv=$MANIFEST_RCV_OK receivers=$RCV_OK gms2=$GMS2_OK save_btn=$SAVE_BTN_OK fre_synthetic=$FRE_OK cromite_fre=$CROMITE_FRE_OK reset_space=$SRESET_OK pi=$PI_OK fakeloc=$FAKELOC_OK cache=$CACHE_OK layout=$LAYOUT_OK picker=$PICKER_OK pages=$PAGES_OK pages_gate_fail=[${PAGES_GATE_FAIL# }] fre_same_launch_fail=[${FRE_SAME_FAIL# }] addacct=$ADDACCT_OK gms_in_space=$GMSIN_OK notif=$NOTIF_OK mute=$MUTE_OK bg_start=$BG_OK settings_route=$SETR_OK share=$SHARE_OK perms=$PERM_OK apk_notif=$APKNOTIF_OK brave_relaunch=$BRAVE_RELAUNCH_OK/$BRAVE_RELAUNCH_DEATHS)"
# The build is green only when the engine works with the bypass off (the default), the per-app locale
# call succeeds (SDK 33+), the guest still runs with the bypass on, and Add works both through the real
# button and under rapid repeated taps.
[ "$GUEST_OK" = 1 ] && [ "$SPLIT_OK" = 1 ] && [ "$LOCALE_OK" = 1 ] && [ "$BYPASS_RUNS" = 1 ] \
  && [ "$ADDQ_OK" = 1 ] && { [ "$ADDUI_OK" = 1 ] || [ "$ADDUI_OK" = skip ]; } \
  && [ "$PROFILE_OK" = 1 ] && [ "$RESET_OK" = 1 ] && [ "$GROUP_OK" = 1 ] \
  && [ "$ALIAS_OK" = 1 ] && [ "$ROLE_OK" = 1 ] && [ "$ISO_OK" = 1 ] && [ "$UPD_RUN_OK" = 1 ] && [ "$UPD_COLD_OK" = 1 ] \
  && [ "$HANG_OK" = 1 ] && [ "$BROWSERS_OK" = 1 ] \
  && [ "$INSTSRC_OK" = 1 ] && [ "$VEND_OK" = 1 ] && [ "$LIC_OK" = 1 ] && [ "$LOCSTAB_OK" = 1 ] \
  && [ "$ISO_CHURN_OK" = 1 ] && [ "$UI_LABEL_OK" = 1 ] \
  && [ "$APPOPS_OK" = 1 ] && [ "$MANIFEST_RCV_OK" = 1 ] && [ "$RCV_OK" = 1 ] && [ "$GMS2_OK" = 1 ] && [ "$SAVE_BTN_OK" = 1 ] \
  && [ "$CROMITE_FRE_OK" != 0 ] && [ "$SRESET_OK" = 1 ] \
  && [ "$PI_OK" = 1 ] && [ "$FAKELOC_OK" = 1 ] && [ "$CACHE_OK" = 1 ] && [ "$LAYOUT_OK" = 1 ] && [ "$PICKER_OK" = 1 ] \
  && [ -z "$PAGES_GATE_FAIL" ] && [ -z "$FRE_SAME_FAIL" ] && [ "$ADDACCT_OK" = 1 ] && [ "$GMSIN_OK" = 1 ] \
  && [ "$NOTIF_OK" = 1 ] && [ "$MUTE_OK" = 1 ] && [ "$BG_OK" = 1 ] && [ "$SETR_OK" = 1 ] && [ "$SHARE_OK" = 1 ] \
  && [ "$PERM_OK" = 1 ] && [ "$APKNOTIF_OK" != 0 ]
