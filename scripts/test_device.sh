#!/usr/bin/env bash
# Exercise the same debug APKs produced by the build job, without production credentials.
set -euo pipefail
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH"
export ANDROID_USER_HOME="$HOME/.android"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
image='system-images;android-35;google_apis;x86_64'
sdkmanager 'emulator' 'platform-tools' "$image"
echo no | avdmanager create avd -n hub_test -k "$image" -f --path "$ANDROID_AVD_HOME/hub_test.avd"
if [[ ! -s "$ANDROID_AVD_HOME/hub_test.ini" ]]; then
  test -s "$ANDROID_AVD_HOME/hub_test.avd/config.ini"
  printf 'avd.ini.encoding=UTF-8\npath=%s\ntarget=android-35\n' "$ANDROID_AVD_HOME/hub_test.avd" >"$ANDROID_AVD_HOME/hub_test.ini"
fi
emulator -list-avds | grep -Fx hub_test
sudo setfacl -m "u:$(id -un):rw" /dev/kvm
emulator -avd hub_test -no-snapshot -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -accel on >"$RUNNER_TEMP/hub-emulator.log" 2>&1 &
pid=$!
trap 'adb emu kill >/dev/null 2>&1 || kill "$pid" 2>/dev/null || true' EXIT
for _ in {1..100}; do
  if ! kill -0 "$pid" 2>/dev/null; then
    tail -80 "$RUNNER_TEMP/hub-emulator.log"
    exit 1
  fi
  if [[ $(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; then
    adb install -r app/build/outputs/apk/debug/app-debug.apk
    adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
    adb shell am instrument -w com.kidozh.discuzhub.debug.test/androidx.test.runner.AndroidJUnitRunner | tee "$RUNNER_TEMP/hub-tests.log"
    grep -qE '^OK \([1-9][0-9]* tests?\)' "$RUNNER_TEMP/hub-tests.log"
    exit 0
  fi
  sleep 3
done
tail -80 "$RUNNER_TEMP/hub-emulator.log"
exit 1
