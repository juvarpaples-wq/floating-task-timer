package com.floatingtasktimer.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

/** Timer state, alarm and notifications. Saved to disk, so it survives the app being closed. */
final class Timer {
    static final int READY = 0, RUNNING = 1, PAUSED = 2, DONE = 3;
    static final int STATUS_ID = 1, ALARM_ID = 2;
    static final String ACTION_FINISH = "finish", ACTION_TOGGLE = "toggle",
            ACTION_RESET = "reset", ACTION_DISMISS = "dismiss";
    private static final int IMMUTABLE = 0x04000000;
    private static final long[] BUZZ = {0, 600, 400, 600, 400};

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("timer", Context.MODE_PRIVATE);
    }

    static String task(Context c) {
        String t = prefs(c).getString("task", "Focus task").trim();
        return t.isEmpty() ? "Your task" : t;
    }

    static long durationMs(Context c) {
        SharedPreferences p = prefs(c);
        return (p.getInt("hours", 0) * 3600L + p.getInt("minutes", 25) * 60L) * 1000L;
    }

    /** Current state. A running timer whose end time has passed is finished here. */
    static int state(Context c) {
        SharedPreferences p = prefs(c);
        int s = p.getInt("state", READY);
        if (s == RUNNING && System.currentTimeMillis() >= p.getLong("endAt", 0)) {
            finish(c);
            return DONE;
        }
        return s;
    }

    static long remainingMs(Context c) {
        SharedPreferences p = prefs(c);
        switch (state(c)) {
            case RUNNING: return Math.max(0, p.getLong("endAt", 0) - System.currentTimeMillis());
            case PAUSED: return p.getLong("remaining", 0);
            case DONE: return 0;
            default: return durationMs(c);
        }
    }

    static long totalMs(Context c) {
        int s = state(c);
        return s == READY ? durationMs(c) : prefs(c).getLong("total", durationMs(c));
    }

    static float progress(Context c) {
        long total = totalMs(c);
        return total <= 0 ? 0 : Math.min(1f, Math.max(0f, 1f - remainingMs(c) / (float) total));
    }

    static String format(long ms) {
        long s = (ms + 999) / 1000;
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format("%02d:%02d:%02d", h, m, sec) : String.format("%02d:%02d", m, sec);
    }

    /** Start, pause or resume. Returns false if the duration is zero. */
    static boolean toggle(Context c) {
        int s = state(c);
        SharedPreferences p = prefs(c);
        if (s == RUNNING) {
            long left = remainingMs(c);
            p.edit().putInt("state", PAUSED).putLong("remaining", left).apply();
            cancelAlarm(c);
        } else {
            long left = s == PAUSED ? p.getLong("remaining", 0) : durationMs(c);
            if (left <= 0) return false;
            SharedPreferences.Editor e = p.edit();
            if (s != PAUSED) e.putLong("total", left);
            e.putInt("state", RUNNING).putLong("endAt", System.currentTimeMillis() + left).apply();
            manager(c).cancel(ALARM_ID);
            schedule(c);
        }
        refresh(c);
        return true;
    }

    static void reset(Context c) {
        prefs(c).edit().putInt("state", READY).apply();
        cancelAlarm(c);
        manager(c).cancel(ALARM_ID);
        refresh(c);
    }

    static synchronized void finish(Context c) {
        SharedPreferences p = prefs(c);
        if (p.getInt("state", READY) != RUNNING) return;
        p.edit().putInt("state", DONE).apply();
        cancelAlarm(c);
        ring(c);
        refresh(c);
    }

    static void schedule(Context c) {
        long end = prefs(c).getLong("endAt", 0);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        try {
            am.setAlarmClock(new AlarmManager.AlarmClockInfo(end, open(c, false)), broadcast(c, ACTION_FINISH, 10));
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, broadcast(c, ACTION_FINISH, 10));
        }
    }

    private static void cancelAlarm(Context c) {
        ((AlarmManager) c.getSystemService(Context.ALARM_SERVICE)).cancel(broadcast(c, ACTION_FINISH, 10));
    }

    static NotificationManager manager(Context c) {
        return (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    private static PendingIntent broadcast(Context c, String action, int code) {
        Intent i = new Intent(c, TimerReceiver.class).setAction(action);
        return PendingIntent.getBroadcast(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | IMMUTABLE);
    }

    private static PendingIntent open(Context c, boolean done) {
        Intent i = new Intent(c, MainActivity.class).putExtra("done", done)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, done ? 2 : 1, i, PendingIntent.FLAG_UPDATE_CURRENT | IMMUTABLE);
    }

    private static Uri alarmSound() {
        Uri u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        return u != null ? u : RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
    }

    private static AudioAttributes alarmAudio() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build();
    }

    /** Notification channels exist from Android 8; reached by reflection as the build SDK is older. */
    private static Notification.Builder builder(Context c, String id, String name, int importance, boolean loud) {
        Notification.Builder b = new Notification.Builder(c);
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                Class<?> cls = Class.forName("android.app.NotificationChannel");
                Object ch = cls.getConstructor(String.class, CharSequence.class, int.class)
                        .newInstance(id, name, importance);
                if (loud) {
                    cls.getMethod("setSound", Uri.class, AudioAttributes.class).invoke(ch, alarmSound(), alarmAudio());
                    cls.getMethod("enableVibration", boolean.class).invoke(ch, true);
                    cls.getMethod("setVibrationPattern", long[].class).invoke(ch, (Object) BUZZ);
                }
                NotificationManager.class.getMethod("createNotificationChannel", cls).invoke(manager(c), ch);
                Notification.Builder.class.getMethod("setChannelId", String.class).invoke(b, id);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
        return b.setSmallIcon(R.drawable.ic_stat).setColor(0xFF8B7CFF);
    }

    static Notification status(Context c) {
        int s = state(c);
        Notification.Builder b = builder(c, "status", "Timer status", 2, false)
                .setContentIntent(open(c, false)).setOngoing(true).setOnlyAlertOnce(true)
                .setContentTitle(task(c));
        if (s == RUNNING) {
            b.setContentText("Running").setUsesChronometer(true)
                    .setWhen(prefs(c).getLong("endAt", 0)).setShowWhen(true);
            b.getExtras().putBoolean("android.chronometerCountDown", true);
        } else if (s == PAUSED) {
            b.setContentText("Paused at " + format(remainingMs(c))).setShowWhen(false);
        } else {
            b.setContentText("Floating bubble is on").setShowWhen(false);
        }
        b.addAction(0, s == RUNNING ? "Pause" : s == PAUSED ? "Resume" : "Start", broadcast(c, ACTION_TOGGLE, 11));
        b.addAction(0, "Reset", broadcast(c, ACTION_RESET, 12));
        return b.build();
    }

    static void refresh(Context c) {
        int s = prefs(c).getInt("state", READY);
        if (s == RUNNING || s == PAUSED || BubbleService.alive) manager(c).notify(STATUS_ID, status(c));
        else manager(c).cancel(STATUS_ID);
    }

    private static void ring(Context c) {
        Notification.Builder b = builder(c, "alarm", "Time is up", 4, true)
                .setContentTitle("Time is up")
                .setContentText("Time is up for: " + task(c))
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setPriority(Notification.PRIORITY_MAX)
                .setContentIntent(open(c, true))
                .setFullScreenIntent(open(c, true), true)
                .setDeleteIntent(broadcast(c, ACTION_DISMISS, 13))
                .addAction(0, "Dismiss", broadcast(c, ACTION_DISMISS, 13));
        if (Build.VERSION.SDK_INT < 26) b.setSound(alarmSound(), alarmAudio()).setVibrate(BUZZ);
        else {
            try {
                Notification.Builder.class.getMethod("setTimeoutAfter", long.class).invoke(b, 60000L);
            } catch (Exception ignored) { }
        }
        Notification n = b.build();
        n.flags |= Notification.FLAG_INSISTENT; // keep ringing until dismissed (60 s limit on Android 8+)
        manager(c).notify(ALARM_ID, n);
    }
}
