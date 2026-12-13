package com.tj.linkmeter;

import android.os.SystemClock;

import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Phone: a sign of life on a live video while the picture is still (round 43, Mica D1/C4, Claude audit S1). The encoder sends nothing
 * when the screen does not change (it repeats the last picture only a few times), so the tablet read with no time limit: a hotspot
 * that dropped the connection without a word left the tablet waiting on a frozen picture until TCP gave up, tens of seconds later (the
 * "slow connection" and frozen picture of the phone probe). Now an empty packet (length 0, which every tablet since the first version
 * skips) goes out after 2 s with nothing sent (1 s until round 44), and the video head says "X-Caps: beat", so a tablet of this round
 * reads with a time limit (VideoStream.BEAT_TIMEOUT_MS, 8 s) and reconnects at once when the link is gone. Two bytes a second; it sleeps
 * until the beat is due, at most 1 s at a time (for the helper check below).
 *
 * <p>Round 44 (Mica F1, a different way): the beat alone could not tell a still screen from a built-in helper that hung, because the
 * beat comes from this app, not from the helper. The helper now sends its own sign of life on a still screen (ScreenEncoder.ALIVE_MS),
 * and once {@link #watchHelper()} was called, a helper silent for {@link #HELPER_SILENT_MS} while the pump waits on it ends the video: the connection is closed,
 * the video's watch thread ends the helper, and the tablet starts a new video. A beat that cannot be written ends the video too, at
 * once, instead of waiting for the next picture to find the closed connection.
 *
 * Every write of the video (a picture, an error, this beat) holds {@link #lock}, so a beat never lands in the middle of a picture.
 */
final class VideoBeat implements Runnable {
    static final long IDLE_MS = 2000;
    /** Round 44: a built-in helper this long without a picture or a sign of life has hung (its sign of life comes every 2 s). */
    static final long HELPER_SILENT_MS = 10000;
    static final String CAP = "beat";

    final Object lock = new Object();
    private final OutputStream out;
    private final AtomicBoolean gone;
    private final java.net.Socket sock;
    private volatile long lastWrite = SystemClock.elapsedRealtime();
    private volatile boolean stopped;
    private volatile boolean watching;
    private volatile long helperSeen;
    private volatile boolean reading; // pre-release R3: silence counts only while the pump waits on the helper, not while it writes
    /** Round 44: why the beat ended the video ("" when it did not), for the Probe's last videos (VideoRing). */
    volatile String endWhy = "";
    private final Thread thread;

    VideoBeat(OutputStream out, java.net.Socket sock, AtomicBoolean gone) {
        this.out = out;
        this.sock = sock;
        this.gone = gone;
        thread = new Thread(this, "linkmeter-video-beat");
        thread.setDaemon(true);
    }

    void start() {
        thread.start();
    }

    /** Called (holding the lock) after each packet was written. */
    void wrote() {
        lastWrite = SystemClock.elapsedRealtime();
    }

    /** Round 44: from now on the built-in helper must show signs of life (pictures or its own ticks); see {@link #HELPER_SILENT_MS}. */
    void watchHelper() {
        helperSeen = SystemClock.elapsedRealtime();
        watching = true;
    }

    /** Round 44: the built-in helper sent a picture or its own sign of life. */
    void helperAlive() {
        reading = false;
        helperSeen = SystemClock.elapsedRealtime();
    }

    /** Pre-release R3: the pump now waits for the helper (a slow hotspot that holds up the pump's writes is not the helper's silence). */
    void reading() {
        helperSeen = SystemClock.elapsedRealtime();
        reading = true;
    }

    void stop() {
        stopped = true;
        thread.interrupt();
    }

    @Override
    public void run() {
        byte[] zero = new byte[4];
        while (!stopped && !gone.get() && !sock.isClosed()) {
            long now = SystemClock.elapsedRealtime();
            long wait = Math.max(50, Math.min(lastWrite + IDLE_MS - now, 1000)); // sleep until the beat is due, at most 1 s (the helper check)
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                return;
            }
            now = SystemClock.elapsedRealtime();
            if (watching && reading && now - helperSeen > HELPER_SILENT_MS) {
                endWhy = "the helper sent nothing for " + HELPER_SILENT_MS / 1000 + " s";
                end(); // the helper hung: the watch thread ends it when the connection closes, and the tablet starts again
                return;
            }
            if (now - lastWrite < IDLE_MS) {
                continue;
            }
            synchronized (lock) {
                if (stopped || gone.get() || sock.isClosed()) {
                    return;
                }
                try {
                    out.write(zero);
                    out.flush();
                } catch (IOException e) {
                    endWhy = "the link was lost (a sign of life could not be sent)";
                    end(); // round 44: the link is gone; end the video now, not at the next picture (none comes on a still screen)
                    return;
                }
                lastWrite = SystemClock.elapsedRealtime();
            }
        }
    }

    private void end() {
        gone.set(true);
        try {
            sock.close(); // the video's watch thread then sees the end and ends the helper or screenrecord
        } catch (IOException ignored) {
            // already closed
        }
    }
}
