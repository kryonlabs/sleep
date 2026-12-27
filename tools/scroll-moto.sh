#!/bin/sh
# Compare the same four Tonight gestures on a fresh, isolated Moto installation.
set -eu
cd "$(dirname "$0")/.."
exec 9>"$HOME/.cache/harmony/moto.lock"
flock -w 600 9
adb_moto() { "$HOME/Android/Sdk/platform-tools/adb" -s ZE2223BQZT "$@"; }
package=xyz.waozi.sleep.moto.debug
packages=$(adb_moto shell pm list packages "$package")
[ -z "$packages" ] || { echo 'Existing Moto package, refusing to overwrite.' >&2; exit 1; }
apk=build/outputs/apk/${1:-moto}/Sleep-${1:-moto}.apk
case ${1:-moto} in moto|motoSmooth) ;; *) exit 2 ;; esac
exec 8>"$HOME/.cache/harmony/sleep-gradle.lock"
flock -w 600 8
adb_moto install -t "$apk"
trap 'adb_moto uninstall "$package"' EXIT
flock -u 8
adb_moto shell am start -n "$package/xyz.waozi.sleep.MainActivity"
# am start -W may time out before a cold debug build draws on the Moto.
# Require a rendered Activity and foreground focus before resetting the sample.
attempt=0
until adb_moto shell dumpsys gfxinfo "$package" | grep -Eq 'Total frames rendered: [1-9]'; do
    attempt=$((attempt + 1))
    [ "$attempt" -lt 30 ] || { echo 'No rendered Sleep frames' >&2; exit 1; }
    sleep 1
done
sleep 3
adb_moto shell dumpsys window windows | grep 'mCurrentFocus' | grep -F "$package"
adb_moto shell dumpsys gfxinfo "$package" reset >/dev/null
adb_moto shell 'for i in 1 2; do input swipe 340 990 340 250 620; sleep 1; input swipe 340 250 340 990 620; sleep 1; done'
adb_moto shell dumpsys window windows | grep 'mCurrentFocus' | grep -F "$package"
frames=$(adb_moto shell dumpsys gfxinfo "$package")
printf '%s\n' "$frames" | grep -E 'Total frames rendered|Janky frames|percentile|Number Missed Vsync'
printf '%s\n' "$frames" | grep -Eq 'Total frames rendered: [1-9]'
