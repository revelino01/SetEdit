#!/usr/bin/env bash
# Exercises Autoset's match modes and find-and-replace values on an emulator, through adb only.
# Rules are written straight into the debug build's files, so no UI is driven.
set -u
PKG=io.github.muntashirakon.setedit.debug
SERVICE=$PKG/io.github.muntashirakon.setedit.autoset.AutoSetService
FAILED=0

put() { adb shell settings put global "$1" "$2"; }
get() { adb shell settings get global "$1" | tr -d '\r'; }
# expect KEY VALUE: waits up to 15 s for global/KEY to read VALUE ("null" = absent).
expect() {
  local value
  for _ in $(seq 1 30); do
    value=$(get "$1")
    [ "$value" = "$2" ] && { echo "PASS $1 = $2"; return 0; }
    sleep 0.5
  done
  echo "FAIL $1: expected '$2', got '$value'"
  FAILED=1
}

adb install -r app/build/outputs/apk/debug/*.apk
adb shell pm grant $PKG android.permission.WRITE_SECURE_SETTINGS

for key in autoset_test_mode autoset_test_level autoset_test_flag autoset_test_a autoset_test_b; do
  adb shell settings delete global $key >/dev/null
done
put autoset_test_mode normal
put autoset_test_level 80
put autoset_test_flag 0
put autoset_test_pkg com.garena.game.mho_13098_60
put autoset_test_app com.example.app_30
put autoset_test_interval com.example.fps_60
put autoset_test_nomatch plain

cat > /tmp/auto_rules.json <<'JSON'
[
 {"id":"regex","enabled":true,"trigger":"setting","package":"","table":"global","name":"autoset_test_mode",
  "value":"^game_","match":"regex","compare":"==","interval":15,
  "changes":[{"table":"global","name":"autoset_test_a","value":"on","mode":"fixed","find":""}]},
 {"id":"number","enabled":true,"trigger":"setting","package":"","table":"global","name":"autoset_test_level",
  "value":"50","match":"number","compare":"<","interval":15,
  "changes":[{"table":"global","name":"autoset_test_b","value":"low","mode":"fixed","find":""}]},
 {"id":"equals-replace","enabled":true,"trigger":"setting","package":"","table":"global","name":"autoset_test_flag",
  "value":"1","interval":15,
  "changes":[{"table":"global","name":"autoset_test_pkg","value":"_120","mode":"replace","find":"_\\d+$"}]},
 {"id":"app-replace","enabled":true,"trigger":"app","package":"com.android.settings","table":"system","name":"",
  "value":"","interval":15,
  "changes":[{"table":"global","name":"autoset_test_app","value":"_90","mode":"replace","find":"_\\d+$"}]},
 {"id":"interval-replace","enabled":true,"trigger":"interval","package":"","table":"system","name":"",
  "value":"","interval":1,
  "changes":[{"table":"global","name":"autoset_test_interval","value":"_120","mode":"replace","find":"_\\d+$"},
             {"table":"global","name":"autoset_test_nomatch","value":"_120","mode":"replace","find":"_\\d+$"}]}
]
JSON
adb push /tmp/auto_rules.json /data/local/tmp/auto_rules.json
adb shell "run-as $PKG mkdir -p files && cat /data/local/tmp/auto_rules.json | run-as $PKG sh -c 'cat > files/auto_rules.json'"
adb shell run-as $PKG cat files/auto_rules.json | head -c 200; echo

echo "--- Interval rule (runs when the app starts)"
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null
expect autoset_test_interval com.example.fps_120
expect autoset_test_nomatch plain
adb shell screencap -p /sdcard/autoset-launch.png

echo "--- Accessibility service on"
adb shell settings put secure enabled_accessibility_services $SERVICE
adb shell settings put secure accessibility_enabled 1
sleep 3
expect autoset_test_a null
expect autoset_test_b null
expect autoset_test_pkg com.garena.game.mho_13098_60

echo "--- Regex condition"
put autoset_test_mode game_high
expect autoset_test_a on
put autoset_test_mode normal_game
expect autoset_test_a null

echo "--- Number condition"
put autoset_test_level 30
expect autoset_test_b low
put autoset_test_level abc
expect autoset_test_b null
put autoset_test_level 49.5
expect autoset_test_b low
put autoset_test_level 50
expect autoset_test_b null

echo "--- Equals condition with a replace value"
put autoset_test_flag 1
expect autoset_test_pkg com.garena.game.mho_13098_120
put autoset_test_flag 0
expect autoset_test_pkg com.garena.game.mho_13098_60

echo "--- App rule with a replace value"
adb shell am start -W -a android.settings.SETTINGS >/dev/null
expect autoset_test_app com.example.app_90
adb shell input keyevent KEYCODE_HOME
expect autoset_test_app com.example.app_30

echo "--- Replace with no match leaves the key alone"
put autoset_test_flag 0
put autoset_test_pkg other.value
put autoset_test_flag 1
sleep 2
expect autoset_test_pkg other.value
put autoset_test_flag 0

echo "--- Autoset log"
adb logcat -d -s AutoSet:* AutoStore:* | tail -40
adb pull /sdcard/autoset-launch.png . >/dev/null 2>&1 || true
exit $FAILED
