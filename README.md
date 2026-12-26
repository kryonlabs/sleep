# Sleep

Sleep is a Kotlin Android alarm clock and sleep diary with Jetpack Compose, Material 3, Room and DataStore. The alarm clock, diary and manual tracking work offline. Network features require explicit configuration.

## Using Sleep

- Long-press Sleep on the home screen to open Alarms, draft a new alarm, read the diary or play sleep sounds.

- **Tonight** starts accelerometer tracking or a timed nap. The tracking notification lets you finish with the screen locked. Tracking records peak movement once per minute. With sonar enabled, place the phone on a nearby stable table. Sonar uses the built-in microphone and speaker and a low-volume 21 kHz tone. Stop if you can hear the tone. Calibration must pass before recording starts. Sonar saves movement levels only and cannot run together with noise recording. The next alarm and your sleep goal determine the suggested bedtime. For six hours after a recording, Morning review lets you rate it, add tags and open its diary entry.
- **Alarms** supports one-time, dated and weekly schedules, skipping the next occurrence, alarm tones, vibration, a gradual volume increase, math, memory, shuffled numbers, Odd one out, typing, sheep, piano, maze, flags, matching pairs, sliding tiles, walking with a hardware step detector, shake, light, QR and NFC challenges, and configurable snooze limits and lengths. With **Check after dismissal** enabled, Sleep asks if you’re awake after 2, 5, 10 or 15 minutes. Tap **I’m awake** in the notification or Alarms within one minute. A missed check rings once more with the same challenge and no snooze. Editing or deleting the alarm cancels a pending check. While tracking, the movement window permits an early wake-up. Android schedules the requested time with AlarmManager. Allow notifications and exact alarms when prompted. Full-screen display depends on Android settings.
- **Practice a wake-up challenge** in the alarm editor before saving. Choose a challenge, then tap **Try**. For QR or NFC, pair the code or tag first. Practice uses the same checks as the ringing alarm. It never starts or dismisses an alarm and does not save dream entries. Piano practice plays notes.
- **30-day goal** on Tonight tracks daily duration or the change in midpoint between two consecutive nights. Choose a timing tolerance of 15, 30 or 60 minutes. Streak awards reflect the current diary.
- **Diary** shows the movement timeline, notes, ratings, tags and search. Tap or drag on the chart to inspect a sample. Log a missed night manually or edit a manual entry. The short-term charts sum recordings by wake date. **Explore night patterns** uses the longest recording per wake date for 30, 90 or 365 days. It compares weekday and weekend midpoints, consecutive nights and tagged groups.
- **Chronotype estimate** assumes weekends are free days. It subtracts half of any excess weekend sleep relative to a five-weekday, two-weekend-day average from the weekend midpoint. The timing labels are descriptive, with early from 21:00 to 02:59, intermediate from 03:00 to 04:59, late from 05:00 to 08:59 and daytime otherwise.
- **Dream diary** opens from the stars icon in Diary. Add, edit, search or delete entries. The optional Dream diary alarm challenge saves your answer here after dismissal. Entries stay on this device, outside diary backups.
- **Relax** offers Drizzle, Coast and Storm presets and mixes rain, surf and wind with a sleep timer and fade-out. The breathing exercise lasts one minute. A ringing alarm stops sound playback.
- **Overnight heart rate** in Settings connects to Bluetooth LE monitors broadcasting the standard Heart Rate Service. When Bluetooth is off, start a scan and accept Android’s prompt to turn it on. Select a sensor and enable recording before tracking. Tonight shows the latest saved reading while tracking. After 30 seconds without a new reading, check sensor contact or tap Reconnect. Reconnecting keeps the same night and starts a new beat interval sequence. If the monitor sends beat intervals, Diary shows nightly heart rate variability (RMSSD in milliseconds). It uses runs of at least three valid intervals and never compares across disconnects or gaps over three seconds. BPM-only recordings keep their graphs. Tap the chart or choose **Inspect readings** and move the slider to see a reading and its time. Readings stay local and are deleted with their night.
- **Relax** can also play a direct HTTPS radio stream. Stereo binaural tones use a 180 Hz left channel and a selectable 2, 4 or 8 Hz offset on the right.
- **Hue sunrise** in Settings pairs with a local Philips Hue bridge on trusted Wi-Fi. Enter its private IPv4 address and press the bridge button before pairing. Choose dimmable lights, brightness and lead time. The first pairing saves the bridge key fingerprint. The phone must be connected to the bridge network when the alarm runs.
- **Settings** supports keyword search and manages your sleep goal, a daily bedtime reminder and diary transfers. Android may defer bedtime reminders. Add the Sleep widget from your launcher to see the next alarm and most recent recording. Android alarm requests open a draft for review.

## Privacy and transfers

**Wake before a calendar event** reads the next 14 days of timed events from visible Android calendars after you grant read access. Choose a lead time and review the draft. A dated alarm is tied to the selected instant, including when you travel. Changes to the calendar after saving do not change the alarm.

**Daily diary backups** creates a new unencrypted snapshot in a folder you select through Android Files. The folder can be provided by a cloud service that supports Android folder access. Sleep reads each copy back to check it. Android determines the exact timing. Turning off backups releases folder access and leaves previous snapshots intact. Restore skips overlaps.

**Automation** shares only selected event names and timestamps, which can reveal a sleep routine. Both destinations start disabled. An HTTPS webhook receives a JSON POST with `event` and `timestamp` in milliseconds. A targeted Android broadcast sends `xyz.waozi.sleep.EVENT` with the same extras to the specified package. Delivery is best effort. No labels, recordings or notes are sent.

Pair a QR code or fixed-ID NFC tag before saving a scan challenge. Keep it available to dismiss the alarm. Sleep stores the fingerprint locally and discards camera frames. Sensor challenges require the corresponding hardware.

Automatic detection is off by default. With physical activity access, Google Play services can report completed sleep estimates from movement and light. Sleep skips overlaps and adds the #automatic tag. Turning detection off keeps previous records.

**Health Connect** offers **Import sleep only** for wearable users. Enable sleep session sharing in [Gadgetbridge](https://gadgetbridge.org/basics/integrations/health-connect/) or another compatible companion, then import in Sleep. This reads completed session times from the last 29 days without requesting write permission or exporting local nights. **Sync sleep now** exchanges completed session times for the last 29 days when you grant access and tap Sync sleep now. Overlaps are skipped. Audio, notes and movement stay local. In a diary entry you can separately read and save stages reported by other apps or wearables. Conflicting observations and gaps remain unclassified. Remove saved stages from the entry or delete the night to remove the local copy. Changes to local entries do not delete records in Health Connect.

**View heart rate from Health Connect** in Diary requests separate heart-rate read access for an on-demand view of one night. Each contributing app has its own chart, identified by package name. Duplicate readings count once. Conflicting values at the same time from the same app are omitted. Closing the chart discards these readings. They never replace a Bluetooth recording or contribute to RMSSD.

Microphone monitoring is off by default. Enabling it requires permission. While tracking it saves minute peaks and up to 120 clips of up to 15 seconds each in app-private storage. Clips can contain speech. Adjust the threshold before starting, or turn recording off during a session. Delete clips individually, clear a night's sounds or delete the entire night. Use **Find possible snores** to review low-pitched rhythmic sounds in saved clips. Other sounds may match and some snores may be missed. Uninstalling removes local records.

The diary backup contains timestamps, movement, ratings, tags and notes in plain text. Choose a private destination. Restore skips entries that overlap existing records. Alarm settings and sound recordings remain on the phone. Import **Sleep as Android CSV or ZIP** reads the current 24-hour CSV export directly or from sleep-export.zip (up to 64 MiB of uncompressed data through the diary entry), including time zones, comments and tags. It rounds ratings to whole stars and uses minute precision for wake times. Diary shows paired awake, light, deep and REM events separately from Health Connect. Tap a stage bar or choose **Inspect stages** to review each interval’s times and duration in either chart. Gaps and conflicting periods stay unclassified. Imported stages stay on this device, outside diary backups. Removing them or changing the night’s times clears them. Audio, sensor traces and other events are excluded. Imported times display in the phone's local time zone.

**Import Plees Tracker CSV** reads standard backups with Pretty backup turned off. It preserves timestamps, ratings and comments, finds hashtags, and adds wake counts to the notes. Health Connect identifiers are ignored. Complete unfinished sessions before exporting. Repeat imports skip existing nights.

Recorded time includes time awake. Phone motion and microphone levels do not establish sleep stages or diagnose sleep conditions. Direct watch connections, third-party services and the original challenge library remain incomplete.

## Build and test

Use JDK 21, Android SDK 36 and the included Gradle wrapper. Set `ANDROID_HOME` or configure `sdk.dir` in `local.properties`. The standard Kotlin Android and Compose compiler plugins build the app for Android 8.0 or newer.

```sh
./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest
```

The debug APK is `build/outputs/apk/debug/Sleep-debug.apk`. The debug package is `xyz.waozi.sleep.debug`.

Build the isolated test packages with `./gradlew -PmotoTest assembleMoto assembleMotoAndroidTest`. `tools/test-moto.sh` runs instrumentation on the project's physical Moto e6 play. It needs adb in `~/Android/Sdk/platform-tools` and the shared phone lock directory. It refuses to overwrite existing Moto test packages, briefly triggers a real alarm and removes its test installs on exit.
