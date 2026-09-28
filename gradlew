#!/bin/sh
set -eu
ALERTA_PROJECT=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ALERTA_JAVA=java
if [ -n "${JAVA_HOME:-}" ]; then ALERTA_JAVA="$JAVA_HOME/bin/java"; fi
if [ ! -f "$ALERTA_PROJECT/gradle/wrapper/gradle-wrapper.jar" ]; then
    echo "Falta gradle/wrapper/gradle-wrapper.jar. Extrae el ZIP completo." >&2
    exit 1
fi
exec "$ALERTA_JAVA" -Xmx256m -Dorg.gradle.appname=gradlew -classpath "$ALERTA_PROJECT/gradle/wrapper/gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain "$@"
