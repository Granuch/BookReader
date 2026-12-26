#!/usr/bin/env bash
set -uo pipefail
p=io.github.granuch.tomesmith.debug; mkdir -p reports
for a in app test; do adb install -t "apks/$a.apk"; done
for i in $(seq 15); do adb logcat -c
  timeout 5m adb shell am instrument -w -e class io.github.granuch.tomesmith.update.InstallerTest "$p.test/androidx.test.runner.AndroidJUnitRunner" | tr -d '\r' > out.txt
  grep -E "^OK|^Tests run|^[0-9]+\) " -A2 out.txt; done
