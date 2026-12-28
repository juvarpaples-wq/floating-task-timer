package com.floatingtasktimer.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioAttributes;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    static boolean visible;
    private static final int[] PRESETS = {5, 15, 25, 50};

    private final Handler handler = new Handler();
    private float dp;
    private RingView ring;
    private EditText task, hours, minutes;
    private TextView start, reset, warning;
    private final TextView[] chips = new TextView[PRESETS.length];
    private Switch bubble;
    private LinearLayout setup;
    private Ringtone fallback;
    private boolean loading, askedOverlay;
    private String look = "";

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            render();
            handler.postDelayed(this, 200);
        }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        dp = getResources().getDisplayMetrics().density;
        build();
        load();
        wake(getIntent());
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        wake(intent);
    }

    /** Show over the lock screen when opened by the alarm. */
    private void wake(Intent i) {
        int flags = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON;
        if (i.getBooleanExtra("done", false)) getWindow().addFlags(flags);
        else getWindow().clearFlags(flags);
    }

    @Override
    protected void onStart() {
        super.onStart();
        visible = true;
        if (askedOverlay) {
            askedOverlay = false;
            if (!Settings.canDrawOverlays(this)) toast("Permission not granted, bubble is off");
        }
        boolean want = Timer.prefs(this).getBoolean("bubble", false) && Settings.canDrawOverlays(this);
        loading = true;
        bubble.setChecked(want);
        loading = false;
        if (want) startBubble();
        handler.post(tick);
    }

    @Override
    protected void onStop() {
        visible = false;
        handler.removeCallbacks(tick);
        stopFallback();
        super.onStop();
    }

    private void startBubble() {
        Intent i = new Intent(this, BubbleService.class);
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                Context.class.getMethod("startForegroundService", Intent.class).invoke(this, i);
            } catch (Exception e) {
                toast("Couldn't start the bubble");
            }
        } else {
            startService(i);
        }
    }

    // ---------- layout ----------

    private void build() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF1B1D30, 0xFF0D0F16, 0xFF0D0F16}));
        LinearLayout root = column();
        root.setPadding(px(22), px(18), px(22), px(22));
        root.setFocusableInTouchMode(true);
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));

        TextView title = text("TASK TIMER", 12, 0xFF8F97B0, true);
        title.setLetterSpacing(0.3f);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        task = field(20);
        task.setHint("What are you working on?");
        task.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        task.setImeOptions(EditorInfo.IME_ACTION_DONE);
        task.setSingleLine(true);
        task.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
        root.addView(task, block(14));

        ring = new RingView(this, false);
        int side = Math.min(getResources().getDisplayMetrics().widthPixels - px(44),
                (int) (getResources().getDisplayMetrics().heightPixels * 0.42f));
        side = Math.max(side, px(220));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(side, side);
        rp.gravity = Gravity.CENTER_HORIZONTAL;
        rp.topMargin = px(8);
        root.addView(ring, rp);

        setup = column();
        LinearLayout row = row();
        for (int i = 0; i < PRESETS.length; i++) {
            final int m = PRESETS[i];
            chips[i] = button(m + " min", 14);
            chips[i].setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    hours.setText("0");
                    minutes.setText(String.valueOf(m));
                    hideKeyboard();
                }
            });
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, px(42), 1);
            cp.setMargins(px(4), 0, px(4), 0);
            row.addView(chips[i], cp);
        }
        setup.addView(row);

        LinearLayout custom = row();
        custom.setGravity(Gravity.CENTER);
        hours = number(custom, "h");
        minutes = number(custom, "m");
        setup.addView(custom, block(10));
        root.addView(setup, block(8));

        LinearLayout controls = row();
        reset = button("Reset", 16);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                doReset();
            }
        });
        controls.addView(reset, new LinearLayout.LayoutParams(0, px(58), 1));
        start = button("Start", 18);
        start.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                doToggle();
            }
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, px(58), 2);
        sp.leftMargin = px(12);
        controls.addView(start, sp);
        root.addView(controls, block(18));

        bubble = new Switch(this);
        bubble.setText("Always on top (floating bubble)");
        bubble.setTextColor(0xFFB8BFCC);
        bubble.setTextSize(14);
        bubble.setPadding(px(4), px(10), px(4), px(10));
        bubble.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean on) {
                if (loading) return;
                Timer.prefs(MainActivity.this).edit().putBoolean("bubble", on).apply();
                if (!on) {
                    stopService(new Intent(MainActivity.this, BubbleService.class));
                } else if (Settings.canDrawOverlays(MainActivity.this)) {
                    startBubble();
                } else {
                    askedOverlay = true;
                    toast("Allow \"Display over other apps\" for Task Timer");
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName())));
                }
            }
        });
        root.addView(bubble, block(16));

        warning = text("Notifications are off, so the alarm can't sound in the background. Tap to fix.",
                13, 0xFFFFB547, false);
        warning.setGravity(Gravity.CENTER);
        warning.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            }
        });
        root.addView(warning, block(8));

        setContentView(scroll);
        root.requestFocus();
    }

    private void load() {
        loading = true;
        task.setText(Timer.prefs(this).getString("task", "Focus task"));
        hours.setText(String.valueOf(Timer.prefs(this).getInt("hours", 0)));
        minutes.setText(String.valueOf(Timer.prefs(this).getInt("minutes", 25)));
        loading = false;
        TextWatcher watcher = new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) {
                if (loading) return;
                Timer.prefs(MainActivity.this).edit()
                        .putString("task", task.getText().toString())
                        .putInt("hours", parse(hours))
                        .putInt("minutes", parse(minutes)).apply();
                if (s != task.getText() && Timer.state(MainActivity.this) == Timer.DONE) {
                    stopFallback();
                    Timer.reset(MainActivity.this); // a new duration dismisses the finished timer
                }
                Timer.refresh(MainActivity.this);
                render();
            }
        };
        task.addTextChangedListener(watcher);
        hours.addTextChangedListener(watcher);
        minutes.addTextChangedListener(watcher);
    }

    // ---------- behaviour ----------

    private void doToggle() {
        hideKeyboard();
        if (Timer.state(this) == Timer.DONE) stopFallback();
        if (!Timer.toggle(this)) toast("Enter a duration greater than zero.");
        render();
    }

    private void doReset() {
        hideKeyboard();
        stopFallback();
        Timer.reset(this);
        wake(new Intent());
        render();
    }

    private void render() {
        int s = Timer.state(this);
        String[] captions = {"READY", "RUNNING", "PAUSED", "TIME IS UP"};
        ring.show(s, Timer.progress(this), Timer.format(Timer.remainingMs(this)), captions[s]);
        start.setText(s == Timer.RUNNING ? "Pause" : s == Timer.PAUSED ? "Resume" : s == Timer.DONE ? "Start again" : "Start");
        reset.setText(s == Timer.DONE ? "Dismiss" : "Reset");
        boolean editable = s == Timer.READY || s == Timer.DONE;
        // Restyle only on change, so the press ripple isn't cut off by every refresh.
        String now = s + ":" + parse(hours) + ":" + parse(minutes);
        if (!now.equals(look)) {
            look = now;
            start.setBackground(pill(s == Timer.RUNNING
                    ? new int[]{0xFF343A52, 0xFF2A2F44} : new int[]{0xFF7C6CFF, 0xFF3BB8F0}));
            hours.setEnabled(editable);
            minutes.setEnabled(editable);
            setup.setAlpha(editable ? 1f : 0.35f);
            for (int i = 0; i < chips.length; i++) {
                chips[i].setEnabled(editable);
                boolean on = parse(hours) == 0 && parse(minutes) == PRESETS[i];
                chips[i].setBackground(pill(on ? new int[]{0xFF4B448F, 0xFF4B448F} : new int[]{0xFF1C1F2E, 0xFF1C1F2E}));
            }
        }
        boolean blocked = !notificationsEnabled();
        warning.setVisibility(blocked ? View.VISIBLE : View.GONE);
        if (s == Timer.RUNNING) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (s == Timer.DONE && blocked && fallback == null) {
            Uri u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            fallback = u == null ? null : RingtoneManager.getRingtone(this, u);
            if (fallback != null) {
                fallback.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
                fallback.play();
            }
        }
    }

    private boolean notificationsEnabled() {
        try { // added in Android 7, newer than the build SDK
            return (Boolean) android.app.NotificationManager.class
                    .getMethod("areNotificationsEnabled").invoke(Timer.manager(this));
        } catch (Exception e) {
            return true;
        }
    }

    private void stopFallback() {
        if (fallback != null) fallback.stop();
        fallback = null;
    }

    /** Same shortcuts as the desktop version, for hardware keyboards. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        boolean typing = getCurrentFocus() instanceof EditText;
        int k = e.getKeyCode();
        if ((k == KeyEvent.KEYCODE_SPACE && !typing) || k == KeyEvent.KEYCODE_ESCAPE) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                if (k == KeyEvent.KEYCODE_SPACE) doToggle();
                else doReset();
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    // ---------- helpers ----------

    private int px(int v) {
        return (int) (v * dp + 0.5f);
    }

    private static int parse(EditText e) {
        try {
            return Integer.parseInt(e.getText().toString().trim());
        } catch (NumberFormatException x) {
            return 0;
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private void hideKeyboard() {
        View f = getCurrentFocus();
        if (f == null) return;
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(f.getWindowToken(), 0);
        f.clearFocus();
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams block(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = px(top);
        return p;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private RippleDrawable pill(int[] colors) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors);
        g.setCornerRadius(px(29));
        return new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), g, null);
    }

    private TextView button(String s, int sp) {
        TextView t = text(s, sp, Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setClickable(true);
        t.setFocusable(true);
        t.setBackground(pill(new int[]{0xFF1C1F2E, 0xFF1C1F2E}));
        return t;
    }

    private EditText field(int sp) {
        EditText e = new EditText(this);
        e.setTextSize(sp);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(0xFF6B7288);
        e.setGravity(Gravity.CENTER);
        e.setSelectAllOnFocus(true);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF1C1F2E);
        g.setCornerRadius(px(16));
        g.setStroke(px(1), 0xFF2E3347);
        e.setBackground(g);
        e.setPadding(px(14), px(12), px(14), px(12));
        return e;
    }

    private EditText number(ViewGroup parent, String suffix) {
        EditText e = field(18);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(3)});
        e.setImeOptions(EditorInfo.IME_ACTION_DONE);
        e.setContentDescription(suffix.equals("h") ? "Hours" : "Minutes");
        parent.addView(e, new LinearLayout.LayoutParams(px(84), -2));
        TextView t = text(suffix, 14, 0xFF9CA4B3, false);
        t.setPadding(px(6), 0, px(18), 0);
        parent.addView(t);
        return e;
    }
}
