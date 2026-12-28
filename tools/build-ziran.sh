#!/bin/sh
# Package Sleep's Kotlin sources as one ZX image in an Android APK. It installs
# beside the Gradle app under its own application ID and never shares its data.
#   sh tools/build-ziran.sh [build|install|run]
# Set ZIRAN_ROOT to the Ziran SDK checkout, and ANDROID_SERIAL to install.
set -eu
project=$(cd "$(dirname "$0")/.." && pwd)
sdk=${ZIRAN_ROOT:-$project/../../ziran/ziran}
main=$project/src/main
package=xyz.waozi.sleep
export ZIRAN_ANDROID_KOTLIN_SOURCES="$main"
export ZIRAN_ANDROID_ROOM_SCHEMAS="$project/schemas/$package.SleepDb"
export ZIRAN_ANDROID_MANIFEST="$main/AndroidManifest.xml" ZIRAN_ANDROID_RES="$main/res"
export ZIRAN_ANDROID_NAMESPACE=$package
export ZIRAN_ANDROID_PACKAGE="${ZIRAN_ANDROID_PACKAGE:-$package.ziran}"
export ZIRAN_ANDROID_MIN_SDK=26 ZIRAN_ANDROID_TARGET_SDK=36
export ZIRAN_ANDROID_ZX_APPLICATION=$package.SleepApp
export ZIRAN_ANDROID_ZX_ACTIVITIES=$package.MainActivity,$package.RingingActivity,$package.HealthPrivacyActivity
export ZIRAN_ANDROID_ZX_SERVICES=$package.Tracker,$package.WindDownService,$package.Ringer
export ZIRAN_ANDROID_ZX_JOBS=$package.CloudBackupJob
export ZIRAN_ANDROID_ZX_RECEIVERS=$package.AlarmReceiver,$package.Bedtime,$package.HueReceiver,$package.AutoSleepReceiver,$package.SleepWidget
export ZIRAN_ANDROID_GRADLE="${ZIRAN_ANDROID_GRADLE:-$project/gradlew}"
export ZIRAN_ANDROID_APK="${ZIRAN_ANDROID_APK:-$project/build/sleep-ziran.apk}"
exec sh "$sdk/android/build.sh" "${1:-build}" "$main/java/xyz/waozi/sleep/MainActivity.kt"
