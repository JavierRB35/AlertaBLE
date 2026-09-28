#!/bin/sh
set -eu
ROOT="$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)"
SCAN="$ROOT/app/src/main/java/com/julian/panicbutton/ble/BleScanner.kt"
RECV="$ROOT/app/src/main/java/com/julian/panicbutton/ble/BleScanReceiver.kt"
SVC="$ROOT/app/src/main/java/com/julian/panicbutton/service/PanicService.kt"
COMP="$ROOT/app/src/main/java/com/julian/panicbutton/companion/AlertaCompanionService.kt"
SETUP="$ROOT/app/src/main/java/com/julian/panicbutton/setup/SetupChecks.kt"

grep -q 'fun startLive' "$SCAN"
grep -q 'ScanCallback()' "$SCAN"
grep -q 'fun repair' "$SCAN"
grep -q 'setDeviceAddress(it).build()' "$SCAN"
grep -q 'CALLBACK_TYPE_ALL_MATCHES' "$SCAN"
grep -q 'redundantReady' "$SCAN"
grep -q '@Synchronized' "$RECV"
grep -q 'vía \$path' "$RECV"
grep -q 'BLE_WATCHDOG_STALE_MS = 60_000L' "$SVC"
grep -q 'BLE_PROACTIVE_REFRESH_MS = 10 \* 60_000L' "$SVC"
grep -q 'scanner.repair(true,reason)' "$SVC"
grep -q 'handleDisappeared' "$COMP"
grep -q 'scanner.start(true, force = true)' "$COMP"
grep -q 'PanicService.wake(this)' "$COMP"
grep -q 'BleScanner.redundantReady' "$SETUP"
# Safety: presence callbacks remain repair-only and cannot become an alarm trigger.
! grep -q 'PanicService.triggerFromBle' "$COMP"
! grep -q 'PanicService.TRIGGER' "$COMP"
# Safety: no permanent monitoring wakelock was added.
! grep -q 'AlertaBLE:monitorizacion' "$SVC"

echo "BLE IDLE RESILIENCE CONTRACT OK"
