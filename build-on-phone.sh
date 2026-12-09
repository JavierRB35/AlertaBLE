#!/bin/sh
set -e

APP_NAME="AlertaBLE_v1.2.0"
EXPECTED_VERSION="1.2.0"
EXPECTED_CODE="120"

cd "$(dirname "$0")"

export JAVA_OPTS="-Xmx768m -XX:MaxMetaspaceSize=256m -Dfile.encoding=UTF-8"
AAPT2="$HOME/.androidide/aapt2"

[ -x "$AAPT2" ] || { echo "ERROR: AAPT2 de AndroidIDE no encontrado en $AAPT2"; exit 1; }

# Evita reutilizar un APK o BuildConfig de una compilación anterior.
rm -rf app/build

sh ./gradlew assembleDebug \
  --no-daemon \
  --max-workers=1 \
  --console=plain \
  -Pandroid.aapt2FromMavenOverride="$HOME/.androidide/aapt2"

APK="app/build/outputs/apk/debug/app-debug.apk"
[ -f "$APK" ] || { echo "ERROR: APK no encontrado"; exit 1; }

BADGING="$("$AAPT2" dump badging "$APK" 2>/dev/null | head -n 1)"
echo "$BADGING" | grep -F "versionCode='$EXPECTED_CODE'" >/dev/null || {
  echo "ERROR: el APK generado no tiene versionCode $EXPECTED_CODE"
  echo "$BADGING"
  exit 1
}
echo "$BADGING" | grep -F "versionName='$EXPECTED_VERSION'" >/dev/null || {
  echo "ERROR: el APK generado no tiene versionName $EXPECTED_VERSION"
  echo "$BADGING"
  exit 1
}

DEST="/storage/emulated/0/Download/${APP_NAME}.apk"
cp "$APK" "$DEST"

echo "BUILD SUCCESSFUL"
echo "APK VERIFICADO: versionCode=$EXPECTED_CODE · versionName=$EXPECTED_VERSION"
echo "$DEST"
