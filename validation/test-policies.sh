#!/bin/sh
set -e
cd "$(dirname "$0")/.."
export JAVA_OPTS="-Xmx768m -XX:MaxMetaspaceSize=256m -Dfile.encoding=UTF-8"
sh ./gradlew :app:testDebugUnitTest \
  --no-daemon \
  --max-workers=1 \
  --console=plain \
  -Pandroid.aapt2FromMavenOverride="$HOME/.androidide/aapt2"
