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

log "== crash notification"
log "fakecrash: $(call fakecrash --arg "$GUEST")"
adb shell dumpsys notification --noredact 2>/dev/null | grep -E "pkg=com.milad.miparallel|android.title=" | head -10 | tee -a "$SUMMARY"

log "== events"
call events --extra lines:i:400 > "$OUT/events.txt"
kill $LOGCAT_PID 2>/dev/null || true
grep -E "MiParallel|MPGuestTest|AndroidRuntime|FATAL|hiddenapi|BlackBox|DEBUG" "$OUT/logcat.txt" > "$OUT/logcat-filtered.txt" || true
log "== done (guest ok=$GUEST_OK split=$SPLIT_OK bypass_runs=$BYPASS_RUNS bypass_filtered=$BYPASS_OK)"
# The build is green only when the engine works with the bypass off (the default) AND the guest still runs with it on.
[ "$GUEST_OK" = 1 ] && [ "$SPLIT_OK" = 1 ] && [ "$BYPASS_RUNS" = 1 ]
