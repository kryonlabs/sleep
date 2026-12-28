#!/bin/sh
# Compare the fresh assembleMoto and tools/build-ziran.sh outputs on the Moto.
# Use --overnight only in a reserved eight-hour Moto window. Build it with
# ZIRAN_ANDROID_PACKAGE=xyz.waozi.sleep.overnight ZIRAN_ANDROID_APK="$PWD/build/sleep-overnight.apk" sh tools/build-ziran.sh build
set -eu
overnight=false
if [ "${1:-}" = --overnight ]; then
    overnight=true
    set -- overnight
fi
cd "$(dirname "$0")/../.."
root=$PWD
if [ "$#" -eq 0 ]; then set -- moto.debug ziran; fi
for variant do
    case $variant in moto.debug|ziran) ;; overnight) "$overnight" || exit 2 ;; *) exit 2 ;; esac
done
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}
tools=$sdk/build-tools/36.0.0
jar=$sdk/platforms/android-36/android.jar
work=$(mktemp -d)
probe=xyz.waozi.sleep.ringingtest
export ANDROID_SERIAL=ZE2223BQZT
installed=
driver=
cleanup() {
    if [ -n "$driver" ]; then adb uninstall "$probe"; fi
    if [ -n "$installed" ]; then adb uninstall "$installed"; fi
}
trap 'cleanup; rm -rf "$work"' EXIT
cd "$work"
javac --release 11 -classpath "$jar" -d . "$root/tools/ringing/Probe.java"
"$tools/d8" --thread-count 1 --min-api 26 --lib "$jar" --output . xyz/waozi/sleep/ringingtest/*.class
apk_path() {
    case $1 in
        moto.debug) echo "$root/build/outputs/apk/moto/Sleep-moto.apk" ;;
        overnight) echo "$root/build/sleep-overnight.apk" ;;
        ziran) echo "$root/build/sleep-ziran.apk" ;;
    esac
}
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
exec 9>"$HOME/.cache/harmony/moto.lock"
flock -w 600 9 || { echo "Timed out waiting for the shared Moto lock" >&2; exit 1; }
[ "$(adb get-serialno)" = "$ANDROID_SERIAL" ]
packages=$(adb shell pm list packages)
for variant in driver "$@"; do
    pkg=xyz.waozi.sleep.$variant
    if [ "$variant" = driver ]; then pkg=$probe; fi
    if printf '%s\n' "$packages" | grep -Fxq "package:$pkg"; then
        echo "Refusing to replace $pkg" >&2
        exit 1
    fi
done
adb shell input keyevent WAKEUP
adb shell wm dismiss-keyguard
failed=0
for variant do
    apk=$(apk_path "$variant")
    sha256sum "$apk"
    adb install -t "$apk"
    installed=xyz.waozi.sleep.$variant
    path=$(adb shell pm path "$installed" | sed 's/^package://;s/\r$//')
    digest=$(adb shell sha256sum "$path" | cut -d' ' -f1)
    [ "$digest" = "$(sha256sum "$apk" | cut -d' ' -f1)" ] || exit 1
    echo "Verified $installed $digest"
    adb install -t "$variant-signed.apk"
    driver=$probe
    if "$overnight"; then
        timeout 29400 adb shell am instrument -w -e overnight true "$probe/.Probe" | tee "$work/result"
        result=$(cat "$work/result")
        printf '%s\n' "$result" | grep -q '^INSTRUMENTATION_RESULT: overnight=PASS ' || failed=1
    else
        result=$(timeout 150 adb shell am instrument -w "$probe/.Probe") || failed=1
        printf '%s\n' "$result"
        printf '%s\n' "$result" | grep -q '^INSTRUMENTATION_RESULT: checks=PASS ' || failed=1
        printf '%s\n' "$result" | grep -q '^INSTRUMENTATION_RESULT: cues=PASS ' || failed=1
    fi
    if [ "$variant" != moto.debug ]; then
        printf '%s\n' "$result" | grep -q '^INSTRUMENTATION_RESULT: libraries=PASS armeabi-v7a ' || failed=1
    fi
    cleanup
    installed=
    driver=
done
exit "$failed"
