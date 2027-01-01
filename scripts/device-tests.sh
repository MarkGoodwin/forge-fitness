#!/bin/bash
# Runs the instrumented tests on the emulator. Installs over the debug app, so placed widgets stay.
# The tests erase the DEBUG app's data. The release app is separate and is not touched.
#   device-tests.sh [Class#method]
cd "$(dirname "$0")/.." || exit 1
ADB="$HOME/Library/Android/sdk/platform-tools/adb -s ${FORGE_DEVICE:-emulator-5554}"
scripts/check.sh :app:assembleDebug :app:assembleDebugAndroidTest | grep -v '^w:'
$ADB install -r app/build/outputs/apk/debug/app-debug.apk | tail -1
$ADB install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk | tail -1
$ADB shell am instrument -w ${1:+-e class dev.forge.fitness.$1} dev.forge.fitness.debug.test/androidx.test.runner.AndroidJUnitRunner | grep -vE '^\s+at (java|android|androidx|kotlin|org)' | head -80
