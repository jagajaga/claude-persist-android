#!/usr/bin/env bash
# Run on a fresh, disposable emulator with the debug APK installed.
set -euo pipefail
export ANDROID_SERIAL="${1:?pass emulator serial}"
[[ $ANDROID_SERIAL == emulator-* ]] || exit 1
pkg=me.jagajaga.persist
adb shell run-as "$pkg" test ! -f shared_prefs/updates.xml || {
    echo 'Expected a fresh install' >&2
    exit 1
}
trap 'adb shell wm size reset; adb shell am force-stop "$pkg"; adb shell run-as "$pkg" rm -f shared_prefs/updates.xml' EXIT
adb shell run-as "$pkg" mkdir -p shared_prefs
echo '<map><string name="shown">99.1.2</string></map>' |
    adb shell -T "run-as $pkg sh -c 'cat > shared_prefs/updates.xml'"
dump() {
    adb shell uiautomator dump /sdcard/alert.xml >/dev/null
    adb exec-out cat /sdcard/alert.xml
}
for width in 900 1440; do
    adb shell wm size "${width}x2100"
    adb shell am start -W -n "$pkg/.MainActivity" -a "$pkg.UPDATE"
    sleep 2
    adb exec-out screencap -p > "update-$width.png"
    xml=$(dump)
    [[ $xml == *'Install 99.1.2'* && $xml == *'Later'* ]]
    adb shell input keyevent BACK
    [[ $(dump) != *'Install 99.1.2'* ]]
done
