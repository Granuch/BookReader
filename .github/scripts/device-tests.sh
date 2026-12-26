#!/usr/bin/env bash
# Runs all device tests on the emulator that emulator.sh has started.
# Usage: device-tests.sh <folder with app.apk and test.apk> <folder for the reports>
set -euo pipefail

apks="${1:?Folder with the APKs}"
reports="${2:?Folder for the reports}"
package=io.github.granuch.tomesmith.debug
mkdir -p "$reports"

for apk in app test; do
  adb install -t "$apks/$apk.apk"
done

adb logcat -G 16M
adb logcat -c
# The tests end by themselves. The limit is for an emulator that hangs.
timeout 25m adb shell am instrument -w "$package.test/androidx.test.runner.AndroidJUnitRunner" | tr -d '\r' | tee "$reports/tests.txt" || true
adb logcat -d > "$reports/logcat.txt" || true

# `am instrument` reports success even when tests fail or the app crashes, so its words are what counts.
expected="$(grep -rhoE '^\s*@Test\b' app/src/androidTest/java | wc -l)"
if ! grep -qx "OK ($expected tests)" "$reports/tests.txt"; then
  # Why the app has crashed, if it has: the tests themselves only say that it did.
  grep -E ' (E AndroidRuntime|F libc|F DEBUG) *:' "$reports/logcat.txt" | head -150 || true
  if grep -q "Process crashed" "$reports/tests.txt"; then
    # Android can also end an app without a crash. Then the last words of the system tell who did it.
    grep -E "$package|ActivityManager|chromium|WebView|lowmemorykiller" "$reports/logcat.txt" | tail -120 || true
  fi
  echo "::error::Not all of the $expected device tests passed"
  exit 1
fi
echo "All $expected device tests passed"

# One test lets the app replace itself, as an update does. Android ends the app for that, so it runs alone, and what counts is
# whether Android has a newer installation afterwards that came from the app itself.
installation() { adb shell dumpsys package "$package" | tr -d '\r' | grep -E 'lastUpdateTime=|installerPackageName='; }
before="$(installation)"
timeout 5m adb shell am instrument -w -e replace true -e class io.github.granuch.tomesmith.update.InstallerTest#theAppReplacesItself \
  "$package.test/androidx.test.runner.AndroidJUnitRunner" | tr -d '\r' | tee "$reports/replace.txt" || true
for _ in $(seq 30); do
  after="$(installation)"
  [ "$(grep lastUpdateTime <<< "$after")" != "$(grep lastUpdateTime <<< "$before")" ] && break
  sleep 1
done
adb logcat -d > "$reports/logcat.txt" || true
if [ "$(grep lastUpdateTime <<< "$after")" = "$(grep lastUpdateTime <<< "$before")" ] || ! grep -q "installerPackageName=$package\$" <<< "$after"; then
  grep -E "PackageInstaller|PackageManager|AppUpdater|Installer" "$reports/logcat.txt" | tail -60 || true
  echo "$before"; echo "$after"
  echo "::error::The app did not replace itself"
  exit 1
fi
echo "The app has replaced itself"
