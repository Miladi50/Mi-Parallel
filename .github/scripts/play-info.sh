#!/usr/bin/env bash
# 1.12 (informational, never gating): Mi Parallel on a Google Play emulator image (real Play Store + Play services).
# Adds Google Play services to space 1, keeps it running for 2 minutes and reports whether it stays up (the push
# stack of apps in the space depends on it). FCM delivery itself needs a Firebase test project and is not tested.
set -u
APK="$1"; OUT="$2"; mkdir -p "$OUT"
HOST=com.milad.miparallel; URI=content://com.milad.miparallel.spacetest
S="$OUT/summary.txt"; : > "$S"
log() { echo "$*" | tee -a "$S"; }
call() { adb shell content call --uri "$URI" --method "$@" 2>&1 | tr -d '\r'; }
adb logcat -c || true
adb logcat -v threadtime > "$OUT/logcat.txt" 2>&1 & LP=$!
log "sdk $(adb shell getprop ro.build.version.sdk | tr -d '\r') build $(adb shell getprop ro.build.fingerprint | tr -d '\r')"
log "phone Play services: $(adb shell dumpsys package com.google.android.gms | grep -m1 versionName | tr -d '\r ')"
log "phone Play Store: $(adb shell dumpsys package com.android.vending | grep -m1 versionName | tr -d '\r ')"
adb install -r -g "$APK" 2>&1 | tee -a "$S"
adb shell am start -W -n "$HOST/com.milad.micloner.MainActivity" >/dev/null 2>&1; sleep 10
log "status: $(call status)"
T0="$(adb shell "date '+%Y-%m-%d %H:%M:%S'" | tr -d '\r')"
log "Google services on in space 1: $(call gms --arg on --extra user:i:1)"
log "space 1 list: $(call list --extra user:i:1)"
sleep 120
EV="$(call events --extra lines:i:800 | awk -v t0="$T0" 'substr($0,1,19) >= t0')"
echo "$EV" > "$OUT/events.txt"
SKIPS="$(echo "$EV" | grep -P '\tgms_optional_skip\t' || true)"
if [ -n "$SKIPS" ]; then
    log "INFO optional GMS skipped:"
    log "$SKIPS"
fi
log "INFO Play services in the space for 2 min: crashes=$(echo "$EV" | grep -P '\tcrash\t' | grep -cP '\tcom.google.android.gms') process deaths=$(echo "$EV" | grep -P '\tprocess_died\t' | grep -cP '\tcom.google.android.gms') optional_skips=$(echo "$EV" | grep -cP '\tgms_optional_skip\t') cross-user refusals=$(grep -c 'asks to run as user -' "$OUT/logcat.txt")"
log "INFO space processes: $(adb shell ps -A -o NAME 2>/dev/null | tr -d '\r' | grep -c "^$HOST:p")"
adb shell dumpsys activity services "$HOST" > "$OUT/services.txt" 2>&1
adb exec-out screencap -p > "$OUT/home.png" || true
kill $LP 2>/dev/null || true
exit 0
