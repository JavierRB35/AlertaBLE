#!/bin/sh
set -eu
ROOT="$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)"
MAN="$ROOT/app/src/main/AndroidManifest.xml"
REC="$ROOT/app/src/main/java/com/julian/panicbutton/service/RecoveryReceiver.kt"
grep -q 'android.intent.action.BOOT_COMPLETED' "$MAN"
grep -q 'android.intent.action.LOCKED_BOOT_COMPLETED' "$MAN"
grep -q 'android.intent.action.USER_UNLOCKED' "$MAN"
grep -q 'BleScanner(context).start(true)' "$REC"
grep -q 'startForegroundService' "$REC"
echo "BOOT RECOVERY CONTRACT OK"
