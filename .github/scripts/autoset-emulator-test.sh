#!/usr/bin/env bash
# Exercises Autoset on an emulator through adb: match modes, find-and-replace values, service commands.
# Rules are written straight into the debug build's files; the last part adds one through the rule dialog.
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

# Service commands are checked by what SetEdit logs, output of the command included.
count() { adb logcat -d -s 'AutoSet:*' | grep -cF "$1"; }
# expect_count TEXT N: waits up to 15 s for TEXT to be logged N times, then checks it stays that way.
expect_count() {
  local n
  for _ in $(seq 1 30); do
    n=$(count "$1")
    [ "$n" -ge "$2" ] && break
    sleep 0.5
  done
  sleep 2
  n=$(count "$1")
  [ "$n" = "$2" ] && { echo "PASS logged $2x: $1"; return 0; }
  echo "FAIL '$1' logged $n times, expected $2"
  FAILED=1
}

adb logcat -c
adb install -r app/build/outputs/apk/debug/*.apk
adb shell pm grant $PKG android.permission.WRITE_SECURE_SETTINGS

for key in autoset_test_mode autoset_test_level autoset_test_flag autoset_test_a autoset_test_b autoset_test_cmdkey; do
  adb shell settings delete global $key >/dev/null
done
put autoset_test_mode normal
put autoset_test_level 80
put autoset_test_flag 0
put autoset_test_pkg com.garena.game.mho_13098_60
put autoset_test_app com.example.app_30
put autoset_test_interval com.example.fps_60
put autoset_test_nomatch plain
put autoset_test_cmd 0

# 1598968902 is INTERFACE_TRANSACTION: every service answers it with its own name and does nothing else.
CMD="call activity 1598968902"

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
             {"table":"global","name":"autoset_test_nomatch","value":"_120","mode":"replace","find":"_\\d+$"}]},
 {"id":"command","enabled":true,"trigger":"setting","package":"","table":"global","name":"autoset_test_cmd",
  "value":"1","interval":15,
  "changes":[{"table":"service","name":"","value":"call activity 1598968902","mode":"fixed","find":""},
             {"table":"service","name":"","value":"call autoset_no_such_service 1","mode":"fixed","find":""},
             {"table":"global","name":"autoset_test_cmdkey","value":"on","mode":"fixed","find":""}]},
 {"id":"command-interval","enabled":true,"trigger":"interval","package":"","table":"system","name":"",
  "value":"","interval":1,
  "changes":[{"table":"service","name":"","value":"check power","mode":"fixed","find":""}]}
]
JSON
adb push /tmp/auto_rules.json /data/local/tmp/auto_rules.json
adb shell "run-as $PKG mkdir -p files && cat /data/local/tmp/auto_rules.json | run-as $PKG sh -c 'cat > files/auto_rules.json'"
adb shell run-as $PKG cat files/auto_rules.json | head -c 200; echo

echo "--- Interval rule (runs when the app starts)"
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null
expect autoset_test_interval com.example.fps_120
expect autoset_test_nomatch plain
expect_count "Service command ok: check power" 1
expect_count "Service power: found" 1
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

echo "--- Service command runs once while the condition holds"
put autoset_test_cmd 1
expect autoset_test_cmdkey on
# More changes make the rules run again; the command must not.
for i in 1 2 3; do put autoset_test_level 7$i; sleep 1; done
expect_count "Service command ok: $CMD" 1
expect_count "Service command failed (exit" 1
adb logcat -d -s 'AutoSet:*' | grep -A8 -F "Service command"
put autoset_test_cmd 0
expect autoset_test_cmdkey null
expect_count "Service command ok: $CMD" 1
put autoset_test_cmd 1
expect_count "Service command ok: $CMD" 2
put autoset_test_cmd 0

echo "--- Service command on an interval rule runs again after a minute"
for _ in $(seq 1 100); do
  [ "$(count 'Service command ok: check power')" -ge 2 ] && break
  sleep 1
done
n=$(count 'Service command ok: check power')
[ "$n" -ge 2 ] && echo "PASS interval command ran $n times" || { echo "FAIL interval command ran $n times"; FAILED=1; }

echo "--- Rule dialog: add a service command by hand"
# node ATTRIBUTE TEXT: centre of the first node on screen whose attribute is TEXT (retries for 15 s).
node() {
  local at
  for _ in $(seq 1 6); do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
    at=$(python3 - "$1" "$2" <<'PY'
import re, sys, xml.etree.ElementTree as ET
for n in ET.parse('/tmp/ui.xml').iter('node'):
    if n.get(sys.argv[1]) == sys.argv[2]:
        a, b, c, d = map(int, re.findall(r'\d+', n.get('bounds')))
        print((a + c) // 2, (b + d) // 2)
        break
PY
)
    [ -n "$at" ] && { echo "$at"; return 0; }
    sleep 1
  done
  return 1
}
tap() {
  local at
  if at=$(node "$1" "$2"); then
    adb shell input tap $at
    sleep 1
  else
    echo "FAIL not on screen: $1=$2"
    grep -o -E ' (text|resource-id)="[^"]+"' /tmp/ui.xml | tr '\n' ' '; echo
    FAILED=1
  fi
}
# No on-screen keyboard over the dialog; "input text" does not need one.
for ime in $(adb shell ime list -s | tr -d '\r'); do adb shell ime disable "$ime" >/dev/null; done
# Tall enough to show the whole dialog without scrolling. Android allows at most twice the real 320x640.
adb shell wm size 640x1280
adb shell wm density 200
sleep 3
adb shell am force-stop $PKG
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 3
node text Close >/dev/null && tap text Close
tap resource-id $PKG:id/spinner
tap text Autoset
adb shell screencap -p /sdcard/autoset-list.png
tap text "New Item"
tap resource-id $PKG:id/package_name
adb shell input text com.android.settings
tap resource-id $PKG:id/row_table
tap text "Service command"
tap resource-id $PKG:id/row_value
# /tmp/ui.xml now holds the screen the command field was found on.
grep -q -E 'id/row_(name|mode|find)"' /tmp/ui.xml && { echo "FAIL other fields are still shown"; FAILED=1; } || echo "PASS only the command field is shown"
grep -o 'text="Arguments[^"]*"' /tmp/ui.xml
adb shell input text "check%sbattery"
adb shell screencap -p /sdcard/autoset-dialog.png
tap text Save
rules=$(adb shell run-as $PKG cat files/auto_rules.json)
case "$rules" in
  *'"service"'*'check battery'*) echo "PASS the dialog saved the command" ;;
  *) echo "FAIL command not in the saved rules: $rules"; FAILED=1 ;;
esac
# Force-stop switched the service off, so turn it on again. UI dumps are over: they suspend the service.
adb shell input keyevent KEYCODE_HOME
adb shell settings delete secure enabled_accessibility_services >/dev/null
sleep 2
adb shell settings put secure enabled_accessibility_services $SERVICE
adb shell settings put secure accessibility_enabled 1
sleep 3
adb shell am start -W -a android.settings.SETTINGS >/dev/null
expect_count "Service command ok: check battery" 1

echo "--- Autoset log"
adb logcat -d -s AutoSet:* AutoStore:* | tail -80
for shot in launch list dialog; do adb pull /sdcard/autoset-$shot.png . >/dev/null 2>&1 || true; done
exit $FAILED
