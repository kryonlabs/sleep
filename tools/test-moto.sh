#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
exec 9>"$HOME/.cache/harmony/moto.lock"
flock -w 600 9
adb_moto() { "$HOME/Android/Sdk/platform-tools/adb" -s ZE2223BQZT "$@"; }
[ "$(adb_moto get-state)" = device ]
package=xyz.waozi.sleep.debug
if adb_moto shell pm list packages "$package" | grep -q '^package:'; then
    echo 'Sleep debug is already installed. Refusing to overwrite existing data.' >&2
    exit 1
fi
cleanup() {
    adb_moto uninstall "$package.test" || true
    adb_moto uninstall "$package"
}
adb_moto install -t build/outputs/apk/debug/Sleep-debug.apk
trap cleanup EXIT
adb_moto install -t build/outputs/apk/androidTest/debug/Sleep-debug-androidTest.apk
result=$(adb_moto shell am instrument -w "$@" "$package.test/androidx.test.runner.AndroidJUnitRunner")
printf '%s\n' "$result"
printf '%s\n' "$result" | grep -Eq '^OK \([1-9][0-9]* tests?\)'
