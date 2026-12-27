#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
exec 9>"$HOME/.cache/harmony/moto.lock"
flock -w 600 9
adb_moto() { "$HOME/Android/Sdk/platform-tools/adb" -s ZE2223BQZT "$@"; }
[ "$(adb_moto get-state)" = device ]
package=xyz.waozi.sleep.moto.debug
if adb_moto shell pm list packages "$package" | grep -q '^package:'; then
    echo 'Sleep Moto test package is already installed. Refusing to overwrite existing data.' >&2
    exit 1
fi
cleanup() {
    adb_moto uninstall "$package.test" || true
    adb_moto uninstall "$package"
}
# Keep both APKs stable while adb streams them to the device.
exec 8>"$HOME/.cache/harmony/sleep-gradle.lock"
flock -w 600 8
adb_moto install -t build/outputs/apk/moto/Sleep-moto.apk
trap cleanup EXIT
adb_moto install -t build/outputs/apk/androidTest/moto/Sleep-moto-androidTest.apk
flock -u 8
result=$(adb_moto shell am instrument -w "$@" "$package.test/androidx.test.runner.AndroidJUnitRunner")
printf '%s\n' "$result"
printf '%s\n' "$result" | grep -Eq '^OK \([1-9][0-9]* tests?\)'
if [ "${SLEEP_PREVIEWS:-}" = 1 ]; then
    mkdir -p build/reports/screens
    for tab in Tonight Alarms "Sleep log" Relax Settings; do
        adb_moto exec-out run-as "$package" cat "files/screen-$tab.png" > "build/reports/screens/$tab.png"
    done
fi
