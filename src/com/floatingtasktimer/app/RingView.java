package com.floatingtasktimer.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.view.View;

/** The progress ring, used large in the app and small as the floating bubble. */
final class RingView extends View {
    private final boolean compact;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private float progress;
    private int state;
    private String time = "25:00", caption = "READY";

    RingView(Context c, boolean compact) {
        super(c);
        this.compact = compact;
    }

    void show(int state, float progress, String time, String caption) {
        this.state = state;
        this.progress = progress;
        this.time = time;
        this.caption = caption;
        setContentDescription(caption + " " + time);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float size = Math.min(getWidth(), getHeight());
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float stroke = size * (compact ? 0.08f : 0.045f);
        float r = size / 2f - stroke * (compact ? 0.9f : 2.2f);
        box.set(cx - r, cy - r, cx + r, cy + r);

        int from = state == Timer.PAUSED ? 0xFFFFB547 : state == Timer.DONE ? 0xFF34D399 : 0xFF8B7CFF;
        int to = state == Timer.PAUSED ? 0xFFFF7A59 : state == Timer.DONE ? 0xFF22D3EE : 0xFF38E1FF;

        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        if (compact) {
            p.setColor(0xF0131620);
            canvas.drawCircle(cx, cy, size / 2f - 1, p);
        } else {
            // minute marks
            p.setColor(0x33FFFFFF);
            for (int i = 0; i < 60; i++) {
                double a = Math.PI * 2 * i / 60;
                float d = r - stroke * 2f;
                canvas.drawCircle(cx + (float) Math.sin(a) * d, cy - (float) Math.cos(a) * d,
                        size * (i % 5 == 0 ? 0.006f : 0.003f), p);
            }
        }

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(stroke);
        p.setColor(0xFF222636);
        canvas.drawCircle(cx, cy, r, p);

        float sweep = state == Timer.DONE ? 360 : 360 * progress;
        if (sweep > 0) {
            SweepGradient g = new SweepGradient(cx, cy, new int[]{from, to, from}, null);
            Matrix m = new Matrix();
            m.setRotate(-90, cx, cy);
            g.setLocalMatrix(m);
            p.setShader(g);
            if (!compact) { // soft glow
                float pulse = state == Timer.DONE
                        ? 1f + 0.8f * (float) Math.abs(Math.sin(System.currentTimeMillis() / 350.0)) : 1f;
                for (int i = 3; i >= 1; i--) {
                    p.setAlpha(22);
                    p.setStrokeWidth(stroke * (1 + i * 0.7f * pulse));
                    canvas.drawArc(box, -90, sweep, false, p);
                }
            }
            p.setAlpha(255);
            p.setStrokeWidth(stroke);
            canvas.drawArc(box, -90, sweep, false, p);
            p.setShader(null);
        }

        if (!compact) {
            double a = Math.toRadians(sweep);
            float x = cx + (float) Math.sin(a) * r, y = cy - (float) Math.cos(a) * r;
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFFFFF);
            canvas.drawCircle(x, y, stroke * 0.62f, p);
        }

        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF);
        p.setTextAlign(Paint.Align.CENTER);
        p.setFontFeatureSettings("tnum");
        p.setTypeface(Typeface.create(compact ? "sans-serif-medium" : "sans-serif-thin", Typeface.NORMAL));
        float textSize = size * (compact ? 0.26f : 0.23f);
        p.setTextSize(textSize);
        float max = r * (compact ? 1.55f : 1.45f);
        float w = p.measureText(time);
        if (w > max) p.setTextSize(textSize * max / w);
        float baseline = cy - (p.ascent() + p.descent()) / 2f;
        canvas.drawText(time, cx, baseline, p);

        if (!compact) {
            p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            p.setTextSize(size * 0.038f);
            p.setLetterSpacing(0.25f);
            p.setColor(from);
            canvas.drawText(caption, cx, cy + size * 0.18f, p);
            p.setLetterSpacing(0f);
            if (state == Timer.DONE) postInvalidateDelayed(32);
        }
    }
}
