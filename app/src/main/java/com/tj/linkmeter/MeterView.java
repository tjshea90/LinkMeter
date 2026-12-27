package com.tj.linkmeter;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;

/**
 * One reading: a title, a big value with either signal bars or a battery beside it, and a small line. Three of them stand side by side on Home. Draws
 * with a handful of shapes and no bitmaps, and only redraws when something it shows has actually changed.
 */
final class MeterView extends View {
    private static final float TITLE_SP = 12f;
    private static final float BIG_SP = 24f;
    private static final float SUB_SP = 12f;
    /** The small line gets this many rows of room from the start, so that the usual ones do not move what is below. */
    private static final int ROWS = 2;

    private final TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint small = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    private String title = "";
    private String big = "--";
    private String sub = "";
    private int level = -1;     // 0..4 signal bars; -1 shows all bars dim
    private float frac = -1f;   // 0..1 draws a battery instead of signal bars
    private int color = Ui.GREY;
    /** The small line, broken into rows for the width it was measured with. */
    private StaticLayout rows;

    MeterView(Context c) {
        super(c);
        small.setTextSize(sp(SUB_SP));
        small.setColor(Ui.DIM);
    }

    /** Pass frac >= 0 for a battery, or frac < 0 for signal bars. */
    void set(String t, String b, String s, int lvl, float f, int col) {
        if (t.equals(title) && b.equals(big) && s.equals(sub)
                && lvl == level && f == frac && col == color) {
            return;
        }
        title = t;
        big = b;
        level = lvl;
        frac = f;
        color = col;
        if (!s.equals(sub)) {
            sub = s;
            int before = rowCount();
            if (rows != null) {
                rows = broken(rows.getWidth());
            }
            if (rowCount() != before) {
                requestLayout();
            }
        }
        invalidate();
    }

    private int rowCount() {
        return rows == null ? ROWS : Math.max(ROWS, rows.getLineCount());
    }

    private StaticLayout broken(int width) {
        return StaticLayout.Builder.obtain(sub, 0, sub.length(), small, width).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false)
                .setMaxLines(4).setEllipsize(TextUtils.TruncateAt.END).build();
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private float sp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v,
                getResources().getDisplayMetrics());
    }

    /** Height of one text line at the given size, so large system fonts never clip. */
    private float line(float spSize) {
        p.setTextSize(sp(spSize));
        return p.descent() - p.ascent();
    }

    /** The room at the right that keeps a reading apart from its neighbour. */
    private float gap() {
        return dp(12);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = resolveSize(getSuggestedMinimumWidth(), widthSpec);
        int inner = Math.max(1, (int) (w - gap()));
        if (rows == null || rows.getWidth() != inner) {
            rows = broken(inner);
        }
        p.setTypeface(Look.REGULAR);
        float h = line(TITLE_SP) + line(BIG_SP) + rowCount() * (small.descent() - small.ascent());
        setMeasuredDimension(w, (int) Math.ceil(h + dp(4)));
    }

    @Override
    protected void onDraw(Canvas cv) {
        float w = getWidth() - gap();
        p.setTypeface(Look.REGULAR);
        p.setTextSize(sp(TITLE_SP));
        p.setColor(Ui.DIM);
        float y = -p.ascent();
        float tw = p.measureText(title);
        if (tw > w) {
            p.setTextSize(sp(TITLE_SP) * w / tw);
        }
        cv.drawText(title, 0, y, p);
        p.setTextSize(sp(TITLE_SP));
        float top = y + p.descent();

        // the value, made smaller when it does not fit beside its picture
        float picture = frac >= 0f ? dp(34) : dp(26);
        p.setTypeface(Look.LIGHT);
        p.setTextSize(sp(BIG_SP));
        p.setColor(Ui.FG);
        float base = top - p.ascent();
        float bottom = base + p.descent();
        float room = w - picture - dp(8);
        float bw = p.measureText(big);
        if (bw > room) {
            p.setTextSize(sp(BIG_SP) * Math.max(0.5f, room / bw));
        }
        cv.drawText(big, 0, base, p);

        float right = w;
        if (frac >= 0f) {
            drawBattery(cv, right - picture, right, base);
        } else {
            drawBars(cv, right - picture, base);
        }
        if (rows != null) {
            cv.save();
            cv.translate(0, bottom);
            rows.draw(cv);
            cv.restore();
        }
    }

    private void drawBars(Canvas cv, float left, float base) {
        float barW = dp(5);
        float gap = dp(2);
        float high = dp(20);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 4; i++) {
            float x = left + i * (barW + gap);
            p.setColor(i < level ? color : Look.UNLIT);
            r.set(x, base - high * (i + 1) / 4f, x + barW, base);
            cv.drawRoundRect(r, dp(1), dp(1), p);
        }
    }

    private void drawBattery(Canvas cv, float left, float right, float base) {
        float high = dp(15);
        float top = base - dp(17);
        float line = dp(1.4f);
        right -= dp(4);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(line);
        p.setColor(Look.EDGE);
        r.set(left + line / 2f, top + line / 2f, right - line / 2f, top + high - line / 2f);
        cv.drawRoundRect(r, dp(3.5f), dp(3.5f), p);

        p.setStyle(Paint.Style.FILL);
        float inset = line + dp(1.6f);
        float fillW = (right - left - 2 * inset) * Math.max(0f, Math.min(1f, frac));
        if (fillW > 0f) {
            p.setColor(color);
            r.set(left + inset, top + inset, left + inset + fillW, top + high - inset);
            cv.drawRoundRect(r, dp(1.5f), dp(1.5f), p);
        }
        p.setColor(Look.EDGE);
        r.set(right + dp(1), top + high * 0.32f, right + dp(3), top + high * 0.68f);
        cv.drawRoundRect(r, dp(1), dp(1), p);
    }
}
