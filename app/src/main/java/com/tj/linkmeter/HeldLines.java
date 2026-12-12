package com.tj.linkmeter;

import java.util.ArrayList;
import java.util.List;

/**
 * Round 39 (M7 of docs/RUN_APP_HUB_PLAN.md). The Run app's touches and keys go to the phone over one connection. When that connection
 * had dropped (Wi-Fi blip, phone helper restarted) the tap that noticed it was thrown away, and so was every move and key until the new
 * connection was up: the user tapped again and sometimes got two taps. Now the lines are held while the connection comes back and sent
 * in order once it is up, but only fresh ones (a tap from seconds ago would land on a screen that has moved on) and only whole touches
 * (a move or lift whose finger-down was dropped would be a stray drag on the phone).
 * Pure Java so tools/test.sh checks it.
 */
public final class HeldLines {
    /** Older than this when the connection is back: dropped. */
    public static final long MAX_AGE_MS = 2500;
    /** Never more than this many held (a long drag while offline is not worth replaying). */
    public static final int MAX_LINES = 120;

    private final ArrayList<String> lines = new ArrayList<>();
    private final ArrayList<Long> times = new ArrayList<>();

    public synchronized void add(String line, long now) {
        if (line == null || line.isEmpty()) {
            return;
        }
        lines.add(line);
        times.add(now);
        while (lines.size() > MAX_LINES) {
            lines.remove(0);
            times.remove(0);
        }
    }

    public synchronized boolean isEmpty() {
        return lines.isEmpty();
    }

    /** Whether any held line is still young enough to be sent (round 41: a retry for lines that would all be dropped is not worth a try). */
    public synchronized boolean hasFresh(long now) {
        for (Long t : times) {
            if (now - t <= MAX_AGE_MS && t <= now) {
                return true;
            }
        }
        return false;
    }

    public synchronized void clear() {
        lines.clear();
        times.clear();
    }

    /** The connection is up: what to send now, in order. Empties the store. */
    public synchronized List<String> drain(long now) {
        ArrayList<String> out = new ArrayList<>();
        boolean inTouch = false;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            boolean fresh = now - times.get(i) <= MAX_AGE_MS && times.get(i) <= now;
            if (isTouch(l)) {
                char k = l.charAt(0);
                if (k == 'd') {
                    inTouch = fresh;
                    if (fresh) {
                        out.add(l);
                    }
                } else if (inTouch) {
                    out.add(l); // a move or lift of a finger whose down is being sent: always, so no finger stays down on the phone
                    if (k == 'u') {
                        inTouch = false;
                    }
                }
                continue;
            }
            if (fresh) {
                out.add(l);
            }
        }
        lines.clear();
        times.clear();
        return out;
    }

    /** "d x y", "m x y", "u x y". */
    public static boolean isTouch(String l) {
        return l != null && l.length() > 2 && (l.charAt(0) == 'd' || l.charAt(0) == 'm' || l.charAt(0) == 'u') && l.charAt(1) == ' ';
    }
}
