package com.tj.linkmeter;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.View;

/**
 * Tablet only: the ring at the top of Home (the "Instrument" look, round 73): the phone's hotspot in one word, inside a ring of fine ticks. It only draws what
 * Home tells it ({@link HomeTab}), which is what the Switches card says in words; it asks nothing, decides nothing and has no animation. It draws again only
 * when something it shows has changed.
 */
final class HotspotDial extends View {
    private static final int TICKS = 72;

    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float[] ring = new float[0];
    private String word = "";
    private String under = "";
    private int lit;
    private int color = Ui.FG;
    private boolean live;

    HotspotDial(Context c) {
        super(c);
        text.setTextAlign(Paint.Align.CENTER);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); // the Switches card says the same in words
    }

    /** @param part how much of the ring is lit, 0 to 1; @param isLive false for something the phone said before it stopped answering: shown, but not lit */
    void set(String theWord, String theUnder, float part, int theColor, boolean isLive) {
        int n = isLive ? Math.round(part * TICKS) : 0;
        if (theWord.equals(word) && theUnder.equals(under) && n == lit && theColor == color && isLive == live) {
            return;
        }
        word = theWord;
        under = theUnder;
        lit = n;
        color = theColor;
        live = isLive;
        invalidate();
    }

    /** Smaller on a low screen (the tablet held sideways), so that the buttons under it stay in sight. */
    private float size() {
        return getResources().getConfiguration().screenHeightDp < 640 ? 0.78f : 1f;
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v * size(), getResources().getDisplayMetrics());
    }

    private float sp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v * size(), getResources().getDisplayMetrics());
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), (int) dp(204));
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        ring = Look.ticks(w / 2f, h / 2f, h / 2f - dp(1), TICKS, -90f, 360f, dp(11), dp(11));
    }

    @Override
    protected void onDraw(Canvas cv) {
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        tick.setColor(Look.UNLIT);
        tick.setStrokeWidth(dp(1.6f));
        cv.drawLines(ring, lit * 4, ring.length - lit * 4, tick);
        if (lit > 0) {
            tick.setColor(color);
            tick.setStrokeWidth(dp(2.2f));
            cv.drawLines(ring, 0, lit * 4, tick);
        }
        float room = getHeight() - dp(56);
        line(cv, "HOTSPOT", Look.MEDIUM, 10.5f, 0.08f, Ui.DIM, cx, cy - dp(34), room);
        line(cv, word, Look.LIGHT, 38, 0, live ? Ui.FG : Ui.DIM, cx, cy + dp(13), room);
        line(cv, under, Look.REGULAR, 12.5f, 0, Ui.DIM, cx, cy + dp(41), room);
    }

    private void line(Canvas cv, String s, android.graphics.Typeface face, float size, float spacing, int ink, float x, float y, float room) {
        text.setTypeface(face);
        text.setLetterSpacing(spacing);
        text.setColor(ink);
        text.setTextSize(sp(size));
        float w = text.measureText(s);
        if (w > room) {
            text.setTextSize(sp(size) * room / w);
        }
        cv.drawText(s, x, y, text);
    }
}
