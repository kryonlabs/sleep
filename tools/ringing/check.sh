#!/bin/sh
# Compare the fresh assembleMoto and tools/build-ziran.sh outputs on the Moto.
#   check.sh [moto.debug|ziran]...
# The long run needs a reserved eight-hour Moto window. Build its package with
# ZIRAN_ANDROID_PACKAGE=xyz.waozi.sleep.overnight ZIRAN_ANDROID_APK="$PWD/build/sleep-overnight.apk" sh tools/build-ziran.sh build
#   check.sh --rehearse   the same steps in three minutes
#   check.sh --overnight  eight elapsed hours
#   check.sh --collect    wait for a long run already on the phone, then remove it
# A long run goes on without adb and keeps its evidence on the phone. Exit 0 is a
# pass, 1 a failure, and 3 a lost connection with no verdict.
set -eu
mode=compare
case ${1:-} in
    --overnight|--rehearse|--collect) mode=${1#--}; set -- overnight ;;
esac
cd "$(dirname "$0")/../.."
root=$PWD
if [ "$#" -eq 0 ]; then set -- moto.debug ziran; fi
for variant do
    case $variant in moto.debug|ziran) ;; overnight) [ "$mode" != compare ] || exit 2 ;; *) exit 2 ;; esac
done
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}
tools=$sdk/build-tools/36.0.0
jar=$sdk/platforms/android-36/android.jar
work=$(mktemp -d)
probe=xyz.waozi.sleep.ringingtest
export ANDROID_SERIAL=ZE2223BQZT
installed=
driver=
failed=0
# Every call has a time limit, and an adb server started here must not keep the lock.
phone() {
    limit=$1
    shift
    timeout "$limit" adb "$@" 9>&-
}
connected() { [ "$(phone 10 get-state 2>/dev/null)" = device ]; }
remove() {
    tries=0
    until phone 60 uninstall "$1"; do
        if listed=$(phone 30 shell pm list packages 2>/dev/null) && [ -n "$listed" ] &&
            ! printf '%s\n' "$listed" | grep -Fxq "package:$1"; then return 0; fi
        tries=$((tries + 1))
        if [ "$tries" -ge 60 ]; then
            echo "Could not remove $1 from the Moto" >&2
            return 1
        fi
        sleep 10
    done
}
cleanup() {
    if [ -n "$driver" ]; then remove "$driver" || failed=1; fi
    if [ -n "$installed" ]; then remove "$installed" || failed=1; fi
    installed=
    driver=
}
finish() {
    code=$?
    if [ -n "$installed$driver" ]; then
        connected || echo "LOST CONNECTION to the Moto before the test ran" >&2
        cleanup
    fi
    rm -rf "$work"
    exit "$code"
}
trap finish EXIT
apk_path() {
    case $1 in
        moto.debug) echo "$root/build/outputs/apk/moto/Sleep-moto.apk" ;;
        overnight) echo "$root/build/sleep-overnight.apk" ;;
        ziran) echo "$root/build/sleep-ziran.apk" ;;
    esac
}
# Follow a long run through any number of disconnections. The state is read before
# the log, so a test that has ended without a verdict really has none.
collect() {
    began=$(date +%s)
    seen=0
    lost=0
    while :; do
        snapshot=$(phone 60 shell "dumpsys activity processes | grep -q 'ActiveInstrumentation{.*$probe/' && echo active || echo ended
run-as $installed cat files/probe.log 2>/dev/null
echo reached" 2>/dev/null | tr -d '\r') || :
        now=$(date +%s)
        if [ "${snapshot##*
}" = reached ]; then
            if [ "$lost" -gt 0 ]; then
                echo "RECONNECTED $(date -u +%FT%TZ) after $((now - lost)) s"
                lost=0
            fi
            state=${snapshot%%
*}
            printf '%s\n' "$snapshot" | sed '1d;$d' > "$work/log"
            tail -n "+$((seen + 1))" "$work/log"
            seen=$(wc -l < "$work/log")
            if grep -q '^RESULT ' "$work/log"; then
                grep -q '^RESULT PASS ' "$work/log" && grep -q '^LIBRARIES PASS armeabi-v7a ' "$work/log"
                return
            fi
            if [ "$state" != active ]; then
                echo "FAIL the test ended on the phone without a verdict"
                return 1
            fi
            if [ $((now - began)) -gt "$1" ]; then
                echo "FAIL no verdict after $1 s"
                return 1
            fi
        else
            if [ "$lost" -eq 0 ]; then
                echo "LOST CONNECTION $(date -u +%FT%TZ), the test continues on the phone"
                lost=$now
            fi
            if [ $((now - began)) -gt $(($1 + 7200)) ]; then return 3; fi
        fi
        sleep "$2"
    done
}
long_run() {
    code=0
    collect "$@" || code=$?
    if [ "$code" -eq 3 ]; then
        # Its evidence is still on the phone, so leave both packages there.
        echo "LOST CONNECTION, no verdict. Reconnect the Moto and run check.sh --collect" >&2
        installed=
        driver=
        exit 3
    fi
    [ "$code" -eq 0 ] || failed=1
}
lock() {
    exec 9>"$HOME/.cache/harmony/moto.lock"
    flock -w 600 9 || { echo "Timed out waiting for the shared Moto lock" >&2; exit 1; }
}
if [ "$mode" = collect ]; then
    lock
    packages=$(phone 30 shell pm list packages)
    for pkg in "$probe" xyz.waozi.sleep.overnight; do
        printf '%s\n' "$packages" | grep -Fxq "package:$pkg" || { echo "$pkg is not on the Moto" >&2; exit 1; }
    done
    installed=xyz.waozi.sleep.overnight
    driver=$probe
    long_run 29400 60
    cleanup
    exit "$failed"
fi
cd "$work"
javac --release 11 -classpath "$jar" -d . "$root/tools/ringing/Probe.java"
"$tools/d8" --thread-count 1 --min-api 26 --lib "$jar" --output . xyz/waozi/sleep/ringingtest/*.class
for variant do
    cat > AndroidManifest.xml <<XML
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$probe">
    <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="36" />
    <application android:allowBackup="false" />
    <instrumentation android:name=".Probe" android:targetPackage="xyz.waozi.sleep.$variant" />
</manifest>
XML
    "$tools/aapt2" link -I "$jar" --manifest AndroidManifest.xml -o "$variant.apk"
    zip -q -0 "$variant.apk" classes.dex
    "$tools/zipalign" 4 "$variant.apk" "$variant-aligned.apk"
    export ANDROID_DEBUG_STORE_PASSWORD=android
    apk=$(apk_path "$variant")
    [ "$("$tools/aapt2" dump packagename "$apk")" = "xyz.waozi.sleep.$variant" ] || exit 1
    "$tools/apksigner" verify --print-certs "$apk" > "$variant.certs"
    # Gradle can use a separate Android user home for the portable build.
    matched=false
    for store in "$HOME/.android/debug.keystore" "${ANDROID_USER_HOME:-${XDG_CONFIG_HOME:-$HOME/.config}/.android}/debug.keystore"; do
        [ -f "$store" ] || continue
        "$tools/apksigner" sign --ks "$store" --ks-key-alias androiddebugkey \
            --ks-pass env:ANDROID_DEBUG_STORE_PASSWORD --out "$variant-signed.apk" "$variant-aligned.apk"
        "$tools/apksigner" verify --print-certs "$variant-signed.apk" > probe.certs
        if cmp -s "$variant.certs" probe.certs; then matched=true; break; fi
    done
    "$matched" || { echo "No matching debug signer for $variant" >&2; exit 1; }
done
lock
[ "$(phone 10 get-serialno)" = "$ANDROID_SERIAL" ]
packages=$(phone 30 shell pm list packages)
for variant in driver "$@"; do
    pkg=xyz.waozi.sleep.$variant
    if [ "$variant" = driver ]; then pkg=$probe; fi
    if printf '%s\n' "$packages" | grep -Fxq "package:$pkg"; then
        echo "Refusing to replace $pkg" >&2
        exit 1
    fi
done
phone 30 shell input keyevent WAKEUP
phone 30 shell wm dismiss-keyguard
for variant do
    apk=$(apk_path "$variant")
    sha256sum "$apk"
    # Set first, so an install cut off halfway is removed too.
    installed=xyz.waozi.sleep.$variant
    phone 300 install -t "$apk"
    path=$(phone 30 shell pm path "$installed" | sed 's/^package://;s/\r$//')
    digest=$(phone 60 shell sha256sum "$path" | cut -d' ' -f1)
    [ "$digest" = "$(sha256sum "$apk" | cut -d' ' -f1)" ] || exit 1
    echo "Verified $installed $digest"
    driver=$probe
    phone 120 install -t "$variant-signed.apk"
    if [ "$mode" != compare ]; then
        # Without -w the test does not depend on this adb connection.
        if [ "$mode" = overnight ]; then
            phone 60 shell am instrument -e overnight true "$probe/.Probe"
            long_run 29400 60
        else
            phone 60 shell am instrument -e rehearsal true "$probe/.Probe"
            long_run 400 5
        fi
    else
        result=$(phone 150 shell am instrument -w "$probe/.Probe") || failed=1
        printf '%s\n' "$result"
        if ! printf '%s\n' "$result" | grep -q '^INSTRUMENTATION_CODE: '; then
            if connected; then echo "FAIL $variant ended without a verdict"; else echo "LOST CONNECTION, no verdict for $variant"; fi
            failed=1
        fi
        printf '%s\n' "$result" | grep -q '^INSTRUMENTATION_RESULT: checks=PASS ' || failed=1
        printf '%s\n' "$result" | grep -q '^INSTRUMENTATION_RESULT: cues=PASS ' || failed=1
        if [ "$variant" != moto.debug ]; then
            printf '%s\n' "$result" | grep -q '^INSTRUMENTATION_RESULT: libraries=PASS armeabi-v7a ' || failed=1
        fi
    fi
    cleanup
done
exit "$failed"
