package com.floatingtasktimer.app;

import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;

/** The Android version of "always on top": a draggable bubble over other apps. */
public class BubbleService extends Service {
    static boolean alive;
    private final Handler handler = new Handler();
    private WindowManager wm;
    private WindowManager.LayoutParams lp;
    private RingView bubble;
    private boolean attached;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            int s = Timer.state(BubbleService.this);
            boolean wanted = !MainActivity.visible && Settings.canDrawOverlays(BubbleService.this);
            if (wanted != attached) setAttached(wanted);
            if (attached) {
                long left = Timer.remainingMs(BubbleService.this);
                bubble.show(s, Timer.progress(BubbleService.this),
                        s == Timer.DONE ? "DONE" : Timer.format(left), "Timer");
            }
            handler.postDelayed(this, 250);
        }
    };

    private final Runnable longPress = new Runnable() {
        @Override
        public void run() {
            held = true;
            startActivity(new Intent(BubbleService.this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        }
    };
    private boolean held;

    @Override
    public void onCreate() {
        super.onCreate();
        alive = true;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        float dp = getResources().getDisplayMetrics().density;
        int size = (int) (88 * dp);
        lp = new WindowManager.LayoutParams(size, size,
                Build.VERSION.SDK_INT >= 26 ? 2038 /* application overlay */ : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        SharedPreferences p = Timer.prefs(this);
        lp.x = p.getInt("x", (int) (16 * dp));
        lp.y = p.getInt("y", (int) (120 * dp));
        bubble = new RingView(this, true);
        bubble.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startX, startY;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = lp.x;
                        startY = lp.y;
                        moved = held = false;
                        handler.postDelayed(longPress, ViewConfiguration.getLongPressTimeout());
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                        if (!moved && Math.hypot(dx, dy) > ViewConfiguration.get(BubbleService.this).getScaledTouchSlop()) {
                            moved = true;
                            handler.removeCallbacks(longPress);
                        }
                        if (moved && attached) {
                            DisplayMetrics m = getResources().getDisplayMetrics();
                            lp.x = Math.max(0, Math.min(m.widthPixels - lp.width, startX + (int) dx));
                            lp.y = Math.max(0, Math.min(m.heightPixels - lp.height, startY + (int) dy));
                            wm.updateViewLayout(bubble, lp);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        handler.removeCallbacks(longPress);
                        if (moved) {
                            Timer.prefs(BubbleService.this).edit().putInt("x", lp.x).putInt("y", lp.y).apply();
                        } else if (!held) {
                            if (Timer.state(BubbleService.this) == Timer.DONE) Timer.reset(BubbleService.this);
                            else Timer.toggle(BubbleService.this);
                        }
                        return true;
                    default:
                        handler.removeCallbacks(longPress);
                        return true;
                }
            }
        });
    }

    private void setAttached(boolean on) {
        try {
            if (on) wm.addView(bubble, lp);
            else wm.removeView(bubble);
            attached = on;
        } catch (RuntimeException e) {
            attached = false;
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(Timer.STATUS_ID, Timer.status(this));
        handler.removeCallbacks(tick);
        handler.post(tick);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        alive = false;
        handler.removeCallbacksAndMessages(null);
        if (attached) setAttached(false);
        stopForeground(true);
        Timer.refresh(this);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
