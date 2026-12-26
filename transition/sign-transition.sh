#!/usr/bin/env bash
# v1.7.1: re-signs an official APK so it also installs over an app compiled with the old AndroidIDE
# key, keeping its data (APK Signature Scheme v3 key rotation, old key -> official key).
# Android 13+ moves the installed app to the official key; older versions keep the old one.
#
#   sign-transition.sh OFFICIAL_APK OUTPUT_APK
#
# Keys only come from the environment, never from the repository:
#   OLD_STORE, OLD_PASS       AndroidIDE debug.keystore (alias androiddebugkey)
#   NEW_STORE, NEW_PASS       official AlertaBLE key (alias alertable)
#   APKSIGNER                 build-tools 34 apksigner
set -euo pipefail
IN="$1"; OUT="$2"
export OLD_PASS NEW_PASS
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT

OLD=(--ks "$OLD_STORE" --ks-key-alias androiddebugkey --ks-pass env:OLD_PASS --key-pass env:OLD_PASS)
NEW=(--ks "$NEW_STORE" --ks-key-alias alertable --ks-pass env:NEW_PASS --key-pass env:NEW_PASS)

"$APKSIGNER" rotate --out "$WORK/lineage" --old-signer "${OLD[@]}" --new-signer "${NEW[@]}"
"$APKSIGNER" sign --lineage "$WORK/lineage" --out "$OUT" "${OLD[@]}" --next-signer "${NEW[@]}" "$IN"
rm -f "$OUT.idsig"

# The result must carry both certificates: official for Android 13+ (scheme v3.1), old one before.
fingerprint() { keytool -exportcert -keystore "$1" -alias "$2" -storepass:env "$3" 2>/dev/null | sha256sum | cut -d' ' -f1; }
REPORT="$("$APKSIGNER" verify -v --print-certs "$OUT")"
grep -E 'v3\.1 scheme|certificate SHA-256' <<<"$REPORT"
grep -q 'v3\.1 scheme.*: true' <<<"$REPORT" || { echo "Falta la firma para Android 13+"; exit 1; }
for cert in "$(fingerprint "$OLD_STORE" androiddebugkey OLD_PASS)" "$(fingerprint "$NEW_STORE" alertable NEW_PASS)"; do
  grep -q "$cert" <<<"$REPORT" || { echo "La APK no lleva el certificado $cert"; exit 1; }
done
