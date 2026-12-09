#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
ALERTA_GRADLE_LIB="${1:?Carpeta de Gradle 8.9}/lib"
ALERTA_ANDROID_JAR="${2:?Ruta a android-all-15-robolectric-12650502.jar}"
ALERTA_TEST_OUT=$(mktemp -d)
trap 'rm -rf "$ALERTA_TEST_OUT"' EXIT
ALERTA_KOTLIN_STDLIB=$(find "$ALERTA_GRADLE_LIB" -maxdepth 1 -name 'kotlin-stdlib-*.jar' | head -n 1)
ALERTA_JUNIT=$(find "$ALERTA_GRADLE_LIB" -maxdepth 1 -name 'junit-4*.jar' | head -n 1)
ALERTA_HAMCREST=$(find "$ALERTA_GRADLE_LIB" -maxdepth 1 -name 'hamcrest-core-*.jar' | head -n 1)
[ -n "$ALERTA_KOTLIN_STDLIB" ] && [ -n "$ALERTA_JUNIT" ] && [ -n "$ALERTA_HAMCREST" ] || { echo "Faltan librerías de prueba en Gradle 8.9" >&2; exit 1; }
ALERTA_TEST_CP="$ALERTA_ANDROID_JAR:$ALERTA_KOTLIN_STDLIB:$ALERTA_JUNIT:$ALERTA_HAMCREST"
java -cp "$ALERTA_GRADLE_LIB/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 \
    -classpath "$ALERTA_TEST_CP" -d "$ALERTA_TEST_OUT" \
    app/src/main/java/com/julian/panicbutton/alert/AlertPolicy.kt \
    app/src/main/java/com/julian/panicbutton/alert/AlertStore.kt \
    app/src/main/java/com/julian/panicbutton/alert/AcknowledgementPolicy.kt \
    app/src/main/java/com/julian/panicbutton/data/RuntimeStorage.kt \
    app/src/main/java/com/julian/panicbutton/location/LocationPolicy.kt \
    app/src/main/java/com/julian/panicbutton/sms/AlertMessage.kt \
    app/src/main/java/com/julian/panicbutton/alert/SmsJob.kt \
    app/src/main/java/com/julian/panicbutton/model/PanicContact.kt \
    validation/JournalContractTest.kt
java -cp "$ALERTA_TEST_OUT:$ALERTA_TEST_CP" org.junit.runner.JUnitCore com.julian.panicbutton.validation.JournalContractTest
