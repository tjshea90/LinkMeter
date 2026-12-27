package com.tj.linkmeter;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Round 72: the pieces the design pictures are drawn with. Only Android's own views and flat shapes (no shadow, no blur, no picture), so what is drawn can be built as it is. */
class DesignKit {
    static final int M = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int W = ViewGroup.LayoutParams.WRAP_CONTENT;
    final Context c;

    DesignKit(Context c) {
        this.c = c;
    }

    int dp(float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static Typeface face(String family, int style) {
        return Typeface.create(family, style);
    }

    TextView t(String s, float sp, int color, Typeface f) {
        TextView v = new TextView(c);
        v.setText(s);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setTypeface(f);
        v.setIncludeFontPadding(false);
        return v;
    }

    TextView spaced(TextView v, float em) {
        v.setLetterSpacing(em);
        return v;
    }

    LinearLayout col() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout row() {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    LinearLayout.LayoutParams lp(int w, int h, float left, float top, float right, float bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return p;
    }

    LinearLayout.LayoutParams top(float top) {
        return lp(M, W, 0, top, 0, 0);
    }

    LinearLayout.LayoutParams share(float weight, int h) {
        return new LinearLayout.LayoutParams(0, h, weight);
    }

    View space(float weight) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, 1, weight));
        return v;
    }

    View fill() {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, 0, 1f));
        return v;
    }

    View line(int color, float thick) {
        View v = new View(c);
        v.setBackgroundColor(color);
        v.setLayoutParams(new LinearLayout.LayoutParams(M, Math.max(1, dp(thick))));
        return v;
    }

    static GradientDrawable shape(int fill, float radius, int stroke, int strokePx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius);
        if (stroke != 0) {
            g.setStroke(strokePx, stroke);
        }
        return g;
    }

    TextView pill(String s, float sp, Typeface f, int fill, int color, float radius, int stroke, float height) {
        TextView b = t(s, sp, color, f);
        b.setGravity(Gravity.CENTER);
        b.setBackground(shape(fill, dp(radius), stroke, Math.max(1, dp(1))));
        b.setMinHeight(dp(height));
        b.setPadding(dp(18), 0, dp(18), 0);
        return b;
    }

    FrameLayout page(int bg, View content, View bar) {
        LinearLayout l = col();
        l.addView(content, new LinearLayout.LayoutParams(M, 0, 1f));
        l.addView(bar);
        FrameLayout f = new FrameLayout(c);
        f.setBackgroundColor(bg);
        f.addView(l, new FrameLayout.LayoutParams(M, M));
        return f;
    }

    /** Draws an app icon. */
    static final class Pen implements Icons.Pen {
        Canvas cv;
        final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path path = new Path();

        Pen() {
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
        }

        void set(int color, float width) {
            stroke.setColor(color);
            stroke.setStrokeWidth(width);
            fill.setColor(color);
        }

        @Override
        public void line(float x1, float y1, float x2, float y2) {
            cv.drawLine(x1, y1, x2, y2, stroke);
        }

        @Override
        public void circle(float cx, float cy, float r) {
            cv.drawCircle(cx, cy, r, stroke);
        }

        @Override
        public void dot(float cx, float cy, float r) {
            cv.drawCircle(cx, cy, r, fill);
        }

        @Override
        public void rrect(float l, float t, float r, float b, float rx) {
            rect.set(l, t, r, b);
            cv.drawRoundRect(rect, rx, rx, stroke);
        }

        @Override
        public void arc(float l, float t, float r, float b, float start, float sweep) {
            rect.set(l, t, r, b);
            cv.drawArc(rect, start, sweep, false, stroke);
        }

        @Override
        public void poly(float[] xy, boolean closed, boolean filled) {
            path.reset();
            path.moveTo(xy[0], xy[1]);
            for (int i = 2; i < xy.length; i += 2) {
                path.lineTo(xy[i], xy[i + 1]);
            }
            if (closed) {
                path.close();
            }
            cv.drawPath(path, filled ? fill : stroke);
        }
    }

    interface Draw {
        void on(Canvas cv, float w, float h, Pen pen);
    }

    /** A view that is one drawing. */
    View draw(float wDp, float hDp, Draw d) {
        final Pen pen = new Pen();
        View v = new View(c) {
            @Override
            protected void onDraw(Canvas cv) {
                pen.cv = cv;
                d.on(cv, getWidth(), getHeight(), pen);
            }
        };
        v.setLayoutParams(new LinearLayout.LayoutParams(wDp < 0 ? M : dp(wDp), hDp < 0 ? M : dp(hDp)));
        return v;
    }

    View icon(Icons.Kind k, float sizeDp, int color, float strokeDp) {
        return draw(sizeDp, sizeDp, (cv, w, h, p) -> {
            p.set(color, strokeDp * c.getResources().getDisplayMetrics().density);
            Icons.draw(k, p, w / 2, h / 2, w * 0.42f);
        });
    }

    View dot(float sizeDp, int color) {
        return draw(sizeDp, sizeDp, (cv, w, h, p) -> {
            p.set(color, 1);
            cv.drawCircle(w / 2, h / 2, w / 2, p.fill);
        });
    }

    /** Signal bars: level of 4. */
    View bars(float wDp, float hDp, int level, int on, int off, float roundDp) {
        return draw(wDp, hDp, (cv, w, h, p) -> {
            float gap = w * 0.12f;
            float bw = (w - 3 * gap) / 4;
            float r = dp(roundDp);
            for (int i = 0; i < 4; i++) {
                float bh = h * (0.34f + 0.22f * i);
                p.fill.setColor(i < level ? on : off);
                cv.drawRoundRect(i * (bw + gap), h - bh, i * (bw + gap) + bw, h, r, r, p.fill);
            }
        });
    }

    /** A level as a thin line: filled part and rest. */
    View level(float hDp, float part, int on, int off) {
        return draw(-1, hDp, (cv, w, h, p) -> {
            p.fill.setColor(off);
            cv.drawRoundRect(0, 0, w, h, h / 2, h / 2, p.fill);
            p.fill.setColor(on);
            cv.drawRoundRect(0, 0, Math.max(h, w * part), h, h / 2, h / 2, p.fill);
        });
    }

    /** The bottom bar's nine screens, in the app's own order. */
    static final Icons.Kind[] TABS = {Icons.Kind.HOUSE, Icons.Kind.GAUGE, Icons.Kind.BARS, Icons.Kind.PHONE, Icons.Kind.SCREEN, Icons.Kind.FOLDER, Icons.Kind.HANDSET,
        Icons.Kind.CHAT, Icons.Kind.GEAR};
    static final String[] NAMES = {"Home", "Speed", "Signal", "Phone", "Screen", "Files", "Calls", "Texts", "Settings"};

    /** Made-up conversations: name, last words, when, unread. */
    static final String[][] TEXTS = {{"Alex Rivera", "Let me know if 7 still works for you?", "2:58 AM", "1"}, {"Mom", "Great! Love you. Call me when you get a chance", "2:30 AM", "1"},
        {"Sam Patel", "Perfect, thanks", "Yesterday", ""}, {"Jordan, Priya, Chris", "Count me in", "Yesterday", ""}, {"Verizon", "Your bill is ready", "Wed", ""},
        {"Dr. Chen\u2019s Office", "See you Thursday at 10", "Wed", ""}, {"22395", "Your verification code expires in 10 minutes", "Mon", ""},
        {"Taylor Brooks", "Did you see the game last night?", "Dec 18", ""}, {"(555) 333-4444", "I can come on Friday at 3", "Dec 15", ""}};

    static String initials(String n) {
        String[] w = n.split("[ ,]+");
        if (!Character.isLetter(n.charAt(0))) {
            return "#";
        }
        return w.length > 1 ? "" + w[0].charAt(0) + w[1].charAt(0) : "" + w[0].charAt(0);
    }

    /** A view of a set size inside a cell that is as wide as its neighbours. */
    View held(View v) {
        LinearLayout r = row();
        r.addView(v);
        return r;
    }

    TextView one(TextView v) {
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return v;
    }
}
