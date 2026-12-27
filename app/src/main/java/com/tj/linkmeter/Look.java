package com.tj.linkmeter;

import android.R.attr;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.widget.Switch;

/**
 * How the "Instrument" look (round 73) draws its few shapes: a fine line instead of a box around a group, an outlined pill for a button, a line under the
 * choice that is on, a dot for a state, a switch in black and white. {@link Ui} puts them on its pieces; nothing here knows what any of them is for. Only
 * flat shapes: no shadow, no blur, no picture, no animation of its own.
 */
final class Look {
    /** The outline of a button and of a switch that is off. */
    static final int EDGE = 0xFF62676A;
    /** The same around something that cannot be pressed now. */
    private static final int EDGE_OFF = 0xFF2E3234;
    /** The part of a ring, a meter or a row of bars that is not lit. */
    static final int UNLIT = 0xFF3A3E40;

    /** A chosen line of a list. */
    static final int CHOSEN = 0xFF2A2F31;
    /** The floating cards' background: nearly solid, so they can be read over any app. */
    static final int FLOAT = 0xF50C0E0F;
    /** My own messages, and one that was not sent. (The other side's are an outline.) */
    static final int BUBBLE_ME = 0xFF2C3033;
    static final int BUBBLE_FAILED = 0xFF6B2D27;

    static final Typeface REGULAR = Typeface.DEFAULT;
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    /** For big numbers and states. (An Android without it shows them in the regular weight.) */
    static final Typeface LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);

    private static final int[] DISABLED = {-attr.state_enabled};
    private static final int[] CHECKED = {attr.state_checked};
    private static final int[] ANY = {};

    private Look() {}

    /** One colour while a thing can be used and another while it cannot. */
    static ColorStateList orOff(int color, int off) {
        return new ColorStateList(new int[][] {DISABLED, ANY}, new int[] {off, color});
    }

    /**
     * A button: a pill with a little room around it so neighbours do not touch. fill 0: an outline in the edge's colour only. A filled one that cannot be
     * pressed now becomes an outline, so it never looks like the thing to press.
     */
    static Drawable pill(Context c, int fill, int edge) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(Ui.dp(c, 24));
        g.setColor(orOff(fill, 0));
        g.setStroke(Math.max(1, Ui.dp(c, 1)), orOff(edge, EDGE_OFF));
        return new InsetDrawable(g, Ui.dp(c, 3));
    }

    /** A shape with a fine edge: a round picture, a small button of words, a message bubble. fill 0: the edge only. */
    static GradientDrawable outlined(Context c, int fill, int edge, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(radiusPx);
        g.setColor(fill);
        g.setStroke(Math.max(1, Ui.dp(c, 1)), edge);
        return g;
    }

    /** One of a row of choices: a line under it, strong under the one that is on. */
    static Drawable underline(Context c, boolean on) {
        int in = Ui.dp(c, 3);
        return new Line(on ? Ui.FG : Ui.LINE, on ? Ui.dp(c, 2) : Math.max(1, Ui.dp(c, 1)), true, in, Ui.dp(c, 4));
    }

    /** The fine line above a group of things. */
    static Drawable hairline(Context c) {
        return new Line(Ui.LINE, Math.max(1, Ui.dp(c, 1)), false, 0, 0);
    }

    /** The dot in front of a state. */
    static Drawable dot(Context c, int color) {
        return new Dot(color, Ui.dp(c, 7));
    }

    /** The switch: a white track with a black knob when on, an outline with a grey knob when off. The widget and its behaviour stay Android's. */
    static void dress(Switch sw) {
        Context c = sw.getContext();
        int h = Ui.dp(c, 28);
        int w = Ui.dp(c, 50);
        sw.setTrackTintList(null);
        sw.setThumbTintList(null);
        StateListDrawable track = new StateListDrawable();
        track.addState(new int[] {attr.state_checked, -attr.state_enabled}, track(c, w, h, Ui.GREY, 0));
        track.addState(CHECKED, track(c, w, h, Ui.FG, 0));
        track.addState(DISABLED, track(c, w, h, 0, EDGE_OFF));
        track.addState(ANY, track(c, w, h, 0, Ui.GREY));
        StateListDrawable thumb = new StateListDrawable();
        thumb.addState(CHECKED, knob(h, Ui.BG, Ui.dp(c, 4)));
        thumb.addState(DISABLED, knob(h, EDGE_OFF, Ui.dp(c, 6)));
        thumb.addState(ANY, knob(h, Ui.DIM, Ui.dp(c, 6)));
        sw.setTrackDrawable(track);
        sw.setThumbDrawable(thumb);
        sw.setSwitchMinWidth(w);
        sw.setThumbTextPadding(0);
        sw.setSplitTrack(false);
    }

    private static Drawable track(Context c, int w, int h, int fill, int edge) {
        GradientDrawable g = new GradientDrawable();
        g.setSize(w, h);
        g.setCornerRadius(h / 2f);
        g.setColor(fill);
        if (edge != 0) {
            g.setStroke(Math.max(1, Math.round(1.4f * c.getResources().getDisplayMetrics().density)), edge);
        }
        return g;
    }

    private static Drawable knob(int size, int color, int inset) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setSize(size - 2 * inset, size - 2 * inset);
        g.setColor(color);
        LayerDrawable l = new LayerDrawable(new Drawable[] {g}); // (an InsetDrawable would add its insets to the size Android gives the knob)
        l.setLayerInset(0, inset, inset, inset, inset);
        return l;
    }

    /**
     * The fine ticks of a ring, as {@link Canvas#drawLines} takes them: n of them from {@code from} degrees over {@code sweep} degrees, each from radius r
     * inwards; every tenth is {@code tens} long, the others {@code len}. All ticks are drawn with two calls (the lit ones, the others).
     */
    static float[] ticks(float cx, float cy, float r, int n, float from, float sweep, float len, float tens) {
        float[] xy = new float[n * 4];
        boolean open = sweep < 360f;
        for (int i = 0; i < n; i++) {
            double a = Math.toRadians(from + sweep * i / (open ? n - 1 : n));
            float in = r - (open && i % 10 == 0 ? tens : len);
            float cos = (float) Math.cos(a);
            float sin = (float) Math.sin(a);
            xy[i * 4] = cx + r * cos;
            xy[i * 4 + 1] = cy + r * sin;
            xy[i * 4 + 2] = cx + in * cos;
            xy[i * 4 + 3] = cy + in * sin;
        }
        return xy;
    }

    /** What never changes once it is made: no alpha, no filter. */
    private abstract static class Flat extends Drawable {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        @Override
        public void setAlpha(int alpha) {
            p.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter f) {
            p.setColorFilter(f);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** A straight line along the top or the bottom edge. */
    private static final class Line extends Flat {
        private final int thick;
        private final boolean bottom;
        private final int side;
        private final int up;

        Line(int color, int thick, boolean bottom, int side, int up) {
            p.setColor(color);
            this.thick = thick;
            this.bottom = bottom;
            this.side = side;
            this.up = up;
        }

        @Override
        public void draw(Canvas cv) {
            Rect b = getBounds();
            int top = bottom ? b.bottom - up - thick : b.top;
            cv.drawRect(b.left + side, top, b.right - side, top + thick, p);
        }
    }

    /**
     * A dot at the left edge, in the middle of the height. Drawn as a rounded square whose corners are a hair short of half its side: Android 10's drawing has
     * one little graphics program for circles and one for rounded shapes, each has to be ready before the first picture of a start can be shown, and the
     * outlined buttons need the second one anyway. (Measured on simulated tablets: a real circle here made every cold start about 20 ms slower.)
     */
    private static final class Dot extends Flat {
        private final int size;

        Dot(int color, int size) {
            p.setColor(color);
            this.size = size;
        }

        @Override
        public void draw(Canvas cv) {
            Rect b = getBounds();
            float top = b.exactCenterY() - size / 2f;
            cv.drawRoundRect(b.left, top, b.left + size, top + size, size * 0.49f, size * 0.49f, p);
        }
    }
}
