package com.tj.linkmeter;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Direction 1, "Instrument": black, white type, hairlines instead of boxes, one ring. Colour only says that something is live. */
final class DesignLine extends DesignKit {
    private static final int BG = 0xFF0A0B0C;
    private static final int INK = 0xFFF3F4F2;
    private static final int SOFT = 0xFF9A9D9C;
    private static final int LINE = 0xFF25282A;
    private static final int OFF = 0xFF3A3E40;
    private static final int LIVE = 0xFF7FE0B5;
    private static final int WAIT = 0xFFF0C36A;
    private static final Typeface REG = face("sans-serif", 0);
    private static final Typeface MED = face("sans-serif-medium", 0);
    private static final Typeface LIGHT = face("sans-serif-light", 0);

    DesignLine(Context c) {
        super(c);
    }

    private TextView small(String s) {
        return spaced(t(s, 10.5f, SOFT, MED), 0.08f);
    }

    private View bar(int on) {
        LinearLayout l = col();
        l.addView(line(LINE, 1));
        LinearLayout r = row();
        for (int i = 0; i < TABS.length; i++) {
            LinearLayout b = col();
            b.setGravity(Gravity.CENTER_HORIZONTAL);
            View mark = new View(c);
            mark.setBackgroundColor(i == on ? INK : 0);
            b.addView(mark, lp(dp(22), dp(2), 0, 0, 0, 0));
            b.addView(icon(TABS[i], 25, i == on ? INK : SOFT, 1.5f), lp(dp(25), dp(25), 0, 9, 0, 0));
            b.addView(t(NAMES[i], 8.8f, i == on ? INK : SOFT, i == on ? MED : REG), lp(W, W, 0, 5, 0, 9));
            r.addView(b, share(1, W));
        }
        l.addView(r);
        return l;
    }

    private View head(String title, String state, int lamp) {
        LinearLayout r = row();
        r.addView(t(title, 17, INK, MED), share(1, W));
        r.addView(dot(7, lamp), lp(dp(7), dp(7), 0, 0, 8, 0));
        r.addView(t(state, 12.5f, INK, REG));
        r.setMinimumHeight(dp(56));
        return r;
    }

    /** The ring: sixty fine ticks; as many are lit as the thing has got on. */
    private View ring(final float part, final int color, final int state) {
        return draw(218, 218, (cv, w, h, p) -> {
            float r = w / 2;
            for (int i = 0; i < 72; i++) {
                double a = Math.toRadians(i * 5 - 90);
                boolean lit = i < Math.round(part * 72);
                p.set(lit ? color : OFF, dp(lit ? 2.2f : 1.6f));
                p.stroke.setStrokeCap(Paint.Cap.BUTT);
                float r1 = r - dp(1);
                float r2 = r - dp(lit ? 13 : 10);
                cv.drawLine((float) (r + r1 * Math.cos(a)), (float) (r + r1 * Math.sin(a)), (float) (r + r2 * Math.cos(a)), (float) (r + r2 * Math.sin(a)), p.stroke);
            }
            p.stroke.setStrokeCap(Paint.Cap.ROUND);
        });
    }

    private View dial(String word, String under, float part, int color) {
        FrameLayout f = new FrameLayout(c);
        f.addView(ring(part, color, 0), new FrameLayout.LayoutParams(dp(218), dp(218), Gravity.CENTER));
        LinearLayout in = col();
        in.setGravity(Gravity.CENTER_HORIZONTAL);
        in.addView(small("HOTSPOT"), lp(W, W, 0, 0, 0, 0));
        in.addView(t(word, 40, INK, LIGHT), lp(W, W, 0, 8, 0, 0));
        in.addView(t(under, 12.5f, SOFT, REG), lp(W, W, 0, 8, 0, 0));
        f.addView(in, new FrameLayout.LayoutParams(W, W, Gravity.CENTER));
        return f;
    }

    private View number(String name, View value, String under) {
        LinearLayout l = col();
        l.addView(small(name));
        LinearLayout v = row();
        v.setGravity(Gravity.BOTTOM);
        v.addView(value);
        l.addView(v, lp(M, dp(33), 0, 9, 0, 0));
        l.addView(t(under, 12, SOFT, REG), lp(W, W, 0, 9, 0, 0));
        return l;
    }

    private View big(String s, String unit) {
        LinearLayout r = new LinearLayout(c);
        r.setBaselineAligned(true);
        r.addView(t(s, 27, INK, LIGHT));
        r.addView(t(unit, 14, SOFT, REG), lp(W, W, 3, 0, 0, 0));
        return r;
    }

    private View sw(final boolean on) {
        return draw(46, 26, (cv, w, h, p) -> {
            float r = h / 2;
            if (on) {
                p.fill.setColor(INK);
                cv.drawRoundRect(0, 0, w, h, r, r, p.fill);
                p.fill.setColor(BG);
                cv.drawCircle(w - r, r, r - dp(4), p.fill);
            } else {
                p.set(SOFT, dp(1.4f));
                cv.drawRoundRect(dp(1), dp(1), w - dp(1), h - dp(1), r, r, p.stroke);
                cv.drawCircle(r, r, r - dp(6), p.fill);
            }
        });
    }

    private View line(String name, String say, View right) {
        LinearLayout r = row();
        LinearLayout x = col();
        x.addView(t(name, 15.5f, INK, REG));
        if (!say.isEmpty()) {
            x.addView(t(say, 12, SOFT, REG), lp(W, W, 0, 4, 12, 0));
        }
        r.addView(x, share(1, W));
        r.addView(right);
        r.setMinimumHeight(dp(63));
        return r;
    }

    private View words(String... s) {
        LinearLayout r = row();
        for (int i = 0; i < s.length; i++) {
            if (i > 0) {
                View v = new View(c);
                v.setBackgroundColor(LINE);
                r.addView(v, new LinearLayout.LayoutParams(dp(1), dp(22)));
            }
            TextView b = t(s[i], 14, INK, MED);
            b.setGravity(Gravity.CENTER);
            r.addView(b, share(1, dp(52)));
        }
        return r;
    }

    View home(int state) {
        LinearLayout l = col();
        l.setPadding(dp(24), 0, dp(24), 0);
        boolean on = state == 2;
        l.addView(head("LinkMeter", on ? "On the hotspot" : "Bluetooth", on ? LIVE : INK));
        l.addView(fill());
        l.addView(state == 0 ? dial("Off", "phone in airplane mode", 0, INK) : state == 1 ? dial("Starting", "9 seconds", 0.42f, WAIT) : dial("On", "tablet joined", 1f, LIVE),
                lp(M, dp(222), 0, 0, 0, 0));
        l.addView(fill());
        if (state == 0) {
            l.addView(pill("Turn on", 16, MED, INK, BG, 28, 0, 56), lp(dp(232), dp(56), 0, 0, 0, 0));
        } else if (state == 1) {
            l.addView(pill("Stop", 16, MED, 0, INK, 28, SOFT, 56), lp(dp(232), dp(56), 0, 0, 0, 0));
        } else {
            l.addView(pill("Turn off", 16, MED, 0, INK, 28, SOFT, 56), lp(dp(232), dp(56), 0, 0, 0, 0));
        }
        ((LinearLayout.LayoutParams) l.getChildAt(l.getChildCount() - 1).getLayoutParams()).gravity = Gravity.CENTER_HORIZONTAL;
        if (state == 1) {
            TextView s = t("Phone: airplane mode ended, hotspot starting\nTablet: looking for it", 13, SOFT, REG);
            s.setGravity(Gravity.CENTER);
            s.setLineSpacing(0, 1.35f);
            l.addView(s, top(18));
        }
        l.addView(fill());
        l.addView(line(LINE, 1));
        LinearLayout n = row();
        n.setGravity(Gravity.TOP);
        n.addView(number("BATTERY", big("76", "%"), on ? "30\u00B0C" : "26\u00B0C"), share(1, W));
        n.addView(number("SIGNAL", on ? bars(36, 25, 2, INK, OFF, 1) : big("\u2013", ""), on ? "5G UW, fair" : "radio off"), share(1, W));
        n.addView(number("TABLET LINK", on ? bars(36, 25, 4, INK, OFF, 1) : big("\u2013", ""), on ? "excellent" : "not joined"), share(1, W));
        l.addView(n, lp(M, W, 0, 18, 0, 18));
        l.addView(line(LINE, 1));
        l.addView(line("WARP", on ? "Connected, for the phone and Fast Wi-Fi" : "1.1.1.1 on the phone", sw(on)));
        l.addView(line(LINE, 1));
        l.addView(line("Fast Wi-Fi", "Full speed, through LinkMeter on the phone", sw(on)));
        l.addView(line(LINE, 1));
        l.addView(words("Sleep screen", "Standby", "More"));
        return page(BG, l, bar(0));
    }

    private View slider(float part) {
        return draw(-1, 28, (cv, w, h, p) -> {
            float y = h / 2;
            p.set(OFF, dp(2));
            cv.drawLine(0, y, w, y, p.stroke);
            p.set(INK, dp(2));
            cv.drawLine(0, y, w * part, y, p.stroke);
            cv.drawCircle(w * part, y, dp(8), p.fill);
        });
    }

    private View choice(int on, String... s) {
        LinearLayout r = row();
        for (int i = 0; i < s.length; i++) {
            LinearLayout b = col();
            b.setGravity(Gravity.CENTER_HORIZONTAL);
            b.addView(t(s[i], 14, i == on ? INK : SOFT, i == on ? MED : REG), lp(W, W, 0, 10, 0, 7));
            View u = new View(c);
            u.setBackgroundColor(i == on ? INK : 0);
            b.addView(u, lp(M, dp(2), 0, 0, 0, 0));
            r.addView(b, lp(W, W, i == 0 ? 0 : 22, 0, 0, 0));
        }
        return r;
    }

    private View volume(String name, float part, String v) {
        LinearLayout r = row();
        r.addView(t(name, 15.5f, INK, REG), lp(dp(74), W, 0, 0, 0, 0));
        r.addView(slider(part), share(1, dp(28)));
        TextView n = t(v, 15.5f, SOFT, REG);
        n.setGravity(Gravity.END);
        r.addView(n, lp(dp(44), W, 0, 0, 0, 0));
        r.setMinimumHeight(dp(56));
        return r;
    }

    View phone() {
        LinearLayout l = col();
        l.setPadding(dp(24), 0, dp(24), 0);
        l.addView(head("Phone", "On the hotspot", LIVE));
        l.addView(small("HEADSET VOLUME"), top(14));
        l.addView(volume("Media", 0.6f, "9"), top(6));
        l.addView(line(LINE, 1));
        l.addView(volume("Calls", 0.7f, "7"));
        l.addView(small("BATTERY"), top(26));
        l.addView(line("LinkMeter's saver", "Quiet background while the tablet is connected", choice(0, "Automatic", "Off")), top(4));
        l.addView(line(LINE, 1));
        l.addView(line("Android's Battery saver", "Kept off while the hotspot is on", t("Off", 15, SOFT, REG)));
        l.addView(small("RADIOS"), top(26));
        l.addView(line("Wi-Fi", "The phone's own", sw(false)), top(2));
        l.addView(line(LINE, 1));
        l.addView(line("Location", "", sw(false)));
        l.addView(line(LINE, 1));
        l.addView(line("WARP", "1.1.1.1 is on", sw(true)));
        l.addView(small("POWER"), top(26));
        l.addView(line("Restart", "Someone has to unlock the phone afterwards", t("\u203A", 22, SOFT, LIGHT)), top(2));
        l.addView(line(LINE, 1));
        l.addView(line("Power off", "", t("\u203A", 22, SOFT, LIGHT)));
        return page(BG, l, bar(3));
    }

    View texts() {
        LinearLayout l = col();
        l.setPadding(dp(24), 0, dp(24), 0);
        LinearLayout h = row();
        h.setMinimumHeight(dp(56));
        h.addView(t("Texts", 17, INK, MED), share(1, W));
        h.addView(icon(Icons.Kind.SEARCH, 23, INK, 1.6f));
        h.addView(icon(Icons.Kind.PLUS, 24, INK, 1.6f), lp(dp(24), dp(24), 22, 0, 0, 0));
        l.addView(h);
        l.addView(line(LINE, 1));
        for (String[] m : TEXTS) {
            boolean n = !m[3].isEmpty();
            LinearLayout r = row();
            LinearLayout a = row();
            a.setGravity(Gravity.CENTER);
            a.setBackground(shape(0, dp(21), n ? INK : OFF, dp(1)));
            a.addView(t(initials(m[0]), 12.5f, n ? INK : SOFT, MED));
            r.addView(a, lp(dp(42), dp(42), 0, 0, 14, 0));
            LinearLayout x = col();
            x.addView(one(t(m[0], 15.5f, INK, n ? MED : REG)));
            x.addView(one(t(m[1], 13, n ? INK : SOFT, REG)), lp(W, W, 0, 5, 0, 0));
            r.addView(x, share(1, W));
            LinearLayout y = col();
            y.setGravity(Gravity.END);
            y.addView(t(m[2], 11.5f, SOFT, REG), lp(W, W, 0, 0, 0, 0));
            y.addView(dot(7, n ? LIVE : 0), lp(dp(7), dp(7), 0, 9, 0, 0));
            r.addView(y, lp(W, W, 10, 0, 0, 0));
            r.setMinimumHeight(dp(76));
            l.addView(r);
            l.addView(line(LINE, 1));
        }
        return page(BG, l, bar(7));
    }

    View speed() {
        LinearLayout l = col();
        l.setPadding(dp(24), 0, dp(24), 0);
        l.addView(head("Speed", "Fast Wi-Fi", LIVE));
        l.addView(fill());
        FrameLayout f = new FrameLayout(c);
        f.addView(draw(320, 320, (cv, w, h, p) -> {
            float r = w / 2;
            for (int i = 0; i <= 100; i++) {
                double a = Math.toRadians(135 + i * 2.7);
                boolean lit = i <= 56;
                boolean ten = i % 10 == 0;
                p.set(lit ? INK : OFF, dp(lit ? 2.2f : 1.5f));
                p.stroke.setStrokeCap(Paint.Cap.BUTT);
                float r1 = r - dp(1);
                float r2 = r - dp(ten ? 22 : 13);
                cv.drawLine((float) (r + r1 * Math.cos(a)), (float) (r + r1 * Math.sin(a)), (float) (r + r2 * Math.cos(a)), (float) (r + r2 * Math.sin(a)), p.stroke);
            }
        }), new FrameLayout.LayoutParams(dp(320), dp(320), Gravity.CENTER));
        LinearLayout in = col();
        in.setGravity(Gravity.CENTER_HORIZONTAL);
        in.addView(small("DOWNLOAD"), lp(W, W, 0, 0, 0, 0));
        in.addView(t("84.2", 62, INK, LIGHT), lp(W, W, 0, 8, 0, 0));
        in.addView(t("Mbps", 14, SOFT, REG), lp(W, W, 0, 6, 0, 0));
        f.addView(in, new FrameLayout.LayoutParams(W, W, Gravity.CENTER));
        l.addView(f, lp(M, dp(322), 0, 0, 0, 0));
        l.addView(fill());
        View b = pill("Test again", 16, MED, INK, BG, 28, 0, 56);
        LinearLayout.LayoutParams q = lp(dp(232), dp(56), 0, 0, 0, 0);
        q.gravity = Gravity.CENTER_HORIZONTAL;
        l.addView(b, q);
        l.addView(fill());
        l.addView(line(LINE, 1));
        LinearLayout n = row();
        n.setGravity(Gravity.TOP);
        n.addView(number("PING", big("38", " ms"), "steady"), share(1, W));
        n.addView(number("DOWN", big("84.2", ""), "best today 91"), share(1, W));
        n.addView(number("UP", big("12.6", ""), "best today 14"), share(1, W));
        l.addView(n, lp(M, W, 0, 18, 0, 20));
        return page(BG, l, bar(1));
    }
}
