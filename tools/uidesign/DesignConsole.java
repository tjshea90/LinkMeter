package com.tj.linkmeter;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Direction 3, "Console": a control panel of large keys. A key that is on is lit whole; everything of Home on one screen. */
final class DesignConsole extends DesignKit {
    private static final int BG = 0xFF121110;
    private static final int KEY = 0xFF211F1D;
    private static final int KEY2 = 0xFF1A1817;
    private static final int INK = 0xFFF5F1EA;
    private static final int SOFT = 0xFFA39D94;
    private static final int OFF = 0xFF3B3733;
    private static final int LIT = 0xFFFF7A3D;
    private static final int ONLIT = 0xFF1A0D05;
    private static final int LITSOFT = 0xFF4A1F0B;
    private static final int CREAM = 0xFFF1E9DC;
    private static final Typeface REG = face("sans-serif", 0);
    private static final Typeface MED = face("sans-serif-medium", 0);
    private static final Typeface BOLD = face("sans-serif", Typeface.BOLD);

    DesignConsole(Context c) {
        super(c);
    }

    private View bar(int on) {
        LinearLayout r = row();
        r.setPadding(dp(8), 0, dp(8), 0);
        r.setBackgroundColor(KEY2);
        for (int i = 0; i < TABS.length; i++) {
            LinearLayout b = col();
            b.setGravity(Gravity.CENTER_HORIZONTAL);
            b.addView(icon(TABS[i], 26, i == on ? LIT : SOFT, 1.9f), lp(dp(26), dp(26), 0, 9, 0, 0));
            b.addView(t(NAMES[i], 8.8f, i == on ? LIT : SOFT, MED), lp(W, W, 0, 4, 0, 9));
            r.addView(b, share(1, W));
        }
        return r;
    }

    private LinearLayout key(int fill) {
        LinearLayout k = col();
        k.setBackground(shape(fill, dp(20), 0, 0));
        k.setPadding(dp(16), dp(15), dp(16), dp(15));
        return k;
    }

    private LinearLayout pair(View a, View b, int h) {
        LinearLayout r = row();
        r.addView(a, share(1, dp(h)));
        r.addView(new View(c), new LinearLayout.LayoutParams(dp(10), 1));
        r.addView(b, share(1, dp(h)));
        return r;
    }

    private View toggle(String name, String say, Icons.Kind icon, boolean on) {
        LinearLayout k = key(on ? CREAM : KEY);
        LinearLayout r = row();
        r.addView(icon(icon, 26, on ? ONLIT : INK, 1.9f));
        r.addView(space(1));
        r.addView(t(on ? "On" : "Off", 13, on ? 0xFF5E5548 : SOFT, MED));
        k.addView(r);
        k.addView(fill());
        k.addView(t(name, 17.5f, on ? ONLIT : INK, MED));
        k.addView(t(say, 12.5f, on ? 0xFF5E5548 : SOFT, REG), lp(W, W, 0, 5, 0, 0));
        return k;
    }

    private View gauge(String name, View picture, String value, String say) {
        LinearLayout k = key(KEY2);
        k.setPadding(dp(14), dp(13), dp(12), dp(13));
        k.addView(t(name, 12.5f, SOFT, REG));
        k.addView(fill());
        k.addView(picture);
        k.addView(t(value, 18, INK, MED), lp(W, W, 0, 11, 0, 0));
        k.addView(t(say, 12, SOFT, REG), lp(W, W, 0, 4, 0, 0));
        return k;
    }

    private View cells(final float part) {
        return draw(-1, 20, (cv, w, h, p) -> {
            float gap = dp(3);
            float bw = (w - 9 * gap) / 10;
            for (int i = 0; i < 10; i++) {
                p.fill.setColor(i < Math.round(part * 10) ? INK : OFF);
                cv.drawRoundRect(i * (bw + gap), 0, i * (bw + gap) + bw, h, dp(2), dp(2), p.fill);
            }
        });
    }

    private View act(String s, Icons.Kind i) {
        LinearLayout r = row();
        r.setGravity(Gravity.CENTER);
        r.setBackground(shape(KEY, dp(16), 0, 0));
        r.addView(icon(i, 21, INK, 1.8f));
        r.addView(t(s, 14, INK, MED), lp(W, W, 9, 0, 0, 0));
        return r;
    }

    private View step(boolean done, String s) {
        LinearLayout r = row();
        r.addView(done ? icon(Icons.Kind.CHECK, 17, LIT, 2.4f) : dot(9, LIT), lp(done ? dp(17) : dp(9), done ? dp(17) : dp(9), done ? 0 : 4, 0, done ? 0 : 4, 0));
        r.addView(t(s, 13.5f, done ? SOFT : INK, REG), lp(W, W, 9, 0, 0, 0));
        r.setMinimumHeight(dp(25));
        return r;
    }

    private View head(String title, String state, int lamp) {
        LinearLayout r = row();
        r.addView(t(title, 20, INK, BOLD), share(1, W));
        LinearLayout chip = row();
        chip.setBackground(shape(KEY, dp(15), 0, 0));
        chip.setPadding(dp(12), 0, dp(13), 0);
        chip.addView(dot(8, lamp));
        chip.addView(t(state, 12.5f, INK, MED), lp(W, W, 8, 0, 0, 0));
        r.addView(chip, lp(W, dp(30), 0, 0, 0, 0));
        return r;
    }

    private View hot(int state) {
        boolean on = state == 2;
        LinearLayout k = row();
        k.setBackground(shape(on ? LIT : KEY, dp(26), 0, 0));
        k.setPadding(dp(22), dp(20), dp(20), dp(20));
        LinearLayout x = col();
        x.addView(t("Hotspot", 15, on ? LITSOFT : SOFT, MED));
        x.addView(fill());
        x.addView(t(state == 0 ? "Off" : on ? "On" : "Starting\u2026", state == 1 ? 34 : 54, on ? ONLIT : INK, BOLD), lp(W, W, 0, 0, 0, state == 1 ? 10 : 0));
        if (state == 1) {
            x.addView(step(true, "Airplane mode ended"));
            x.addView(step(false, "Phone starts its hotspot"));
            x.addView(step(false, "Tablet looks for it"));
        } else {
            x.addView(t(on ? "The tablet is online" : "Phone asleep in airplane mode", 14, on ? LITSOFT : SOFT, on ? MED : REG), lp(W, W, 0, 8, 0, 0));
        }
        k.addView(x, share(1, M));
        LinearLayout b = col();
        b.setGravity(Gravity.CENTER);
        b.setBackground(shape(on ? ONLIT : state == 1 ? OFF : LIT, dp(66), 0, 0));
        b.addView(icon(state == 1 ? Icons.Kind.CLOSE : Icons.Kind.POWER, 42, on ? LIT : state == 1 ? INK : ONLIT, 3.2f));
        b.addView(t(on ? "Turn off" : state == 1 ? "Stop" : "Turn on", 12.5f, on ? CREAM : state == 1 ? INK : ONLIT, MED), lp(W, W, 0, 6, 0, 0));
        k.addView(b, lp(dp(132), dp(132), 0, 0, 0, 0));
        return k;
    }

    View home(int state) {
        LinearLayout l = col();
        l.setPadding(dp(16), dp(16), dp(16), dp(14));
        boolean on = state == 2;
        l.addView(head("LinkMeter", on ? "On the hotspot" : "Bluetooth", on ? LIT : SOFT));
        l.addView(hot(state), lp(M, dp(262), 0, 16, 0, 0));
        l.addView(pair(toggle("WARP", on ? "1.1.1.1 is connected" : "1.1.1.1 on the phone", Icons.Kind.LOCK, on),
                toggle("Fast Wi-Fi", "Full speed for the tablet", Icons.Kind.HOTSPOT, on), 170), top(10));
        LinearLayout g = row();
        g.addView(gauge("Battery", cells(0.76f), "76%", on ? "30\u00B0C" : "26\u00B0C"), share(1, dp(176)));
        g.addView(new View(c), new LinearLayout.LayoutParams(dp(10), 1));
        g.addView(gauge("Signal", bars(46, 30, on ? 2 : 0, INK, OFF, 2), on ? "Fair" : "Off", on ? "5G UW" : "airplane mode"), share(1, dp(176)));
        g.addView(new View(c), new LinearLayout.LayoutParams(dp(10), 1));
        g.addView(gauge("Tablet link", bars(46, 30, on ? 4 : 0, INK, OFF, 2), on ? "Excellent" : "\u2013", on ? "joined" : "not joined"), share(1, dp(176)));
        l.addView(g, top(10));
        l.addView(pair(act("Sleep screen", Icons.Kind.PHONE), act("Standby", Icons.Kind.CLOCK), 70), top(10));
        l.addView(fill());
        TextView s = t(on ? "Updated just now" : "Reached over Bluetooth just now", 12, SOFT, REG);
        s.setGravity(Gravity.CENTER);
        l.addView(s, top(10));
        return page(BG, l, bar(0));
    }

    private View slider(final float part) {
        return draw(-1, 34, (cv, w, h, p) -> {
            p.fill.setColor(OFF);
            cv.drawRoundRect(0, 0, w, h, dp(10), dp(10), p.fill);
            p.fill.setColor(CREAM);
            cv.drawRoundRect(0, 0, w * part, h, dp(10), dp(10), p.fill);
            p.fill.setColor(0xFF8A8072);
            cv.drawRoundRect(w * part - dp(9), h * 0.3f, w * part - dp(6), h * 0.7f, dp(2), dp(2), p.fill);
        });
    }

    private View volume(String name, float part, String v) {
        LinearLayout r = row();
        r.addView(t(name, 15, INK, MED), lp(dp(70), W, 0, 0, 0, 0));
        r.addView(slider(part), share(1, dp(34)));
        TextView n = t(v, 15, SOFT, MED);
        n.setGravity(Gravity.END);
        r.addView(n, lp(dp(32), W, 0, 0, 0, 0));
        return r;
    }

    private View choice(int on, String... s) {
        LinearLayout r = row();
        r.setBackground(shape(BG, dp(13), 0, 0));
        r.setPadding(dp(3), dp(3), dp(3), dp(3));
        for (int i = 0; i < s.length; i++) {
            TextView b = t(s[i], 13, i == on ? ONLIT : SOFT, MED);
            b.setGravity(Gravity.CENTER);
            b.setPadding(dp(13), 0, dp(13), 0);
            b.setBackground(shape(i == on ? CREAM : 0, dp(10), 0, 0));
            r.addView(b, lp(W, dp(35), 0, 0, 0, 0));
        }
        return r;
    }

    private View line(String name, String say, View right) {
        LinearLayout r = row();
        LinearLayout x = col();
        x.addView(t(name, 15, INK, MED));
        if (!say.isEmpty()) {
            x.addView(t(say, 12, SOFT, REG), lp(W, W, 0, 4, 8, 0));
        }
        r.addView(x, share(1, W));
        r.addView(right);
        return r;
    }

    View phone() {
        LinearLayout l = col();
        l.setPadding(dp(16), dp(16), dp(16), dp(14));
        l.addView(head("Phone", "On the hotspot", LIT));
        LinearLayout v = key(KEY);
        v.addView(t("Headset volume", 12.5f, SOFT, REG));
        v.addView(volume("Media", 0.6f, "9"), top(13));
        v.addView(volume("Calls", 0.7f, "7"), top(12));
        l.addView(v, top(16));
        LinearLayout b = key(KEY);
        b.addView(t("Battery", 12.5f, SOFT, REG));
        b.addView(line("LinkMeter's saver", "While the tablet is connected", choice(0, "Automatic", "Off")), top(12));
        b.addView(line("Android's Battery saver", "Kept off while the hotspot is on", t("Off", 14.5f, SOFT, MED)), top(16));
        l.addView(b, top(10));
        l.addView(pair(toggle("Wi-Fi", "The phone's own", Icons.Kind.HOTSPOT, false), toggle("Location", "Off saves battery", Icons.Kind.LOCATION, false), 160), top(10));
        l.addView(pair(toggle("WARP", "1.1.1.1 is connected", Icons.Kind.LOCK, true), toggle("Bluetooth link", "Ready to wake the phone", Icons.Kind.BLUETOOTH, true), 160), top(10));
        l.addView(pair(act("Restart\u2026", Icons.Kind.FLIP), act("Power off\u2026", Icons.Kind.POWER), 64), top(10));
        return page(BG, l, bar(3));
    }

    View texts() {
        LinearLayout l = col();
        l.setPadding(dp(16), dp(16), dp(16), 0);
        LinearLayout h = row();
        h.addView(t("Texts", 20, INK, BOLD), share(1, W));
        LinearLayout q = row();
        q.setGravity(Gravity.CENTER);
        q.setBackground(shape(KEY, dp(14), 0, 0));
        q.addView(icon(Icons.Kind.SEARCH, 22, INK, 1.9f));
        h.addView(q, lp(dp(46), dp(42), 0, 0, 8, 0));
        LinearLayout n = row();
        n.setGravity(Gravity.CENTER);
        n.setBackground(shape(LIT, dp(14), 0, 0));
        n.addView(icon(Icons.Kind.PLUS, 20, ONLIT, 2.4f));
        n.addView(t("New", 14, ONLIT, MED), lp(W, W, 6, 0, 0, 0));
        n.setPadding(dp(13), 0, dp(16), 0);
        h.addView(n, lp(W, dp(42), 0, 0, 0, 0));
        l.addView(h);
        LinearLayout box = null;
        for (int i = 0; i < TEXTS.length; i++) {
            String[] m = TEXTS[i];
            boolean unread = !m[3].isEmpty();
            if (i == 0 || i == 2) {
                box = col();
                box.setBackground(shape(i == 0 ? KEY : KEY2, dp(20), 0, 0));
                box.setPadding(dp(14), dp(4), dp(16), dp(4));
                l.addView(box, top(i == 0 ? 16 : 10));
            }
            LinearLayout r = row();
            LinearLayout a = row();
            a.setGravity(Gravity.CENTER);
            a.setBackground(shape(unread ? CREAM : OFF, dp(14), 0, 0));
            a.addView(t(initials(m[0]), 13, unread ? ONLIT : INK, MED));
            r.addView(a, lp(dp(44), dp(44), 0, 0, 13, 0));
            LinearLayout x = col();
            x.addView(one(t(m[0], 15.5f, INK, unread ? BOLD : MED)));
            x.addView(one(t(m[1], 13, unread ? INK : SOFT, REG)), lp(W, W, 0, 5, 0, 0));
            r.addView(x, share(1, W));
            LinearLayout y = col();
            y.setGravity(Gravity.END);
            y.addView(t(m[2], 11.5f, unread ? LIT : SOFT, MED), lp(W, W, 0, 0, 0, 0));
            y.addView(dot(9, unread ? LIT : 0), lp(dp(9), dp(9), 0, 8, 0, 0));
            r.addView(y, lp(W, W, 10, 0, 0, 0));
            r.setMinimumHeight(dp(72));
            box.addView(r);
        }
        return page(BG, l, bar(7));
    }

    private View run(final float part, final int on) {
        return draw(-1, 54, (cv, w, h, p) -> {
            int n = 28;
            float gap = dp(4);
            float bw = (w - (n - 1) * gap) / n;
            for (int i = 0; i < n; i++) {
                p.fill.setColor(i < Math.round(part * n) ? on : OFF);
                cv.drawRoundRect(i * (bw + gap), 0, i * (bw + gap) + bw, h, dp(3), dp(3), p.fill);
            }
        });
    }

    private View figure(String name, String value, String unit, String say) {
        LinearLayout k = key(KEY2);
        k.addView(t(name, 12.5f, SOFT, REG));
        k.addView(fill());
        LinearLayout r = new LinearLayout(c);
        r.setBaselineAligned(true);
        r.addView(t(value, 26, INK, BOLD));
        r.addView(t(unit, 12.5f, SOFT, MED), lp(W, W, 4, 0, 0, 0));
        k.addView(r);
        k.addView(t(say, 12, SOFT, REG), lp(W, W, 0, 6, 0, 0));
        return k;
    }

    View speed() {
        LinearLayout l = col();
        l.setPadding(dp(16), dp(16), dp(16), dp(14));
        l.addView(head("Speed", "Fast Wi-Fi", LIT));
        LinearLayout k = key(KEY);
        k.setBackground(shape(KEY, dp(26), 0, 0));
        k.setPadding(dp(22), dp(20), dp(22), dp(24));
        k.addView(t("Download", 15, SOFT, MED));
        LinearLayout n = new LinearLayout(c);
        n.setBaselineAligned(true);
        n.addView(t("84.2", 88, INK, BOLD));
        n.addView(t("Mbps", 17, SOFT, MED), lp(W, W, 10, 0, 0, 0));
        k.addView(n, top(26));
        k.addView(fill());
        k.addView(run(0.66f, LIT));
        LinearLayout sc = row();
        for (String x : new String[] {"0", "10", "25", "50", "100", "200"}) {
            TextView v = t(x, 11.5f, SOFT, MED);
            v.setGravity(x.equals("0") ? Gravity.START : x.equals("200") ? Gravity.END : Gravity.CENTER);
            sc.addView(v, share(1, W));
        }
        k.addView(sc, top(10));
        l.addView(k, lp(M, dp(430), 0, 16, 0, 0));
        LinearLayout g = row();
        g.addView(figure("Ping", "38", "ms", "steady"), share(1, dp(164)));
        g.addView(new View(c), new LinearLayout.LayoutParams(dp(10), 1));
        g.addView(figure("Down", "84.2", "", "best today 91"), share(1, dp(164)));
        g.addView(new View(c), new LinearLayout.LayoutParams(dp(10), 1));
        g.addView(figure("Up", "12.6", "", "best today 14"), share(1, dp(164)));
        l.addView(g, top(10));
        TextView b = pill("Test again", 17, BOLD, LIT, ONLIT, 20, 0, 72);
        l.addView(b, lp(M, dp(72), 0, 10, 0, 0));
        l.addView(fill());
        return page(BG, l, bar(1));
    }
}
