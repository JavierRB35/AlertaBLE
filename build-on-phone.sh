#!/bin/sh
set -e

APP_NAME="AlertaBLE_v1.5.0"
EXPECTED_VERSION="1.5.0"
EXPECTED_CODE="150"

# v1.3.0 · Firma. Android solo instala la actualización ENCIMA de la app (conservando contactos,
# botones y ajustes) si el certificado es el mismo que el de la versión instalada. Nunca
# desinstales para "arreglar" un conflicto de firma: allowBackup=false borra toda la configuración.
# Escribe aquí la huella SHA-256 del certificado de la app instalada. Puedes obtenerla con:
#   keytool -list -v -keystore ~/.android/debug.keystore -storepass android
# (línea "SHA256:"; se admiten mayúsculas/minúsculas y los dos puntos). Vacía = solo se muestra.
EXPECTED_CERT_SHA256=""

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

# Firma del APK generado frente a la huella esperada.
APKSIGNER=""
for candidate in "${ANDROID_HOME:-}/build-tools/34.0.4/apksigner" "${ANDROID_SDK_ROOT:-}/build-tools/34.0.4/apksigner" "$HOME/android-sdk/build-tools/34.0.4/apksigner"; do
  [ -x "$candidate" ] && APKSIGNER="$candidate" && break
done
if [ -z "$APKSIGNER" ]; then
  APKSIGNER="$(ls -1 "${ANDROID_HOME:-$HOME/android-sdk}"/build-tools/*/apksigner 2>/dev/null | tail -n 1 || true)"
fi
CERT=""
if [ -n "$APKSIGNER" ]; then
  CERT="$("$APKSIGNER" verify --print-certs "$APK" 2>/dev/null | grep -i 'certificate SHA-256 digest' | head -n 1 | sed 's/.*digest: *//' | tr -d ' :' | tr 'A-F' 'a-f' || true)"
fi
EXPECTED_NORM="$(printf '%s' "$EXPECTED_CERT_SHA256" | sed 's/^SHA256: *//' | tr -d ' :' | tr 'A-F' 'a-f')"
if [ -n "$EXPECTED_NORM" ]; then
  [ -n "$CERT" ] || { echo "ERROR: no se pudo leer la firma del APK (apksigner no encontrado: $APKSIGNER)"; exit 1; }
  [ "$CERT" = "$EXPECTED_NORM" ] || {
    echo "ERROR: el APK está firmado con OTRA clave y no se podrá instalar encima de la versión actual."
    echo "Esperada: $EXPECTED_NORM"
    echo "Obtenida: $CERT"
    echo "Compila en el AndroidIDE que firmó la versión instalada. NO desinstales la app."
    exit 1
  }
  echo "FIRMA VERIFICADA: coincide con la huella esperada"
else
  echo "AVISO: EXPECTED_CERT_SHA256 está vacío; la firma no se ha comparado."
  echo "Huella SHA-256 de este APK: ${CERT:-no disponible (apksigner no encontrado)}"
  echo "Compruébala con keytool y escríbela en build-on-phone.sh para que las próximas compilaciones la exijan."
fi

DEST="/storage/emulated/0/Download/${APP_NAME}.apk"
cp "$APK" "$DEST"

echo "BUILD SUCCESSFUL"
echo "APK VERIFICADO: versionCode=$EXPECTED_CODE · versionName=$EXPECTED_VERSION"
echo "$DEST"
