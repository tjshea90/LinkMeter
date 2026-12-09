package com.tj.linkmeter;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * Phone only: a short written record of every change of the phone's hotspot, with what LinkMeter itself had just done, so "the hotspot
 * turned off and on by itself" can be answered: a line that says "LinkMeter had done nothing in the last 2 minutes" points at the phone or the
 * carrier, a line that names "band swap restart" or "service started" points at LinkMeter. {@link #note} is called wherever LinkMeter does
 * something that could touch the hotspot or the whole phone; {@link #hotspot} by the listener in {@link Radios}. Kept in SharedPreferences
 * (the last 25 lines) so it survives a restart of the app, and sent to the tablet's Phone tab in the status ({@link #text}).
 */
final class HotspotJournal {
    private HotspotJournal() {}

    private static final int KEEP = 25;
    private static final long RECENT_MS = 2 * 60 * 1000L;
    private static final Object LOCK = new Object();
    private static final ArrayDeque<long[]> TIMES = new ArrayDeque<>();
    private static final ArrayDeque<String> WHAT = new ArrayDeque<>();

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("hotspotlog", Context.MODE_PRIVATE);
    }

    private static String clock(long ms) {
        return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date(ms));
    }

    /** LinkMeter did something that could touch the hotspot (kept in memory only: it matters for the next two minutes). */
    static void note(String what) {
        synchronized (LOCK) {
            TIMES.addLast(new long[] {System.currentTimeMillis()});
            WHAT.addLast(what);
            while (TIMES.size() > 20) {
                TIMES.removeFirst();
                WHAT.removeFirst();
            }
        }
    }

    /** The hotspot's state changed (Android's number: 10 turning off, 11 off, 12 turning on, 13 on, 14 failed). */
    static void hotspot(Context c, int state) {
        String name = state == 10 ? "TURNING OFF" : state == 11 ? "OFF" : state == 12 ? "TURNING ON" : state == 13 ? "ON" : state == 14 ? "FAILED" : "state " + state;
        StringBuilder why = new StringBuilder();
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            java.util.Iterator<long[]> t = TIMES.iterator();
            java.util.Iterator<String> w = WHAT.iterator();
            while (t.hasNext() && w.hasNext()) {
                long at = t.next()[0];
                String what = w.next();
                if (now - at <= RECENT_MS) {
                    why.append(why.length() > 0 ? ", " : "").append(what).append(" (").append((now - at) / 1000).append(" s before)");
                }
            }
        }
        String line = clock(now) + " hotspot " + name + "; LinkMeter had done: " + (why.length() == 0 ? "nothing in the last 2 minutes" : why.toString());
        SharedPreferences p = prefs(c);
        synchronized (LOCK) {
            String old = p.getString("log", "");
            String[] parts = old.isEmpty() ? new String[0] : old.split("\n");
            StringBuilder sb = new StringBuilder();
            int from = Math.max(0, parts.length - (KEEP - 1));
            for (int i = from; i < parts.length; i++) {
                sb.append(parts[i]).append('\n');
            }
            sb.append(line);
            p.edit().putString("log", sb.toString()).apply();
        }
    }

    /** The newest lines (up to n), oldest first, for the tablet. */
    static String text(Context c, int n) {
        String old = prefs(c).getString("log", "");
        if (old.isEmpty()) {
            return "";
        }
        String[] parts = old.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = Math.max(0, parts.length - n); i < parts.length; i++) {
            sb.append(sb.length() > 0 ? "\n" : "").append(parts[i]);
        }
        return sb.toString();
    }
}
