package com.tj.linkmeter;

/**
 * Phone, round 44 (Mica F12): the last 20 videos the tablet asked for, one line each (what was shown, the engine, how long the first
 * picture took, how long it ran and why it ended), for the Probe. One video's end said little about "drops out often"; the run of them
 * shows whether it is the link, the engine or the start.
 */
final class VideoRing {
    static final int MAX = 20;

    /** One video as it goes: filled in by Screen.video, written once at its end. */
    static final class Rec {
        final long t0;
        String kind = "screen";
        String engine = "not started";
        long firstMs = -1;
        String end = "";
        boolean oldLate;
        /** Round 61: how often the app's own display was found asleep and woken (DisplayAwake); written by the one reader thread. */
        volatile int woken;

        Rec(long t0) {
            this.t0 = t0;
        }
    }

    private final String[] lines = new String[MAX];
    private int next;
    private int count;

    /** The line of one video ended at nowElapsed (the same clock as Rec.t0); clock is the time of day for the reader ("14:03:22"). */
    static String line(Rec r, long nowElapsed, String clock) {
        long ran = Math.max(0, nowElapsed - r.t0);
        String text = clock + " " + r.kind + ", " + r.engine
                + (r.firstMs >= 0 ? ", first picture " + r.firstMs + " ms" : ", no picture")
                + ", " + secs(ran) + (r.woken > 0 ? ", display woken " + r.woken + "x" : "") + ", " + (r.end.isEmpty() ? "ended" : r.end) + (r.oldLate ? " (an earlier video was still ending)" : "");
        text = text.replaceAll("[^\\x20-\\x7e]", " ");
        return text.length() > 240 ? text.substring(0, 240) : text;
    }

    private static String secs(long ms) {
        return ms < 10000 ? (ms / 100) / 10.0 + " s" : ms < 120000 ? ms / 1000 + " s" : ms / 60000 + " min " + (ms / 1000) % 60 + " s";
    }

    synchronized void add(String line) {
        lines[next] = line;
        next = (next + 1) % MAX;
        if (count < MAX) {
            count++;
        }
    }

    /** Oldest first, one per line; "none since LinkMeter started" when empty. */
    synchronized String report() {
        if (count == 0) {
            return "none since LinkMeter started";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            String s = lines[(next - count + i + MAX) % MAX];
            sb.append(i == 0 ? "" : "\n").append(s);
        }
        return sb.toString();
    }
}
