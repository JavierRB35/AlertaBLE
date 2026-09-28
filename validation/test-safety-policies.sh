#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
OUT="${TMPDIR:-/tmp}/alertable-safety-$$"
rm -rf "$OUT"; mkdir -p "$OUT"
trap 'rm -rf "$OUT"' EXIT
kotlinc -jvm-target 17 \
  app/src/main/java/com/julian/panicbutton/alert/AlertPolicy.kt \
  app/src/main/java/com/julian/panicbutton/alert/SmsJob.kt \
  app/src/main/java/com/julian/panicbutton/sms/SmsProgress.kt \
  app/src/main/java/com/julian/panicbutton/ble/PanicGesture.kt \
  app/src/main/java/com/julian/panicbutton/ble/BthomeParser.kt \
  app/src/main/java/com/julian/panicbutton/ble/ButtonHealthPolicy.kt \
  app/src/main/java/com/julian/panicbutton/location/LocationPolicy.kt \
  validation/SafetyPolicySmoke.kt \
  -d "$OUT/safety.jar"
kotlin -classpath "$OUT/safety.jar" com.julian.panicbutton.validation.SafetyPolicySmokeKt
