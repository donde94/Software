#!/bin/bash
# Installs the APK on a running emulator, adds sample notes and saves screenshot.png.
set -e
APK="$1"
adb install -r "$APK"
adb shell am start -n fi.poiminnat/.MainActivity
sleep 6

tap_text() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  adb pull /sdcard/ui.xml ui.xml >/dev/null
  b=$(grep -o "text=\"$1\"[^>]*bounds=\"\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]\"" ui.xml | head -1 | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]' | tr '[],' '   ')
  read -r x1 y1 x2 y2 <<< "$b"
  adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
  sleep 1
}

add_note() {
  adb shell "input text '$1'"
  sleep 1
  tap_text "Lisää"
  sleep 1
}

add_note "The%sTao%sthat%scan%sbe%stold%sis%snot%sthe%seternal%sTao.%s#taoism"
add_note "All%sthat%swe%sare%sis%sthe%sresult%sof%swhat%swe%shave%sthought.%s#buddhism"
add_note "Game%sidea:%sa%stemple%sthat%schanges%swith%sthe%sseasons.%s#idea"
adb shell input keyevent KEYCODE_BACK
sleep 2
adb exec-out screencap -p > screenshot.png
ls -la screenshot.png
