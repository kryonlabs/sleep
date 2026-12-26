# Sleep

A local Android sleep diary and alarm clock built with Kotlin, Jetpack Compose and Material 3. Room stores nights and alarms. DataStore stores the sleep goal. The app requests no network or microphone access.

## Using Sleep

- **Tonight** starts a timed recording. Place the phone on the mattress with the screen off. The foreground service samples the phone accelerometer and saves peak movement each minute. Finish in the app or from the notification. Continuous recording uses battery power.
- **Alarms** supports one-time alarms, selected weekdays, labels and ten-minute snooze. During tracking, optional movement detection can ring up to 20 minutes early. Android schedules the selected wake time with AlarmManager. Allow notifications and exact alarms when prompted. Full-screen display depends on Android settings.
- **Diary** shows elapsed recording time, phone movement, notes and 7-day or 30-day trends by wake date, including average bedtimes and wake times. Use **Log sleep manually** for a missed night. The goal button changes the target in 15-minute steps.

Recorded time includes any time spent awake. Movement is a phone sensor measurement. Sleep does not classify sleep stages, diagnose sleep conditions, record snoring or sync with watches or cloud accounts.

## Build and test

Use JDK 21, Android SDK 36 and the included Gradle wrapper. Set `ANDROID_HOME` or configure `sdk.dir` in `local.properties`. The standard Kotlin Android and Compose compiler plugins build the app for Android 8.0 or newer.

```sh
./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest
```

The debug APK is `build/outputs/apk/debug/Sleep-debug.apk`. The debug package is `xyz.waozi.sleep.debug`.

`tools/test-moto.sh` runs instrumentation on the project's physical Moto e6 play. It needs adb in `~/Android/Sdk/platform-tools` and the shared phone lock directory. It refuses to overwrite existing debug packages, briefly triggers a real alarm and removes its test installs on exit.
