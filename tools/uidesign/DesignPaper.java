package com.tj.linkmeter;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Direction 2, "Paper": warm white, dark ink, the state said in one large sentence, one deep green. */
final class DesignPaper extends DesignKit {
    private static final int BG = 0xFFF5F2EB;
    private static final int SHEET = 0xFFFDFCF9;
    private static final int INK = 0xFF1C1B18;
    private static final int SOFT = 0xFF6A665E;
    private static final int LINE = 0xFFE0DBD0;
    private static final int GREEN = 0xFF1E5C47;
    private static final int WASH = 0xFFDFE9E1;
    private static final int CLAY = 0xFFA5512B;
    private static final Typeface SERIF = face("serif", 0);
    private static final Typeface REG = face("sans-serif", 0);
    private static final Typeface MED = face("sans-serif-medium", 0);

    DesignPaper(Context c) {
        super(c);
    }

    private View bar(int on) {
        LinearLayout r = row();
        r.setBackgroundColor(SHEET);
        for (int i = 0; i < TABS.length; i++) {
            LinearLayout b = col();
            b.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout chip = row();
            chip.setGravity(Gravity.CENTER);
            chip.setBackground(shape(i == on ? WASH : 0, dp(15), 0, 0));
            chip.addView(icon(TABS[i], 23, i == on ? GREEN : SOFT, 1.7f));
            b.addView(chip, lp(dp(46), dp(30), 0, 8, 0, 0));
            b.addView(t(NAMES[i], 8.8f, i == on ? GREEN : SOFT, i == on ? MED : REG), lp(W, W, 0, 4, 0, 9));
            r.addView(b, share(1, W));
        }
        LinearLayout l = col();
        l.addView(line(LINE, 1));
        l.addView(r);
        return l;
    }

    private View sw(final boolean on) {
        return draw(48, 28, (cv, w, h, p) -> {
            float r = h / 2;
            p.fill.setColor(on ? GREEN : 0xFFCFC9BC);
            cv.drawRoundRect(0, 0, w, h, r, r, p.fill);
            p.fill.setColor(0xFFFFFFFF);
            cv.drawCircle(on ? w - r : r, r, r - dp(3), p.fill);
        });
    }

    private LinearLayout sheet() {
        LinearLayout s = col();
        s.setBackground(shape(SHEET, dp(18), LINE, dp(1)));
        s.setPadding(dp(18), dp(4), dp(18), dp(4));
        return s;
    }

    private View line(String name, String say, View right) {
        LinearLayout r = row();
        LinearLayout x = col();
        x.addView(t(name, 15.5f, INK, MED));
        if (!say.isEmpty()) {
            x.addView(t(say, 12.5f, SOFT, REG), lp(W, W, 0, 4, 10, 0));
        }
        r.addView(x, share(1, W));
        r.addView(right);
        r.setMinimumHeight(dp(64));
        return r;
    }

    private View meter(String name, String value, String say, View right) {
        LinearLayout r = row();
        r.addView(t(name, 14.5f, SOFT, REG), lp(dp(104), W, 0, 0, 0, 0));
        r.addView(t(value, 15.5f, INK, MED));
        r.addView(t(say, 13.5f, SOFT, REG), lp(W, W, 9, 0, 0, 0));
        r.addView(space(1));
        r.addView(right);
        r.setMinimumHeight(dp(49));
        return r;
    }

    private View step(boolean done, String s) {
        LinearLayout r = row();
        r.addView(done ? icon(Icons.Kind.CHECK, 18, GREEN, 2.2f) : draw(18, 18, (cv, w, h, p) -> {
            p.set(CLAY, dp(2));
            cv.drawArc(dp(2), dp(2), w - dp(2), h - dp(2), -90, 230, false, p.stroke);
        }));
        r.addView(t(s, 15, done ? SOFT : INK, done ? REG : MED), lp(W, W, 11, 0, 0, 0));
        r.setMinimumHeight(dp(33));
        return r;
    }

    private LinearLayout screen() {
        LinearLayout l = col();
        l.setPadding(dp(22), dp(20), dp(22), dp(14));
        return l;
    }

    private View kicker(String a, String b, int color) {
        LinearLayout r = row();
        r.addView(t(a, 13.5f, SOFT, MED), share(1, W));
        r.addView(dot(7, color), lp(dp(7), dp(7), 0, 0, 7, 0));
        r.addView(t(b, 13, INK, REG));
        return r;
    }

    private TextView headline(String s) {
        TextView v = t(s, 39, INK, SERIF);
        v.setLineSpacing(0, 1.02f);
        v.setLetterSpacing(-0.015f);
        return v;
    }

    View home(int state) {
        LinearLayout l = screen();
        boolean on = state == 2;
        l.addView(kicker("LinkMeter", on ? "On the hotspot" : "Bluetooth", on ? GREEN : SOFT));
        l.addView(headline(state == 0 ? "The hotspot\nis off." : state == 1 ? "Turning the\nhotspot on\u2026" : "You\u2019re on the\nphone\u2019s hotspot."), top(state == 1 ? 30 : 32));
        if (state == 1) {
            l.addView(step(true, "Phone is out of airplane mode"), top(20));
            l.addView(step(false, "Phone is starting its hotspot"));
            l.addView(step(false, "Tablet is looking for it"));
        } else {
            TextView s = t(on ? "5G UW, fair signal. The link to the tablet is excellent." : "The phone is asleep in airplane mode. One press wakes it and brings the tablet online.", 15, SOFT, REG);
            s.setLineSpacing(0, 1.25f);
            l.addView(s, top(14));
        }
        TextView b = state == 0 ? pill("Turn the hotspot on", 16.5f, MED, INK, BG, 16, 0, 58)
                : pill(state == 1 ? "Stop" : "Turn it off", 16.5f, MED, 0, INK, 16, 0xFFB9B2A4, 58);
        l.addView(b, lp(M, dp(58), 0, 24, 0, 0));
        l.addView(fill());
        LinearLayout m = sheet();
        m.addView(line("WARP", on ? "The 1.1.1.1 app is connected" : "Cloudflare\u2019s 1.1.1.1 app on the phone", sw(on)));
        m.addView(line(LINE, 1));
        m.addView(line("Fast Wi-Fi", "Full speed, through LinkMeter on the phone", sw(on)));
        l.addView(m, top(0));
        l.addView(fill());
        LinearLayout f = col();
        f.setPadding(dp(4), 0, dp(4), 0);
        f.addView(meter("Battery", "76%", on ? "30\u00B0C" : "26\u00B0C", levelBox(0.76f)));
        f.addView(line(LINE, 1));
        f.addView(meter("Signal", on ? "Fair" : "Off", on ? "\u2212104 dBm" : "airplane mode", bars(28, 19, on ? 2 : 0, INK, 0xFFD5CFC2, 1)));
        f.addView(line(LINE, 1));
        f.addView(meter("Tablet link", on ? "Excellent" : "Not joined", "", bars(28, 19, on ? 4 : 0, INK, 0xFFD5CFC2, 1)));
        l.addView(f);
        l.addView(fill());
        LinearLayout a = row();
        a.addView(pill("Sleep screen", 14, MED, 0, INK, 13, 0xFFCFC9BC, 46), share(1, dp(46)));
        View gap = new View(c);
        a.addView(gap, new LinearLayout.LayoutParams(dp(10), 1));
        a.addView(pill("Standby", 14, MED, 0, INK, 13, 0xFFCFC9BC, 46), share(1, dp(46)));
        l.addView(a, lp(M, W, 0, 0, 0, 0));
        return page(BG, l, bar(0));
    }

    private View levelBox(final float part) {
        return draw(64, 6, (cv, w, h, p) -> {
            p.fill.setColor(0xFFD5CFC2);
            cv.drawRoundRect(0, 0, w, h, h / 2, h / 2, p.fill);
            p.fill.setColor(INK);
            cv.drawRoundRect(0, 0, w * part, h, h / 2, h / 2, p.fill);
        });
    }

    private View slider(float part) {
        return draw(-1, 28, (cv, w, h, p) -> {
            float y = h / 2;
            p.fill.setColor(0xFFD9D3C6);
            cv.drawRoundRect(0, y - dp(3), w, y + dp(3), dp(3), dp(3), p.fill);
            p.fill.setColor(GREEN);
            cv.drawRoundRect(0, y - dp(3), w * part, y + dp(3), dp(3), dp(3), p.fill);
            cv.drawCircle(w * part, y, dp(10), p.fill);
            p.fill.setColor(SHEET);
            cv.drawCircle(w * part, y, dp(4), p.fill);
        });
    }

    private View volume(String name, float part, String v) {
        LinearLayout r = row();
        r.addView(t(name, 15.5f, INK, MED), lp(dp(72), W, 0, 0, 0, 0));
        r.addView(slider(part), share(1, dp(28)));
        TextView n = t(v, 14.5f, SOFT, REG);
        n.setGravity(Gravity.END);
        r.addView(n, lp(dp(34), W, 0, 0, 0, 0));
        r.setMinimumHeight(dp(56));
        return r;
    }

    private View choice(int on, String... s) {
        LinearLayout r = row();
        r.setBackground(shape(0xFFEDE8DD, dp(12), 0, 0));
        r.setPadding(dp(3), dp(3), dp(3), dp(3));
        for (int i = 0; i < s.length; i++) {
            TextView b = t(s[i], 13, i == on ? INK : SOFT, MED);
            b.setGravity(Gravity.CENTER);
            b.setPadding(dp(13), 0, dp(13), 0);
            b.setBackground(shape(i == on ? 0xFFFFFFFF : 0, dp(9), 0, 0));
            r.addView(b, lp(W, dp(33), 0, 0, 0, 0));
        }
        return r;
    }

    private View name(String s) {
        return t(s, 14, SOFT, MED);
    }

    View phone() {
        LinearLayout l = screen();
        l.addView(kicker("LinkMeter", "On the hotspot", GREEN));
        TextView h = t("Phone", 30, INK, SERIF);
        l.addView(h, top(20));
        l.addView(name("Headset volume"), top(18));
        LinearLayout v = sheet();
        v.addView(volume("Media", 0.6f, "9"));
        v.addView(line(LINE, 1));
        v.addView(volume("Calls", 0.7f, "7"));
        l.addView(v, top(8));
        l.addView(name("Battery"), top(20));
        LinearLayout b = sheet();
        b.addView(line("LinkMeter\u2019s saver", "While the tablet is connected", choice(0, "Automatic", "Off")));
        b.addView(line(LINE, 1));
        b.addView(line("Android\u2019s Battery saver", "Kept off while the hotspot is on", t("Off", 15, SOFT, REG)));
        l.addView(b, top(8));
        l.addView(name("Radios"), top(20));
        LinearLayout r = sheet();
        r.addView(line("Wi-Fi", "", sw(false)));
        r.addView(line(LINE, 1));
        r.addView(line("Location", "", sw(false)));
        r.addView(line(LINE, 1));
        r.addView(line("WARP", "", sw(true)));
        l.addView(r, top(8));
        l.addView(fill());
        LinearLayout a = row();
        a.addView(pill("Restart\u2026", 14, MED, 0, CLAY, 13, 0xFFCFC9BC, 46), share(1, dp(46)));
        a.addView(new View(c), new LinearLayout.LayoutParams(dp(10), 1));
        a.addView(pill("Power off\u2026", 14, MED, 0, CLAY, 13, 0xFFCFC9BC, 46), share(1, dp(46)));
        l.addView(a);
        return page(BG, l, bar(3));
    }

    View texts() {
        LinearLayout l = screen();
        l.setPadding(dp(22), dp(20), dp(22), 0);
        LinearLayout h = row();
        h.addView(t("Texts", 30, INK, SERIF), share(1, W));
        h.addView(icon(Icons.Kind.SEARCH, 24, INK, 1.8f));
        LinearLayout n = row();
        n.setGravity(Gravity.CENTER);
        n.setBackground(shape(INK, dp(13), 0, 0));
        n.addView(icon(Icons.Kind.PLUS, 20, BG, 2f));
        n.addView(t("New", 14, BG, MED), lp(W, W, 6, 0, 0, 0));
        n.setPadding(dp(13), 0, dp(16), 0);
        h.addView(n, lp(W, dp(42), 18, 0, 0, 0));
        l.addView(h, top(8));
        l.addView(new View(c), lp(M, dp(12), 0, 0, 0, 0));
        int[] tint = {0xFFDFE9E1, 0xFFF0DFD3, 0xFFE4E1EC, 0xFFEDE6CF};
        int[] deep = {GREEN, CLAY, 0xFF51487A, 0xFF7A6318};
        int k = 0;
        for (String[] m : TEXTS) {
            boolean unread = !m[3].isEmpty();
            LinearLayout r = row();
            LinearLayout a = row();
            a.setGravity(Gravity.CENTER);
            a.setBackground(shape(tint[k % 4], dp(22), 0, 0));
            a.addView(t(initials(m[0]), 13, deep[k % 4], MED));
            k++;
            r.addView(a, lp(dp(44), dp(44), 0, 0, 14, 0));
            LinearLayout x = col();
            x.addView(one(t(m[0], 15.5f, INK, unread ? face("sans-serif", Typeface.BOLD) : MED)));
            x.addView(one(t(m[1], 13.5f, unread ? INK : SOFT, REG)), lp(W, W, 0, 5, 0, 0));
            r.addView(x, share(1, W));
            LinearLayout y = col();
            y.setGravity(Gravity.END);
            y.addView(t(m[2], 11.5f, unread ? GREEN : SOFT, unread ? MED : REG), lp(W, W, 0, 0, 0, 0));
            y.addView(dot(8, unread ? GREEN : 0), lp(dp(8), dp(8), 0, 8, 0, 0));
            r.addView(y, lp(W, W, 10, 0, 0, 0));
            r.setMinimumHeight(dp(76));
            l.addView(r);
            l.addView(line(LINE, 1));
        }
        return page(BG, l, bar(7));
    }

    View speed() {
        LinearLayout l = screen();
        l.addView(kicker("LinkMeter", "Fast Wi-Fi", GREEN));
        l.addView(t("Speed", 30, INK, SERIF), top(20));
        LinearLayout n = new LinearLayout(c);
        n.setBaselineAligned(true);
        TextView big = t("84.2", 92, INK, SERIF);
        big.setLetterSpacing(-0.03f);
        n.addView(big);
        n.addView(t("Mbps down", 17, SOFT, REG), lp(W, W, 12, 0, 0, 0));
        l.addView(n, top(34));
        l.addView(draw(-1, 130, (cv, w, h, p) -> {
            float[] v = {0.1f, 0.35f, 0.52f, 0.5f, 0.66f, 0.72f, 0.69f, 0.8f, 0.86f, 0.82f, 0.88f, 0.9f, 0.87f};
            android.graphics.Path q = new android.graphics.Path();
            for (int i = 0; i < v.length; i++) {
                float x = w * i / (v.length - 1);
                float y = h - h * 0.92f * v[i];
                if (i == 0) {
                    q.moveTo(x, y);
                } else {
                    q.lineTo(x, y);
                }
            }
            android.graphics.Path area = new android.graphics.Path(q);
            area.lineTo(w, h);
            area.lineTo(0, h);
            area.close();
            p.fill.setColor(WASH);
            cv.drawPath(area, p.fill);
            p.set(GREEN, dp(2.4f));
            cv.drawPath(q, p.stroke);
            p.set(LINE, dp(1));
            cv.drawLine(0, h, w, h, p.stroke);
        }), lp(M, dp(130), 0, 26, 0, 0));
        l.addView(fill());
        LinearLayout f = col();
        f.setPadding(dp(4), 0, dp(4), 0);
        f.addView(meter("Ping", "38 ms", "steady", dot(1, 0)));
        f.addView(line(LINE, 1));
        f.addView(meter("Download", "84.2 Mbps", "best today 91", dot(1, 0)));
        f.addView(line(LINE, 1));
        f.addView(meter("Upload", "12.6 Mbps", "best today 14", dot(1, 0)));
        l.addView(f);
        l.addView(fill());
        l.addView(pill("Test again", 16.5f, MED, INK, BG, 16, 0, 58), lp(M, dp(58), 0, 0, 0, 6));
        return page(BG, l, bar(1));
    }
}
