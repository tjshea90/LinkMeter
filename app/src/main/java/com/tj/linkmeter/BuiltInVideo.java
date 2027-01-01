package com.tj.linkmeter;

import android.content.Context;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Phone only. The built-in video engine as the phone app sees it: starts the shell helper (ScreenEncoder, through ShellMain
 * "stream"), checks that it makes a first picture, and hands its pictures on. Everything that can go wrong is answered by a
 * text in {@link #why} (and null from {@link #open}), so the caller can fall back to screenrecord and tell the tablet why.
 */
final class BuiltInVideo {
    private static final String ERR_FILE = "/data/local/tmp/linkmeter-stream.err";

    /**
     * The helper processes that are running right now (each one holds a virtual display on the phone while it lives). An app that must
     * stay on the phone's own screen (RealScreenRules) is opened only after they are gone, see {@link #awaitNone}.
     */
    private static final java.util.Set<Process> LIVE = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Waits until no built-in helper is running, at most ms. True when none is (a stream the tablet closed a moment ago is still shutting down). */
    static boolean awaitNone(long ms) {
        long end = android.os.SystemClock.elapsedRealtime() + ms;
        while (!LIVE.isEmpty()) {
            if (android.os.SystemClock.elapsedRealtime() >= end) {
                return false;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return true;
    }

    final Process proc;
    final DataInputStream in;
    private final OutputStream cmd;
    /** The number of the display the video comes from (0 = the phone's own screen). */
    final int displayId;
    /** The first picture, read while checking that the helper works (with its 4-byte length in front, ready to send). */
    byte[] first;
    /** The picture size the encoder really took: smaller than asked when it refused that size (0 = the helper did not say). */
    int width;
    int height;
    /** Which encoder format attempt worked (0 = every key; 1-2 lose the repeat of a still picture and more) and which display flag set
     * the phone accepted (0 = all; 3 = the plain public display); -1 = not said / not a display of its own. For the Information box. */
    int formatTry = -1;
    int displayTry = -1;
    /** Round 61: the lock that keeps the app's own display from falling asleep was refused; the helper keeps telling Android it is in use instead. */
    boolean awakeRefused;
    /** Round 77: the helper ended because an app that stays on the phone's own screen came to the front (ScreenEncoder.OWN_SCREEN). */
    volatile boolean ownScreen;

    private BuiltInVideo(Process p, DataInputStream in, int displayId, byte[] first) {
        this.proc = p;
        this.in = in;
        this.cmd = p.getOutputStream();
        this.displayId = displayId;
        this.first = first;
    }

    /** What the Information box should know about how this stream was set up, "" when it is the full set-up at the size asked. */
    String setupNote(int askedW, int askedH) {
        StringBuilder sb = new StringBuilder();
        if (width > 0 && (width != askedW || height != askedH)) {
            sb.append(", encoder took ").append(width).append("x").append(height).append(" (").append(askedW).append("x").append(askedH)
                    .append(" refused)");
        }
        if (formatTry > 0) {
            sb.append(", encoder settings try ").append(formatTry).append(" (")
                    .append(formatTry < ScreenEncoder.FORMAT_WORDS.length ? ScreenEncoder.FORMAT_WORDS[formatTry] : "fewer settings").append(")");
        }
        if (displayTry > 0) {
            sb.append(", display flags try ").append(displayTry);
        }
        if (awakeRefused) {
            sb.append(", display kept awake without a lock");
        }
        return sb.toString();
    }

    /** Starts the helper and waits for its first picture. Returns null and says why in {@code why} when it does not come. */
    static BuiltInVideo open(Context c, boolean mirror, int w, int h, int kbps, int fps, int dpi, boolean hevc, boolean vbr, boolean waitFirst,
            StringBuilder why) {
        return open(c, mirror, w, h, kbps, fps, dpi, hevc, vbr, waitFirst, why, null, "");
    }

    /**
     * As above; gone (may be null) ends the start at once when a newer request ended this one (round 44, Gemini B2, Mica F3): the wait for
     * the helper's first line and for its first picture look at it every tenth of a second, so the newer request no longer waits up to
     * 10 s for an old start and then runs a second encoder beside it. ownWords (mirror only, "" for none): the apps that end it, or keep it
     * from starting ({@code why} is {@link OwnScreen#WHY} then).
     */
    static BuiltInVideo open(Context c, boolean mirror, int w, int h, int kbps, int fps, int dpi, boolean hevc, boolean vbr, boolean waitFirst,
            StringBuilder why, java.util.concurrent.atomic.AtomicBoolean gone, String ownWords) {
        Process p = null;
        try {
            // the helper's own error text goes to a file the phone app reads when the helper fails (the pipe carries the video)
            p = Priv.spawn(Cells.mainCommandExec(c, "stream " + (mirror ? "mirror" : "new") + " " + w + " " + h + " " + kbps + " " + fps
                    + " " + dpi + " " + (hevc ? "hevc" : "avc") + " " + (vbr ? 1 : 0)
                    + (mirror && !ownWords.isEmpty() ? " " + ownWords : "")) + " 2>" + ERR_FILE);
            final Process fp = p;
            LIVE.add(fp);
            Thread live = new Thread(() -> {
                try {
                    fp.waitFor();
                } catch (InterruptedException | RuntimeException ignored) {
                    // the app is stopping, or the helper's binder died (the process is gone then): the entry goes with the process
                } finally {
                    LIVE.remove(fp);
                }
            }, "linkmeter-stream-live");
            live.setDaemon(true);
            live.start();
            // buffered (round 36, audit R3-V5): each picture's 4-byte length was 4 separate reads of the pipe, about 240 system calls a second
            final DataInputStream din = new DataInputStream(new java.io.BufferedInputStream(fp.getInputStream(), 64 * 1024));
            final String[] line = new String[1];
            Thread t = new Thread(() -> line[0] = readLine(din), "linkmeter-stream-head");
            t.setDaemon(true);
            t.start();
            long headUntil = android.os.SystemClock.elapsedRealtime() + 9000;
            long left;
            while (t.isAlive() && (left = headUntil - android.os.SystemClock.elapsedRealtime()) > 0) {
                if (gone != null && gone.get()) {
                    fail(p, why, "ended by a newer request");
                    return null;
                }
                t.join(Math.min(100, left));
            }
            if (line[0] == null) {
                fail(p, why, "the helper did not answer in 9 seconds" + errFile());
                return null;
            }
            if (!line[0].startsWith("LMSTREAM ")) {
                fail(p, why, line[0].startsWith("ERR ") ? line[0].substring(4) : "the helper said: " + line[0] + errFile());
                return null;
            }
            int id = 0;
            String[] f = line[0].split(" ");
            try {
                id = Integer.parseInt(f[1]);
            } catch (RuntimeException e) {
                fail(p, why, "the helper's first line was not understood: " + line[0]);
                return null;
            }
            BuiltInVideo b = new BuiltInVideo(p, din, id, null);
            b.dpi = dpi;
            b.askedWidth = w;
            b.askedHeight = h;
            try {
                if (f.length >= 4) {
                    b.width = Integer.parseInt(f[2]);
                    b.height = Integer.parseInt(f[3]);
                }
                if (f.length >= 6) {
                    b.formatTry = Integer.parseInt(f[4]);
                    b.displayTry = Integer.parseInt(f[5]);
                }
                b.awakeRefused = f.length >= 7 && f[6].equals("0");
            } catch (RuntimeException ignored) {
                // only the display number matters to the stream; the rest is for the Information box
            }
            // A display of its own shows nothing until an app is opened on it, so the caller opens the app first and then waits
            // (awaitFirst); the phone's own screen has something to show at once.
            if (waitFirst && !b.awaitFirst(6000, why, gone)) {
                b.close(); // the helper, and this end of its input pipe
                return null;
            }
            return b;
        } catch (IOException e) {
            fail(p, why, String.valueOf(e.getMessage()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail(p, why, "interrupted");
        }
        return null;
    }

    /** Waits for the first picture. Returns false and says why in {@code why} when none comes. */
    boolean awaitFirst(long ms, StringBuilder why) {
        return awaitFirst(ms, why, null);
    }

    /**
     * As above; gone (may be null) ends the wait at once when it is set (round 41, Mica B2: a newer app request that ended this one no longer
     * depends on the helper's death breaking the read, and waits at most a tenth of a second for it instead of up to 12 s).
     */
    boolean awaitFirst(long ms, StringBuilder why, java.util.concurrent.atomic.AtomicBoolean gone) {
        if (gone != null && gone.get()) {
            why.append("ended by a newer request");
            return false; // round 74 review 1: and no reader is started that would outlive this wait
        }
        final byte[][] pic = new byte[1][];
        final int turn = readTurn.incrementAndGet();
        Thread t = new Thread(() -> {
            synchronized (in) { // round 74: whoever reads the pipe holds it, so a wait that was given up never reads beside the next reader
                if (turn == readTurn.get()) {
                    pic[0] = readPacket(in);
                }
            }
        }, "linkmeter-stream-first");
        t.setDaemon(true);
        t.start();
        long until = android.os.SystemClock.elapsedRealtime() + ms;
        try {
            long left;
            while (t.isAlive() && (left = until - android.os.SystemClock.elapsedRealtime()) > 0) {
                if (gone != null && gone.get()) {
                    why.append("ended by a newer request");
                    return false;
                }
                t.join(Math.min(100, left));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (pic[0] == null) {
            if (ownScreen) {
                why.append(OwnScreen.WHY);
                return false;
            }
            why.append("no first picture in ").append(ms / 1000).append(" seconds").append(errFile());
            return false;
        }
        first = pic[0];
        return true;
    }

    private static void fail(Process p, StringBuilder why, String text) {
        why.append(text);
        if (p != null) {
            Priv.destroy(p);
        }
    }

    private static String errFile() {
        try {
            String t = Priv.run("head -c 240 " + ERR_FILE, 4).out.trim().replace('\n', ' ');
            return t.isEmpty() ? "" : " (" + t + ")";
        } catch (IOException e) {
            return "";
        }
    }

    private static String readLine(InputStream in) {
        StringBuilder sb = new StringBuilder();
        try {
            int x;
            while ((x = in.read()) >= 0) {
                if (x == '\n') {
                    return sb.toString().trim();
                }
                if (sb.length() < 400) {
                    sb.append((char) x);
                }
            }
        } catch (IOException ignored) {
            // the helper ended
        }
        return sb.length() > 0 ? sb.toString() : null;
    }

    // ---- round 74: an app that waits without a picture (HeldApp)

    /** The app's display was made with this density (for {@link HoldRules#fits}). */
    int dpi;

    /**
     * No picture for now: the helper lets the encoder go and keeps the app's display that many seconds. True when it said so. The video's
     * own reader has ended or ends with the packet it is reading ({@link #in} is its lock), so what is still in the pipe is read here.
     */
    boolean hold(int seconds, long ms) {
        heldNote = 0;
        send("h " + seconds);
        return awaitNote(true, ms) == ScreenEncoder.HELD;
    }

    /**
     * The picture again, with a new encoder at the display's own size. Returns {@link ScreenEncoder#RESUMED_AVC} or RESUMED_HEVC, 0 when the
     * helper could not (it has ended then, or must be closed). The first picture is still to come ({@link #awaitFirst}).
     */
    int resume(int kbps, int fps, boolean hevc, boolean vbr, long ms) {
        first = null;
        heldNote = 0;
        send("r " + kbps + " " + fps + " " + (hevc ? "hevc" : "avc") + " " + (vbr ? 1 : 0));
        return awaitNote(false, ms);
    }

    /** A shown-again app ought to give a picture from now on (true), or not yet: an app is being opened on its display (ScreenEncoder "p"). */
    void pictureDue(boolean due) {
        send(due ? "p 1" : "p 0");
    }

    /** A packet length that is no picture but the helper's word about waiting. */
    static boolean isNote(int len) {
        return len == ScreenEncoder.HELD || len == ScreenEncoder.RESUMED_AVC || len == ScreenEncoder.RESUMED_HEVC;
    }

    /** Which wait may read the pipe: a thread of an earlier one that only now gets its turn reads nothing (review 1). */
    private final java.util.concurrent.atomic.AtomicInteger readTurn = new java.util.concurrent.atomic.AtomicInteger();
    /** The picture size that was asked for ({@link #width} is what the encoder took), for {@link HoldRules#fits}. */
    int askedWidth;
    int askedHeight;

    /** The last note about waiting that was read, whoever read it (the video's reader, or {@link #awaitNote}); 0: none since the last ask. */
    private volatile int heldNote;

    void heldNote(int note) {
        heldNote = note;
    }

    /**
     * Reads on until the note comes: that the app waits (held), or that it is shown again. Pictures before it are dropped, and so is the
     * other note: the late answer to a question that was given up. A reader left over from before may read the note first: it is in
     * heldNote then, whoever read it. 0: the helper ended, or it took too long.
     */
    private int awaitNote(boolean held, long ms) {
        final int[] got = new int[1];
        final int turn = readTurn.incrementAndGet();
        Thread t = new Thread(() -> {
            synchronized (in) {
                if (turn != readTurn.get()) {
                    return;
                }
                try {
                    byte[] skip = new byte[16 * 1024];
                    while (heldNote == 0 || (heldNote == ScreenEncoder.HELD) != held) {
                        int len = in.readInt();
                        if (isNote(len)) {
                            heldNote = len;
                        } else if (len > 4 << 20 || (len < 0 && len != ScreenEncoder.WOKEN)) {
                            return;
                        }
                        while (len > 0) {
                            int n = in.read(skip, 0, Math.min(skip.length, len));
                            if (n < 0) {
                                return;
                            }
                            len -= n;
                        }
                    }
                    got[0] = heldNote;
                } catch (IOException | RuntimeException ignored) {
                    // the helper ended
                }
            }
        }, "linkmeter-stream-note");
        t.setDaemon(true);
        t.start();
        try {
            t.join(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return t.isAlive() ? 0 : got[0];
    }

    /** The helper still runs. */
    boolean alive() {
        try {
            return Priv.alive(proc);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** One picture: its 4-byte length, then the bytes (the length is kept in front, so the whole thing can be sent as it is). */
    private byte[] readPacket(DataInputStream in) {
        try {
            int len = in.readInt();
            while (len == 0 || len == ScreenEncoder.WOKEN) {
                len = in.readInt(); // round 44: the helper's sign of life (ScreenEncoder.ALIVE_MS) is not a picture, nor is its note
            }
            if (isNote(len)) {
                heldNote = len; // the app is to wait although it was only just being shown again (or is shown again already): for awaitNote
                return null;
            }
            ownScreen |= len == ScreenEncoder.OWN_SCREEN;
            if (len < 0 || len > (4 << 20)) {
                return null;
            }
            byte[] b = new byte[4 + len];
            b[0] = (byte) (len >>> 24);
            b[1] = (byte) (len >>> 16);
            b[2] = (byte) (len >>> 8);
            b[3] = (byte) len;
            in.readFully(b, 4, len);
            return b;
        } catch (IOException e) {
            return null;
        }
    }

    /** Changes the encoder's bitrate while it runs. */
    void setBitrate(long bps) {
        send("b " + bps);
    }

    /** Asks for a keyframe now. */
    void keyframe() {
        send("k");
    }

    private synchronized void send(String line) { // the picture pump and its still watch both send (round 36)
        try {
            cmd.write((line + "\n").getBytes(StandardCharsets.US_ASCII));
            cmd.flush();
        } catch (IOException ignored) {
            // the helper is gone: the video loop notices
        }
    }

    void close() {
        try {
            cmd.close(); // round 57 (S5): the write end of the helper's input pipe is a file descriptor of this app
        } catch (IOException | RuntimeException ignored) {
            // already gone
        }
        Priv.destroy(proc); // never throws; also closes its output pipe and lets Shizuku's list forget it
    }
}
