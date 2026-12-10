#!/usr/bin/env bash
# Builds the debug APK and runs lint (warnings are errors) and the unit tests. Run inside the
# NAS buildbox (or anywhere with ANDROID_HOME and a JDK 17+). Defaults match the NAS toolchain
# under /mnt/tertiary_cache/t3/android.
# Usage: scripts/build.sh [gradle tasks...]
set -euo pipefail
tools=/mnt/tertiary_cache/t3/android
export ANDROID_HOME=${ANDROID_HOME:-$tools/sdk}
export JAVA_HOME=${JAVA_HOME:-$tools/jdk}
export GRADLE_USER_HOME=${GRADLE_USER_HOME:-$tools/gradle-home}
cd "$(dirname "$0")/.."
if (($# == 0)); then set -- assembleDebug lintDebug testDebugUnitTest; fi
./gradlew --no-daemon "$@"
