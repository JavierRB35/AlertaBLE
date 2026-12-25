#!/usr/bin/env bash
# v1.7.1: proves on a real Android system image that the transition APK installs over an app
# compiled with the old key and keeps its configuration, and that official updates work afterwards.
#
#   test-on-emulator.sh OLD_KEY_APK OFFICIAL_APK TRANSITION_APK NEXT_OFFICIAL_APK
set -euo pipefail
OLD="$1"; OFFICIAL="$2"; TRANSITION="$3"; NEXT="$4"
PKG=com.julian.panicbutton
PREFS="/data/user_de/0/$PKG/shared_prefs/panic_settings_device_v4.xml"
fail() { echo "FAIL $1"; adb logcat -d -t 300 '*:E' || true; exit 1; }
ok() { echo "OK   $1"; }
version() { adb shell dumpsys package "$PKG" | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -1; }
kept() {
  local data; data="$(adb shell cat "$PREFS")"
  grep -q 'Contacto Transicion' <<<"$data" && grep -q 'name="call_rounds_v5" value="4"' <<<"$data" || fail "$1: configuration lost"
  ok "$1: contacts and settings kept"
}

echo "Android $(adb shell getprop ro.build.version.release) (API $(adb shell getprop ro.build.version.sdk))"
adb install "$OLD" >/dev/null
OLD_CODE="$(version)"; ok "old-key app installed (versionCode $OLD_CODE)"

cat > seed.xml <<'X'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="storage_migrated_v4" value="true" />
    <int name="call_rounds_v5" value="4" />
    <string name="contacts">[{&quot;name&quot;:&quot;Contacto Transicion&quot;,&quot;phone&quot;:&quot;600111222&quot;,&quot;enabled&quot;:true}]</string>
</map>
X
adb push seed.xml /data/local/tmp/seed.xml >/dev/null
adb shell chmod 644 /data/local/tmp/seed.xml
adb shell "cat /data/local/tmp/seed.xml | run-as $PKG sh -c 'mkdir -p ${PREFS%/*} && cat > $PREFS'"
adb root >/dev/null; sleep 3; adb wait-for-device
kept "before updating"

# The problem being solved: Android refuses the plain official APK over the old key.
RESULT="$(adb install -r "$OFFICIAL" 2>&1 || true)"
grep -q INSTALL_FAILED_UPDATE_INCOMPATIBLE <<<"$RESULT" || fail "expected a signature conflict, got: $RESULT"
[ "$(version)" = "$OLD_CODE" ] || fail "the refused APK changed the installed app"
ok "plain official APK refused (signature conflict reproduced)"

adb install -r "$TRANSITION" || fail "transition APK refused"
[ "$(version)" -gt "$OLD_CODE" ] || fail "transition APK did not update the app"
kept "after the transition APK"
adb shell dumpsys package "$PKG" | grep -iE 'versionName|signatures=' | head -3

adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity" >/dev/null
sleep 10
adb shell pidof "$PKG" >/dev/null || fail "the app does not stay open"
if adb logcat -d | grep -A3 'FATAL EXCEPTION' | grep -q "$PKG"; then fail "the app crashed"; fi
kept "after opening the app"

adb install -r "$NEXT" || fail "next official update refused"
kept "after the next official update"
ok "installed versionCode $(version)"
