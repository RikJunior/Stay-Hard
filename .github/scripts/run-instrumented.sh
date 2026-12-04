#!/usr/bin/env bash
# Runs inside the booted emulator (android-emulator-runner). Any failure fails the job.
set -euo pipefail
EXPECTED_API="${1:?usage: run-instrumented.sh <expected-api-level>}"

adb wait-for-device
adb devices
ACTUAL_API="$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
echo "Emulator API level: ${ACTUAL_API} (expected ${EXPECTED_API})"
test "${ACTUAL_API}" = "${EXPECTED_API}"

./gradlew connectedDebugAndroidTest --stacktrace
