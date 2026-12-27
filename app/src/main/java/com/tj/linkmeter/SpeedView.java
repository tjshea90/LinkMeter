package com.tj.linkmeter;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.View;
import java.util.Locale;

/**
 * The speed-test screen: a gauge of fine ticks, a live graph of the test so far,
 * and the three results. It redraws only when a value changes, and the gauge glides
 * to each new value with a few frames of easing (no Animator, so it also works with
 * system animations switched off).
 */
final class SpeedView extends View {
    private static final float START = 135f;
    private static final float SWEEP = 270f;
    private static final int TICKS = 101;
    private static final float[] SCALES = {10f, 25f, 50f, 100f, 200f, 300f, 500f, 1000f, 2000f};

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float target;
    private float shown;
    private float scaleMax = 25f;
    private int phase;
    private double ping;
    private double down;
    private double up;
    private final float[] sv = new float[600];
    private final int[] sph = new int[600];
    private int sn;
    private float[] ring = new float[0];
    private float gcx;
    private float gcy;

    private final Runnable glide = new Runnable() {
        @Override
        public void run() {
            float d = target - shown;
            if (Math.abs(d) < 0.05f) {
                shown = target;
                invalidate();
                return;
            }
            shown += d * 0.25f;
            invalidate();
            postOnAnimation(this);
        }
    };

    SpeedView(Context c) {
        super(c);
    }

    void reset() {
        sn = 0;
        target = 0;
        shown = 0;
        scaleMax = 25f;
        phase = SpeedTest.IDLE;
        ping = 0;
        down = 0;
        up = 0;
        invalidate();
    }

    void addSample(int ph, float v) {
        if (sn < sv.length) {
            sv[sn] = v;
            sph[sn] = ph;
            sn++;
        }
    }

    void setState(int ph, float live, double pingMs, double downMbps, double upMbps) {
        phase = ph;
        ping = pingMs;
        down = downMbps;
        up = upMbps;
        float shownTarget = live;
        if (ph == SpeedTest.DONE) {
            shownTarget = 0;
        }
        target = shownTarget;
        float top = (float) Math.max(live, Math.max(down, up));
        scaleMax = Math.max(scaleMax, niceScale(top * 1.1f));
        removeCallbacks(glide);
        postOnAnimation(glide);
        invalidate();
    }

    private static float niceScale(float v) {
        for (float s : SCALES) {
            if (v <= s) {
                return s;
            }
        }
        return SCALES[SCALES.length - 1];
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(glide);
        super.onDetachedFromWindow();
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private float sp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v,
                getResources().getDisplayMetrics());
    }

    private float gaugeSize(float w) {
        return Math.min(w, dp(320));
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        float g = gaugeSize(w);
        int h = (int) (g * 0.86f + dp(10) + dp(70) + dp(10) + dp(84));
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        float radius = gaugeSize(w) / 2f - dp(6);
        gcx = w / 2f;
        gcy = dp(6) + radius;
        ring = Look.ticks(gcx, gcy, radius, TICKS, START, SWEEP, dp(13), dp(22));
    }

    @Override
    protected void onDraw(Canvas cv) {
        float w = getWidth();
        float g = gaugeSize(w);
        float radius = g / 2f - dp(6);

        // the ticks up to the value are lit
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.BUTT);
        float frac = Math.max(0f, Math.min(1f, shown / scaleMax));
        int lit = frac > 0.002f ? Math.min(TICKS, 1 + Math.round(frac * (TICKS - 1))) : 0;
        p.setStrokeWidth(dp(1.6f));
        p.setColor(Look.UNLIT);
        cv.drawLines(ring, lit * 4, ring.length - lit * 4, p);
        if (lit > 0) {
            p.setStrokeWidth(dp(2.2f));
            p.setColor(Ui.FG);
            cv.drawLines(ring, 0, lit * 4, p);
        }

        // scale labels
        p.setStyle(Paint.Style.FILL);
        p.setTypeface(Look.REGULAR);
        p.setTextSize(sp(11));
        p.setColor(Ui.DIM);
        p.setTextAlign(Paint.Align.CENTER);
        label(cv, "0", START, radius - dp(36));
        label(cv, fmt(scaleMax / 2f), START + SWEEP / 2f, radius - dp(36));
        label(cv, fmt(scaleMax), START + SWEEP, radius - dp(36));

        // centre readout
        p.setTypeface(Look.MEDIUM);
        p.setLetterSpacing(0.08f);
        p.setTextSize(sp(11));
        cv.drawText(phaseName(), gcx, gcy - dp(46), p);
        p.setLetterSpacing(0f);
        p.setColor(Ui.FG);
        p.setTextSize(sp(56));
        p.setTypeface(Look.LIGHT);
        cv.drawText(fmt(shown), gcx, gcy + dp(18), p);
        p.setTypeface(Look.REGULAR);
        p.setColor(Ui.DIM);
        p.setTextSize(sp(14));
        cv.drawText("Mbps", gcx, gcy + dp(46), p);

        // live graph
        float gTop = g * 0.86f + dp(10);
        float gH = dp(70);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Ui.LINE);
        cv.drawRect(0, gTop + gH - dp(1), w, gTop + gH, p);
        if (sn > 1) {
            float max = 1f;
            for (int i = 0; i < sn; i++) {
                max = Math.max(max, sv[i]);
            }
            float left = dp(1);
            float right = w - dp(1);
            float step = (right - left) / Math.max(63, sn - 1);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(2));
            p.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 1; i < sn; i++) {
                p.setColor(sph[i] == SpeedTest.UP ? Ui.ACCENT : Ui.GREEN);
                float x1 = left + (i - 1) * step;
                float x2 = left + i * step;
                float y1 = gTop + gH - dp(8) - (gH - dp(16)) * (sv[i - 1] / max);
                float y2 = gTop + gH - dp(8) - (gH - dp(16)) * (sv[i] / max);
                cv.drawLine(x1, y1, x2, y2, p);
            }
        }

        // results
        float rTop = gTop + gH + dp(10);
        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.LEFT);
        column(cv, 0, rTop, "Ping ms", ping > 0 ? fmt((float) ping) : "--", 0);
        column(cv, w / 3f, rTop, "Download Mbps", down > 0 ? fmt((float) down) : "--", Ui.GREEN);
        column(cv, w * 2f / 3f, rTop, "Upload Mbps", up > 0 ? fmt((float) up) : "--", Ui.ACCENT);
    }

    private void label(Canvas cv, String s, float deg, float rad) {
        double a = Math.toRadians(deg);
        cv.drawText(s, gcx + (float) Math.cos(a) * rad, gcy + (float) Math.sin(a) * rad + dp(4), p);
    }

    /** One result; dot: the colour its line has in the graph, 0 for the one that has no line. */
    private void column(Canvas cv, float left, float top, String name, String value, int dot) {
        float x = left;
        if (dot != 0) {
            p.setColor(dot);
            cv.drawCircle(left + dp(3), top + dp(12), dp(3), p);
            x += dp(12);
        }
        p.setTypeface(Look.REGULAR);
        p.setColor(Ui.DIM);
        p.setTextSize(sp(12));
        cv.drawText(name, x, top + dp(16), p);
        p.setColor(Ui.FG);
        p.setTextSize(sp(28));
        p.setTypeface(Look.LIGHT);
        cv.drawText(value, left, top + dp(56), p);
        p.setTypeface(Look.REGULAR);
    }

    private String phaseName() {
        switch (phase) {
            case SpeedTest.PING:
                return "PING";
            case SpeedTest.DOWN:
                return "DOWNLOAD";
            case SpeedTest.UP:
                return "UPLOAD";
            case SpeedTest.DONE:
                return "DONE";
            case SpeedTest.ERROR:
                return "ERROR";
            default:
                return "READY";
        }
    }

    private static String fmt(float v) {
        return v < 10f ? String.format(Locale.US, "%.1f", v) : String.format(Locale.US, "%.0f", v);
    }
}
