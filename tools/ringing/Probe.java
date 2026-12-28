package xyz.waozi.sleep.ringingtest;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Run the same receiver, service and persistence checks in both disposable builds. */
public final class Probe extends Instrumentation {
    private static final String NS = "xyz.waozi.sleep.";
    private static final Pattern SUM = Pattern.compile("(\\d+) \\+ (\\d+) = \\?");
    private Context app;
    private SQLiteDatabase db;
    private int answer;
    private String stage;
    private boolean overnight;
    private boolean rehearsal;

    @Override public void onCreate(Bundle arguments) {
        rehearsal = "true".equals(arguments.getString("rehearsal"));
        overnight = rehearsal || "true".equals(arguments.getString("overnight"));
        start();
    }

    private Intent component(String name) {
        return new Intent().setClassName(app, NS + name);
    }

    private void await(String label, BooleanSupplier done) {
        stage = label;
        long deadline = SystemClock.elapsedRealtime() + 15000;
        do {
            if (done.getAsBoolean()) return;
            SystemClock.sleep(150);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new AssertionError(label);
    }

    private long scalar(String query) {
        return DatabaseUtils.longForQuery(db, query, null);
    }

    private Notification notice(int id) {
        for (StatusBarNotification item : app.getSystemService(NotificationManager.class).getActiveNotifications()) {
            if (item.getId() == id) return item.getNotification();
        }
        return null;
    }

    private int sum(AccessibilityNodeInfo node) {
        if (node == null) return 0;
        Matcher match = SUM.matcher(node.getText() + " " + node.getContentDescription());
        if (match.find()) return Integer.parseInt(match.group(1)) + Integer.parseInt(match.group(2));
        for (int i = 0; i < node.getChildCount(); i++) {
            int found = sum(node.getChild(i));
            if (found > 0) return found;
        }
        return 0;
    }

    private void ring(int id, String puzzle, int check, int count, int budget) {
        long due = System.currentTimeMillis() - 1000;
        db.execSQL("INSERT INTO Wake(id,minute,days,enabled,snooze,label,smart,skipUntil,snoozeMinutes," +
                "snoozeLimit,snoozeCount,windowMinutes,vibrate,fadeSeconds,challenge,tone,puzzle,checkMinutes," +
                "checkAt,fixedAt,halveSnooze,snoozeBudgetMinutes) VALUES(?,420,0,1,?,'Probe',0,0,10,?,?,20," +
                "0,60,?,'',?,?,0,0,1,?)", new Object[]{id, due, budget == 0 ? 0 : -1, count,
                puzzle.isEmpty() ? 0 : 1, puzzle, check, budget});
        app.sendBroadcast(component("AlarmReceiver").setAction(NS + "FIRE").putExtra("id", id).putExtra("due", due));
        await("ring " + id, () -> notice(2) != null && scalar("SELECT skipUntil FROM Wake WHERE id=" + id) >= due);
    }

    private void command(String action, int number, String text) {
        app.startService(component("Ringer").setAction(action).putExtra("answer", number).putExtra("sequence", text));
    }

    private void stillRinging() {
        SystemClock.sleep(600);
        if (notice(2) == null) throw new AssertionError("invalid command stopped alarm");
    }

    private void checkWake() throws Exception {
        long at = System.currentTimeMillis() - 1000;
        db.execSQL("UPDATE Wake SET challenge=0, checkAt=? WHERE id=772", new Object[]{at});
        Intent check = component("AlarmReceiver").setAction(NS + "CHECK").putExtra("id", 772);
        app.sendBroadcast(check.putExtra("at", at));
        await("wake prompt", () -> notice(772) != null);
        app.sendBroadcast(component("AlarmReceiver").setAction(NS + "AWAKE").putExtra("id", 772).putExtra("at", at - 1));
        SystemClock.sleep(500);
        if (notice(772) == null) throw new AssertionError("stale confirmation accepted");
        notice(772).actions[0].actionIntent.send();
        await("confirm", () -> scalar("SELECT checkAt FROM Wake WHERE id=772") == 0 && notice(772) == null);
        long missed = System.currentTimeMillis() - 61000;
        db.execSQL("UPDATE Wake SET checkAt=? WHERE id=772", new Object[]{missed});
        app.sendBroadcast(check.putExtra("at", missed));
        await("missed wake check", () -> notice(2) != null && scalar("SELECT checkAt FROM Wake WHERE id=772") == 0);
        command("Snooze", -1, "");
        stillRinging();
        command("Dismiss", -1, "");
        await("dismiss repeat", () -> notice(2) == null);
    }

    private void checkLibraries(Bundle result) {
        if (app.getPackageName().equals(NS + "moto.debug")) return;
        String[] names = {"ziran", "face_detector_v2_jni", "image_processing_util_jni", "surface_util_jni"};
        for (String name : names) {
            stage = "load " + name;
            System.loadLibrary(name);
        }
        result.putString("libraries", "PASS " + android.os.Build.SUPPORTED_ABIS[0] + " " + String.join(", ", names));
    }

    private boolean cuePlaying() {
        AudioManager audio = app.getSystemService(AudioManager.class);
        for (AudioPlaybackConfiguration player : audio.getActivePlaybackConfigurations()) {
            AudioAttributes attrs = player.getAudioAttributes();
            if (attrs.getUsage() == AudioAttributes.USAGE_MEDIA &&
                    attrs.getContentType() == AudioAttributes.CONTENT_TYPE_SONIFICATION) return true;
        }
        return false;
    }

    private void checkCues(Bundle result) {
        // Resume a night at its fourth hourly round without changing the phone clock.
        long night = System.currentTimeMillis() - 8 * 3600000L;
        db.execSQL("INSERT INTO Night(start, end, movement, note) VALUES(?, 0, '', '')", new Object[]{night});
        SharedPreferences prefs = app.getSharedPreferences("lucid", Context.MODE_PRIVATE);
        String[] sounds = {"Chime", "Bell", "Rising", "Hum"};
        prefs.edit().putBoolean("enabled", true).putInt("still", 0).putInt("count", 5)
                .putInt("gap", 10).putString("sound", sounds[0]).apply();
        await("quiet before cues", () -> !cuePlaying());
        app.startForegroundService(component("Tracker"));
        try {
            for (int i = 0; i < sounds.length; i++) {
                int count = i + 1;
                await(sounds[i] + " log", () -> prefs.getLong("logNight", 0) == night && prefs.getInt("logCount", 0) == count);
                await(sounds[i] + " playback", this::cuePlaying);
                await(sounds[i] + " ended", () -> !cuePlaying());
                if (count < sounds.length) prefs.edit().putString("sound", sounds[count]).apply();
            }
            prefs.edit().putInt("count", 1).apply();
            SystemClock.sleep(11000);
            if (prefs.getInt("logCount", 0) != sounds.length) throw new AssertionError("extra cue after shortening round");
            result.putString("cues", "PASS resumed at 8 h, Chime, Bell, Rising, Hum, no extra cue");
        } finally {
            app.startService(component("Tracker").setAction("Finish sleep"));
        }
        await("tracking ended", () -> scalar("SELECT count(*) FROM Night WHERE end=0") == 0);
    }

    // Nobody may be connected when a long run ends, so its evidence stays on the
    // phone. Each line is synced before the test goes on.
    private void save(String line) {
        try (FileOutputStream out = app.openFileOutput("probe.log", Context.MODE_APPEND)) {
            out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (IOException error) {
            throw new IllegalStateException("Could not save evidence", error);
        }
    }

    // Android's own peaks for each minute, computed as Tracker does, to read next
    // to the movement that Sleep saved. The minutes do not start together.
    private final class Movement implements SensorEventListener {
        private final HandlerThread thread = new HandlerThread("movement");
        private final StringBuilder levels = new StringBuilder();
        private final long began = SystemClock.elapsedRealtime();
        private float[] old;
        private float peak;

        Movement() {
            thread.start();
            SensorManager sensors = app.getSystemService(SensorManager.class);
            sensors.registerListener(this, sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), 200000,
                    new Handler(thread.getLooper()));
        }

        @Override public synchronized void onSensorChanged(SensorEvent event) {
            while ((SystemClock.elapsedRealtime() - began) / 60000L > levels.length()) {
                levels.append((char) ('A' + Math.min(25, Math.round(peak * 6))));
                peak = 0;
            }
            float[] now = event.values.clone();
            if (old != null) {
                double sum = 0;
                for (int i = 0; i < 3; i++) sum += Math.pow(now[i] - old[i], 2);
                peak = Math.max(peak, (float) Math.sqrt(sum));
            }
            old = now;
        }

        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

        synchronized String stop() {
            app.getSystemService(SensorManager.class).unregisterListener(this);
            thread.quit();
            return levels.toString();
        }
    }

    // Use actual elapsed time, normal polling and the default plan, except that
    // cues don't wait for a still phone: the test phone shares a desk. The short
    // restart test above deliberately uses a separate, pre-existing night.
    // A rehearsal runs the same steps with minutes in place of hours.
    private String overnight() {
        long hourMs = rehearsal ? 60000L : 3600000L;
        int first = rehearsal ? 1 : 5;
        int last = rehearsal ? 2 : 8;
        SharedPreferences prefs = app.getSharedPreferences("lucid", Context.MODE_PRIVATE);
        SharedPreferences.Editor plan = prefs.edit().putBoolean("enabled", true).putInt("still", 0);
        if (rehearsal) plan.putInt("first", first).putInt("every", 1);
        plan.apply();
        long began = SystemClock.elapsedRealtime();
        app.startForegroundService(component("Tracker"));
        Movement movement = new Movement();
        int played = 0;
        try {
            await("new night", () -> scalar("SELECT count(*) FROM Night WHERE end=0") == 1 && notice(1) != null);
            long night = scalar("SELECT start FROM Night WHERE end=0");
            save("START " + (rehearsal ? "rehearsal" : "overnight") + " pid=" + android.os.Process.myPid() + " night=" + night);
            app.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            for (int hour = 0; hour <= last; hour++) {
                long target = began + hour * hourMs;
                while (SystemClock.elapsedRealtime() < target) {
                    SystemClock.sleep(Math.min(60000L, Math.max(0L, target - SystemClock.elapsedRealtime())));
                }
                stage = "hour " + hour;
                if (notice(1) == null || scalar("SELECT count(*) FROM Night WHERE end=0") != 1)
                    throw new AssertionError("tracking stopped");
                if (hour >= first) {
                    for (int i = 0; i < 3; i++) {
                        int expected = ++played;
                        long deadline = target + 60000L + i * 20000L;
                        while (prefs.getInt("logCount", 0) < expected && SystemClock.elapsedRealtime() < deadline)
                            SystemClock.sleep(100);
                        if (prefs.getLong("logNight", 0) != night || prefs.getInt("logCount", 0) != expected)
                            throw new AssertionError("missing or extra cue " + expected);
                        long offset = prefs.getLong("logLast", 0) - night - hour * hourMs - i * 20000L;
                        if (offset < 0 || offset > 60000L) throw new AssertionError("cue offset " + offset);
                        await("cue " + expected, this::cuePlaying);
                        await("end " + expected, () -> !cuePlaying());
                        save("CUE " + expected + " hour=" + hour + " offsetMs=" + offset + " played");
                    }
                }
                if (prefs.getInt("logCount", 0) != played) throw new AssertionError("unexpected cue");
                save("HOUR " + hour + " cues=" + played + " elapsedMs=" + (SystemClock.elapsedRealtime() - began) +
                        " movement=" + scalar("SELECT length(movement) FROM Night WHERE start=" + night));
            }
        } finally {
            app.startForegroundService(component("Tracker").setAction("Finish sleep"));
            save("ANDROID MOVEMENT " + movement.stop());
        }
        await("night saved", () -> scalar("SELECT count(*) FROM Night WHERE end-start>=" + last * hourMs) == 1);
        String saved = DatabaseUtils.stringForQuery(db, "SELECT movement FROM Night", null);
        save("SLEEP MOVEMENT " + saved);
        // One letter each minute and one at the end, less a little for the saving in between.
        long minutes = last * hourMs / 60000L;
        if (!saved.matches("[A-Z]+") || saved.length() < minutes - minutes / 50 || saved.length() > minutes + 2)
            throw new AssertionError("movement for " + minutes + " minutes: " + saved.length() + " letters");
        return (rehearsal ? "rehearsal " : "overnight ") + last + (rehearsal ? " minutes, " : " elapsed hours, ") +
                played + " cues, movement saved";
    }

    // Shows whether tracking was still writing when a check failed.
    private String recentMovement() {
        try {
            return " movement=" + DatabaseUtils.stringForQuery(db,
                    "SELECT substr(movement, -40) FROM Night ORDER BY start DESC LIMIT 1", null);
        } catch (RuntimeException unreadable) {
            return "";
        }
    }

    private void openDatabase() {
        startActivitySync(component("MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        await("database", () -> app.getDatabasePath("sleep.db").exists());
        db = SQLiteDatabase.openDatabase(app.getDatabasePath("sleep.db").getPath(), null, SQLiteDatabase.OPEN_READWRITE);
        await("schema", () -> scalar("SELECT count(*) FROM sqlite_master WHERE name='Wake'") == 1);
    }

    private void compare() throws Exception {
        ring(772, "Math", 2, 0, 0);
        command("Snooze", -1, "");
        command("Dismiss", 0, "");
        stillRinging();
        notice(2).contentIntent.send();
        await("math", () -> (answer = sum(getUiAutomation().getRootInActiveWindow())) > 0);
        long stamp = System.currentTimeMillis();
        command("Dismiss", answer, "");
        await("correct answer", () -> notice(2) == null && scalar("SELECT checkAt FROM Wake WHERE id=772") >= stamp + 120000);
        checkWake();
        ring(779, "Dream diary", 0, 0, 0);
        command("Dismiss", -1, "............");
        stillRinging();
        command("Dismiss", -1, "I was floating above a lake");
        await("dream saved", () -> notice(2) == null && scalar("SELECT count(*) FROM Dream WHERE text='I was floating above a lake'") == 1);
        ring(4211, "", 0, 1, 13);
        long start = System.currentTimeMillis();
        command("Snooze", -1, "");
        await("budget", () -> notice(2) == null && scalar("SELECT snoozeCount FROM Wake WHERE id=4211") == 2);
        long next = scalar("SELECT snooze FROM Wake WHERE id=4211");
        if (next < start + 180000 || next > System.currentTimeMillis() + 180000) throw new AssertionError("expected three minutes");
    }

    @Override public void onStart() {
        app = getTargetContext();
        Bundle result = new Bundle();
        int status = Activity.RESULT_CANCELED;
        try {
            if (overnight ? !app.getPackageName().equals(NS + "overnight") :
                    !app.getPackageName().equals(NS + "moto.debug") && !app.getPackageName().equals(NS + "ziran")) {
                throw new AssertionError("Test builds only");
            }
            openDatabase();
            checkLibraries(result);
            if (overnight) {
                save("LIBRARIES " + result.getString("libraries"));
                save("RESULT PASS " + overnight());
            } else {
                compare();
                result.putString("checks", "PASS answers, snooze limit and budget, wake confirmation and timeout, dream diary");
                checkCues(result);
            }
            status = Activity.RESULT_OK;
        } catch (Throwable error) {
            String failure = stage + " " + android.util.Log.getStackTraceString(error);
            result.putString("failure", failure);
            if (overnight) save("RESULT FAIL " + failure.trim().replaceAll("\\s*\n\\s*", " | ") + recentMovement());
        } finally {
            app.stopService(component("Ringer"));
            if (db != null) db.close();
            finish(status, result);
        }
    }
}
