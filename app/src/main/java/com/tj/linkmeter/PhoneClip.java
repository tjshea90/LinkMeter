package com.tj.linkmeter;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * Phone side, round 50: the shared clipboard between the shell helper (ShellClip, inside the touch helper ShellMain "inject") and the
 * tablet (docs/CLIPBOARD.md). Holds the newest text the helper read, in memory only and only while the helper runs, never logged; tells
 * the tablets that asked ("c 1" on a touch line) when the phone's clipboard changed, with the one line "clip"; answers the tablet's
 * GET and POST /screen/clip by asking the helper and waiting for its answer.
 */
final class PhoneClip {
    private PhoneClip() {}

    /** Writes one line to the touch helper (Screen.helperLine). */
    interface Helper {
        void write(String line) throws IOException;
    }

    /** The line the tablet gets when the phone's clipboard changed (it then asks GET /screen/clip). */
    static final String NOTICE = "clip";

    private static final Object LOCK = new Object();
    private static final Set<RemoteKeyboard.Listener> LISTENERS = new CopyOnWriteArraySet<>();
    private static ClipRules.Clip latest;
    private static long seq;
    private static long setSeq;
    private static String setAnswer = "";
    private static long getErrSeq;
    private static String getErr = "";
    /** Reads asked for ("c g") and not answered yet: their answer is not a change, so no tablet is told. */
    private static int pendingGets;
    /** "c w" was sent to the helper now running. */
    private static boolean watching;

    /** One line of the helper's output that is the clipboard's: true when it was (the caller then does nothing more with it). */
    static boolean fromHelper(String line) {
        if (line.startsWith("CLIPSET ")) {
            synchronized (LOCK) {
                setAnswer = line.substring(8);
                setSeq++;
                LOCK.notifyAll();
            }
            return true;
        }
        if (line.startsWith("CLIPGET ")) {
            synchronized (LOCK) {
                getErr = line.substring(8);
                getErrSeq++;
                LOCK.notifyAll();
            }
            return true;
        }
        if (line.startsWith("CLIPWATCH ")) {
            synchronized (LOCK) {
                watching = false; // this phone cannot report changes; the tablet's Clipboard button still works
            }
            return true;
        }
        if (!line.startsWith("CLIP ")) {
            return false;
        }
        ClipRules.Clip c = ClipRules.parseHelper(line);
        boolean tell;
        synchronized (LOCK) {
            if (c != null) {
                latest = c;
            }
            seq++;
            tell = pendingGets == 0 && c != null && c.hasText();
            if (pendingGets > 0) {
                pendingGets--;
            }
            LOCK.notifyAll();
        }
        if (tell) {
            for (RemoteKeyboard.Listener l : LISTENERS) {
                l.line(NOTICE);
            }
        }
        return true;
    }

    /** A new helper process started, or the last one stopped: what the old one read and watched is gone with it. */
    static void helperChanged() {
        synchronized (LOCK) {
            latest = null;
            watching = false;
            pendingGets = 0;
            LOCK.notifyAll();
        }
    }

    /** A touch line asked for the notices: from now on it gets "clip" after each change; the helper starts watching if it was not. */
    static void listen(RemoteKeyboard.Listener l, Helper h) {
        LISTENERS.add(l);
        ensureWatch(h);
    }

    /**
     * The touch line is gone. When it was the last that listened, the helper stops reading the phone's clipboard after a change (pre-release
     * R5: no Android "pasted" message and no text kept for nobody); it listens on, cheaply, and "c w" makes it read again.
     */
    static void unlisten(RemoteKeyboard.Listener l, Helper h) {
        LISTENERS.remove(l);
        synchronized (LOCK) {
            if (!LISTENERS.isEmpty() || !watching) {
                return;
            }
            watching = false;
            latest = null;
        }
        try {
            h.write("c u");
        } catch (IOException ignored) {
            // the helper is going: its watch goes with it
        }
    }

    /** Sends "c w" once per helper while a tablet listens (also after the helper was started again for a newer touch line). */
    static void ensureWatch(Helper h) {
        synchronized (LOCK) {
            if (watching || LISTENERS.isEmpty()) {
                return;
            }
            watching = true;
        }
        try {
            h.write("c w");
        } catch (IOException e) {
            synchronized (LOCK) {
                watching = false;
            }
        }
    }

    /** The newest text the helper read since it started (null: none yet). */
    static ClipRules.Clip latest() {
        synchronized (LOCK) {
            return latest;
        }
    }

    /** Asks the helper what is on the clipboard now and waits up to waitMs for the answer. */
    static ClipRules.Clip read(Helper h, long waitMs) throws IOException {
        long s0;
        long e0;
        synchronized (LOCK) {
            s0 = seq;
            e0 = getErrSeq;
            pendingGets++;
        }
        try {
            h.write("c g");
        } catch (IOException e) {
            synchronized (LOCK) {
                pendingGets = Math.max(0, pendingGets - 1);
            }
            throw e;
        }
        long end = android.os.SystemClock.elapsedRealtime() + waitMs;
        synchronized (LOCK) {
            while (seq == s0 && getErrSeq == e0) {
                long left = end - android.os.SystemClock.elapsedRealtime();
                if (left <= 0) {
                    pendingGets = Math.max(0, pendingGets - 1); // a late answer is then told to the tablets as a change, which is harmless
                    throw new IOException("the phone's helper did not answer");
                }
                try {
                    LOCK.wait(left);
                } catch (InterruptedException ie) {
                    pendingGets = Math.max(0, pendingGets - 1);
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted");
                }
            }
            if (getErrSeq != e0) {
                pendingGets = Math.max(0, pendingGets - 1); // answered (round 76, F14): the next copy on the phone is news again
                throw new IOException(getErr);
            }
            return latest == null ? new ClipRules.Clip(ClipRules.KIND_NONE, null) : latest;
        }
    }

    /** Puts the tablet's text on the phone's clipboard through the helper; waits up to waitMs; "" when done, else why not. */
    static String set(Helper h, String text, long waitMs) throws IOException {
        String line = ClipRules.setLine(text);
        if (line == null) {
            return "the text is empty or too long";
        }
        long s0;
        synchronized (LOCK) {
            s0 = setSeq;
        }
        h.write(line);
        long end = android.os.SystemClock.elapsedRealtime() + waitMs;
        synchronized (LOCK) {
            while (setSeq == s0) {
                long left = end - android.os.SystemClock.elapsedRealtime();
                if (left <= 0) {
                    return "the phone's helper did not answer";
                }
                try {
                    LOCK.wait(left);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return "interrupted";
                }
            }
            if (setAnswer.equals("OK")) {
                latest = new ClipRules.Clip(ClipRules.KIND_TEXT, text); // what the phone holds now; not told to the tablet, which sent it
                return "";
            }
            return setAnswer.startsWith("ERR ") ? setAnswer.substring(4) : setAnswer;
        }
    }
}
