#!/usr/bin/env bash
# Starts an emulator without a window on a runner of GitHub and waits until apps can be installed.
# It goes on running for the next steps of the job, which find `adb` in their PATH.
# Usage: emulator.sh <API level> <folder for its log>
set -euo pipefail

api="${1:?API level}"
logs="${2:?Folder for the log}"
image="system-images;android-$api;google_apis;x86_64"
tools="$ANDROID_HOME/cmdline-tools/latest/bin"
# Where it is otherwise differs between runners, and so do the opinions of the two programs about it.
export ANDROID_AVD_HOME="$HOME/avd"
mkdir -p "$logs" "$ANDROID_AVD_HOME" "$HOME/.android"
export PATH="$ANDROID_HOME/platform-tools:$PATH"
echo "$ANDROID_HOME/platform-tools" >> "${GITHUB_PATH:-/dev/null}"

# Without this the runner may not use the virtualization of its processor, and Android would take hours.
echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm4all.rules > /dev/null
sudo udevadm control --reload-rules
sudo udevadm trigger --name-match=kvm

"$tools/sdkmanager" --install emulator platform-tools "$image" > /dev/null
echo no | "$tools/avdmanager" create avd --force --name tests --package "$image" --device pixel_6 > /dev/null
# The screen and the memory of the emulator that the tests were written on.
cat >> "$ANDROID_AVD_HOME/tests.avd/config.ini" <<'CONFIG'
hw.lcd.width=1080
hw.lcd.height=2400
hw.lcd.density=420
hw.ramSize=4096
hw.cpu.ncore=4
CONFIG

"$ANDROID_HOME/emulator/emulator" -accel-check
# Makes the key that the emulator has to know from its start.
adb start-server
nohup "$ANDROID_HOME/emulator/emulator" -avd tests -no-window -gpu swiftshader_indirect -no-snapshot -no-audio -no-boot-anim -no-metrics \
  -camera-back none -camera-front none > "$logs/emulator.txt" 2>&1 &

timeout 5m adb wait-for-device
# "Completed" comes before the launcher is there, and only then can anything be installed.
timeout 8m bash -c '
  until [ "$(adb shell getprop sys.boot_completed | tr -d "\r")" = 1 ]; do sleep 2; done
  until adb shell dumpsys window | grep mCurrentFocus | grep -v FallbackHome | grep -q u0; do sleep 2; done'
# On a new emulator Google Play services renew themselves some minutes after the start, and Android then ends every app
# that has asked them for a font, in the middle of a test. Tomesmith does not need them, nor the maps, which restart all the time.
for package in com.google.android.gms com.google.android.apps.maps; do
  adb shell pm disable-user --user 0 "$package"
done
adb shell settings put global hide_error_dialogs 1
adb shell svc power stayon true
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
# A first look at the reader would otherwise be covered by an explanation of Android.
adb shell settings put secure immersive_mode_confirmations confirmed
echo "Android $(adb shell getprop ro.build.version.release | tr -d '\r'), $(adb shell dumpsys package com.google.android.webview | grep -m1 versionName | tr -d ' \r')"
