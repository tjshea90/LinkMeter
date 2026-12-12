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
 * skips) goes out after 1 s with nothing sent, and the video head says "X-Caps: beat", so a tablet of this round can read with a 6 s
 * limit and reconnect at once when the link is gone. Four bytes a second; no wake-ups while pictures flow.
 *
 * Every write of the video (a picture, an error, this beat) holds {@link #lock}, so a beat never lands in the middle of a picture.
 */
final class VideoBeat implements Runnable {
    static final long IDLE_MS = 1000;
    static final String CAP = "beat";

    final Object lock = new Object();
    private final OutputStream out;
    private final AtomicBoolean gone;
    private final java.net.Socket sock;
    private volatile long lastWrite = SystemClock.elapsedRealtime();
    private volatile boolean stopped;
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

    void stop() {
        stopped = true;
        thread.interrupt();
    }

    @Override
    public void run() {
        byte[] zero = new byte[4];
        while (!stopped && !gone.get() && !sock.isClosed()) {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                return;
            }
            if (SystemClock.elapsedRealtime() - lastWrite < IDLE_MS) {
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
                    return; // the picture's own next write finds the closed connection
                }
                lastWrite = SystemClock.elapsedRealtime();
            }
        }
    }
}
