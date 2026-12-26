#!/usr/bin/env bash
# Installs the published version, reads and marks something with it, puts the new version over it and makes sure that
# nothing is lost. Runs on the emulator that emulator.sh has started, never on a real phone: it needs `adb root`.
# Usage: update-test.sh <published apk> <new apk> <folder for the reports>
set -euo pipefail

old="${1:?Published APK}"
new="${2:?New APK}"
reports="${3:?Folder for the reports}"
app=io.github.granuch.tomesmith
signer="${APKSIGNER:-$ANDROID_HOME/build-tools/36.0.0/apksigner}"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir -p "$reports"

fail() {
  trap - ERR
  # Not to the usual output: that of [rows] goes into a file.
  echo "::error::$1" >&2
  adb logcat -d > "$reports/update-logcat.txt" || true
  adb exec-out screencap -p > "$reports/update-screen.png" || true
  exit 1
}

# Nothing may end this script without a word.
set -E
trap 'fail "Line $LINENO failed: $BASH_COMMAND"' ERR

[ "$(adb shell getprop ro.debuggable | tr -d '\r')" = 1 ] || { echo "This is no emulator for tests" >&2; exit 1; }

# Android takes an update only with the same signature. The real key is not here, so both get one that is thrown away.
keytool -genkeypair -keystore "$work/key" -storepass throwaway -alias test -keyalg RSA -keysize 2048 -validity 1 -dname CN=Update 2> /dev/null
for version in old new; do
  "$signer" sign --ks "$work/key" --ks-key-alias test --ks-pass pass:throwaway --alignment-preserved true --v4-signing-enabled false \
    --out "$work/$version.apk" "${!version}"
done

# Taps on what has this text, or this name for a screen reader.
tap() {
  local bounds=""
  for _ in $(seq 10); do
    adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null 2>&1 || true
    bounds="$(adb shell cat /data/local/tmp/ui.xml | tr '>' '\n' | grep -F "\"$1\"" | head -1 | sed -nE 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/p')" || true
    [ -n "$bounds" ] && break
    sleep 1
  done
  [ -n "$bounds" ] || fail "There is no \"$1\" on the screen"
  read -r left top right bottom <<< "$bounds"
  adb shell input tap $(((left + right) / 2)) $(((top + bottom) / 2))
}

alive() {
  adb shell pidof "$app" > /dev/null || fail "$1: the app is not running"
  adb logcat -d -s AndroidRuntime:E > "$work/crashes"
  if grep -q "Process: $app," "$work/crashes"; then fail "$1: the app has crashed"; fi
}

# Makes the emulator let the script read the database of the app. The connection breaks off when it changes over, sometimes
# before the answer has come, so only the result counts.
become_root() {
  for _ in $(seq 10); do
    [ "$(adb shell id -u < /dev/null 2> /dev/null | tr -d '\r')" = 0 ] && return
    adb root > /dev/null 2>&1 || true
    sleep 1
    timeout 30 adb wait-for-device || true
  done
  fail "The emulator gives no access to the database"
}

# Every row of every table as one line. [columns] keeps what the published version knows, so that a new column is no difference.
rows() {
  # Only now: an address that root hands over gives the app no permission to read the book.
  become_root
  adb shell am force-stop "$app"
  adb shell "rm -rf /data/local/tmp/db && mkdir /data/local/tmp/db && cp /data/data/$app/databases/library.db* /data/local/tmp/db/"
  local sql
  sql() { adb shell "sqlite3 -batch /data/local/tmp/db/library.db \"$1\"" < /dev/null | tr -d '\r'; }
  if [ "$1" = old ]; then
    sql "SELECT m.name || ' ' || group_concat(p.name) FROM sqlite_master m JOIN pragma_table_info(m.name) p WHERE m.type = 'table' AND m.name NOT LIKE 'sqlite_%' AND m.name NOT IN ('room_master_table', 'android_metadata') GROUP BY m.name" > "$work/columns"
  fi
  while read -r table columns; do
    # The time of the last look at a book is newer after another look.
    columns="$(tr ',' '\n' <<< "$columns" | grep -vx "updatedAt" | paste -sd,)"
    sql "SELECT '$table', $columns FROM $table" || fail "The table $table cannot be read any more"
  done < "$work/columns" | sort
  sql "PRAGMA user_version" > "$work/version.$1"
}

adb uninstall "$app" > /dev/null 2>&1 || true
adb logcat -c

# A made-up book with enough text for some pages.
{
  echo '<?xml version="1.0" encoding="utf-8"?><FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0"><description><title-info><author><first-name>Ann</first-name><last-name>Example</last-name></author><book-title>The Update</book-title><lang>en</lang></title-info></description><body>'
  for chapter in 1 2 3; do
    echo "<section><title><p>Chapter $chapter</p></title>"
    for _ in $(seq 40); do echo '<p>The lamp on the northern pier had been dark for a week, and nobody in the harbour wanted to say aloud what that meant for the boats.</p>'; done
    echo '</section>'
  done
  echo '</body></FictionBook>'
} > "$work/update-test.fb2"

adb install "$work/old.apk"
adb push "$work/update-test.fb2" /sdcard/Download/update-test.fb2
adb shell content call --uri content://media/ --method scan_file --arg /storage/emulated/0/Download/update-test.fb2 > /dev/null
id=""
for _ in $(seq 20); do
  id="$(adb shell "content query --uri content://media/external/file --projection _id --where \"_display_name='update-test.fb2'\"" | sed -nE 's/.*_id=([0-9]+).*/\1/p' | tail -1)"
  [ -n "$id" ] && break
  sleep 1
done
[ -n "$id" ] || fail "Android does not know the test book"
adb shell am start -W -a android.intent.action.VIEW -d "content://media/external/file/$id" -t application/x-fictionbook+xml --grant-read-uri-permission -n "$app/$app.MainActivity"
sleep 8
# A page counts only after three seconds.
for _ in 1 2 3; do adb shell input tap 1000 1300; sleep 4; done
adb shell input swipe 540 1100 540 1100 900
sleep 1
tap Quote
sleep 2
alive "The published version"
adb exec-out screencap -p > "$reports/update-before.png"
adb shell input keyevent KEYCODE_HOME
sleep 3
rows old > "$work/old.txt"
for table in book reading_position reading_session page_visit quote; do
  grep -q "^$table|" "$work/old.txt" || fail "The published version has written nothing into $table, so there is nothing to compare"
done

name_of() { adb shell dumpsys package "$app" | tr -d '\r' | sed -nE 's/.*versionName=(.*)/\1/p' | head -1; }
published="$(name_of)"
adb install -r "$work/new.apk"
adb shell am start -W -n "$app/$app.MainActivity"
sleep 8
alive "The new version"
adb exec-out screencap -p > "$reports/update-after.png"
# What is new is told once. Between two releases both builds have the same version, and then there is nothing to tell.
screen=""
look() {
  for _ in $(seq 10); do
    adb shell rm -f /data/local/tmp/ui.xml
    adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null 2>&1 || true
    screen="$(adb shell cat /data/local/tmp/ui.xml 2> /dev/null)" || true
    if grep -qF "package=\"$app\"" <<< "$screen"; then return; fi
    sleep 1
  done
  fail "The app is not on the screen"
}
if [ "$(name_of)" != "$published" ]; then
  look
  grep -qF "New in version $(name_of)" <<< "$screen" || fail "The new version does not say what is new"
  tap Close
  sleep 2
  adb shell am force-stop "$app"
  adb shell am start -W -n "$app/$app.MainActivity"
  sleep 8
  alive "The second start"
  look
  if grep -qF "New in version" <<< "$screen"; then fail "What is new is told a second time"; fi
  echo "Version $(name_of) has told once what is new since $published"
fi
adb shell input keyevent KEYCODE_HOME
sleep 3
rows new > "$work/new.txt"

lost="$(comm -23 "$work/old.txt" "$work/new.txt")"
if [ -n "$lost" ]; then
  echo "$lost"
  fail "These rows were lost or changed by the update"
fi
echo "Updated from database version $(cat "$work/version.old") to $(cat "$work/version.new"): all $(wc -l < "$work/old.txt") rows are still there"
