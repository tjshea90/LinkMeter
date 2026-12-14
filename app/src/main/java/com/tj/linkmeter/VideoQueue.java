package com.tj.linkmeter;

import java.util.ArrayDeque;
import java.util.Iterator;

/**
 * Pure Java (no Android classes), so it is tested on a computer: tools/test/VideoQueueTest.java.
 *
 * Phone, round 47 (Tj: Run app "sometimes fast and smooth, right now laggy"). The built-in engine's pictures used to go straight from
 * the helper's pipe to the tablet's socket, one after the other. When the Wi-Fi link was a little slower than the video, every queue on
 * the way (the helper's pipe, the phone's send queue) filled up and stayed full, and the tablet showed the app half a second or more
 * late, for as long as the slow spell lasted, with no blur to give it away. Now one thread reads the helper's pipe all the time (so it
 * never holds pictures) and puts each picture here with the time it came out of the encoder; the thread that writes to the tablet takes
 * them from here. When the oldest picture waiting has waited longer than {@link #LAG_MS}, the pictures in between are no longer worth
 * sending: the writer jumps to the newest keyframe in the queue, or, with none there, drops what waits and asks the encoder for a
 * keyframe ({@link #takeKeyAsk()}), and sends nothing until one comes. A keyframe needs no earlier picture, so the tablet's picture
 * jumps from slightly old to current instead of staying late. A picture is never cut or sent in part, and a keyframe is never dropped
 * unless a newer one is already waiting.
 */
final class VideoQueue {
    /** A picture that has waited this long to be sent is too late to be worth showing (a sixth of a second or so is not seen as lag). */
    static final long LAG_MS = 250;
    /** While skipping, the keyframe is asked for again after this long (the encoder may not have had a new picture to make it from). */
    static final long KEY_WAIT_MS = 1000;
    /**
     * After a skip, no new one for this long: the pictures after the keyframe it jumped to are about as late as it was, and they are
     * the newest there are; dropping them too would only wait for yet another keyframe. Meanwhile the bitrate is cut (BitrateGovernor.onSkip).
     */
    static final long SKIP_GAP_MS = 1000;
    /** More than this waiting at once is a link that is gone, not slow: everything waiting is dropped and a keyframe is awaited. */
    static final long MAX_BYTES = 4L << 20;

    /**
     * The phone's send queue for a video of this bitrate, in bytes to ask for (Android doubles what is asked): about a sixth of a second
     * of the video at the bitrate chosen, never under 32 KB (a keyframe and Wi-Fi's own bunching need room) nor over 128 KB (the old
     * flat size, which held 0.7 s of a 3 Mbit/s video when the link was too slow).
     */
    static int sendBuffer(long capBps) {
        return (int) Math.max(32 * 1024, Math.min(128 * 1024, capBps / 128));
    }

    /** One whole encoded picture, with its 4-byte length in front, ready to write. */
    static final class Pic {
        final byte[] buf;
        final int len;
        final boolean key;
        final long at;

        Pic(byte[] buf, int len, boolean key, long at) {
            this.buf = buf;
            this.len = len;
            this.key = key;
            this.at = at;
        }
    }

    private final ArrayDeque<Pic> q = new ArrayDeque<>();
    private long bytes;
    private boolean closed;
    private boolean skipping;
    private boolean askKey;
    private long keyAskAt;
    private long lastSkipAt;
    private int skips;
    private int dropped;
    private long worstWait;

    /** The reading thread: one more picture from the encoder. */
    synchronized void put(Pic p) {
        if (closed) {
            return;
        }
        q.addLast(p);
        bytes += p.len;
        if (bytes > MAX_BYTES) {
            dropAll(p.at); // the writer has been stuck for a long time: keep nothing, wait for a keyframe
        }
        notifyAll();
    }

    /** The reading thread ended (the helper is gone): the writer ends once what waits is handled. */
    synchronized void close() {
        closed = true;
        notifyAll();
    }

    synchronized boolean closed() {
        return closed;
    }

    synchronized boolean closedAndEmpty() {
        return closed && q.isEmpty();
    }

    /** Waits at most {@code ms} for a picture (or the end). */
    synchronized void await(long ms) throws InterruptedException {
        if (q.isEmpty() && !closed) {
            wait(Math.max(1, ms));
        }
    }

    /**
     * The writer: the picture to send now, or null when there is none to send yet (nothing waits, or the queue is skipping to a
     * keyframe that has not come).
     */
    synchronized Pic next(long now) {
        Pic head = q.peekFirst();
        if (head == null) {
            return null;
        }
        long wait = now - head.at;
        worstWait = Math.max(worstWait, wait);
        if (!skipping && wait > LAG_MS && (skips == 0 || now - lastSkipAt >= SKIP_GAP_MS)) {
            Pic key = newestKey();
            if (key == head) {
                // the late picture is itself the clean one and no newer one waits: it goes (dropping it would only wait longer)
                return take();
            }
            skips++;
            lastSkipAt = now;
            if (key != null) {
                dropBefore(key);
                return take();
            }
            dropAll(now);
            return null;
        }
        if (skipping) {
            Pic key = newestKey();
            if (key != null) {
                dropBefore(key);
                skipping = false;
                lastSkipAt = now; // the gap counts from the fresh start
                return take();
            }
            dropped += q.size();
            q.clear();
            bytes = 0;
            if (now - keyAskAt >= KEY_WAIT_MS) {
                askKey = true;
                keyAskAt = now;
            }
            return null;
        }
        return take();
    }

    /** True once after the queue started skipping (or asked again): the encoder should make a keyframe now. */
    synchronized boolean takeKeyAsk() {
        boolean a = askKey;
        askKey = false;
        return a;
    }

    synchronized boolean skipping() {
        return skipping;
    }

    synchronized int skips() {
        return skips;
    }

    synchronized int dropped() {
        return dropped;
    }

    /** The longest any picture waited to be sent since the last call (for the Run app numbers), in ms. */
    synchronized long takeWorstWait() {
        long w = worstWait;
        worstWait = 0;
        return w;
    }

    private Pic take() {
        Pic p = q.pollFirst();
        if (p != null) {
            bytes -= p.len;
        }
        return p;
    }

    private Pic newestKey() {
        Iterator<Pic> it = q.descendingIterator();
        while (it.hasNext()) {
            Pic p = it.next();
            if (p.key) {
                return p;
            }
        }
        return null;
    }

    private void dropBefore(Pic key) {
        while (!q.isEmpty() && q.peekFirst() != key) {
            take();
            dropped++;
        }
    }

    private void dropAll(long now) {
        Pic key = newestKey();
        if (key != null) {
            dropBefore(key); // a keyframe already waiting is the fresh start
            return;
        }
        dropped += q.size();
        q.clear();
        bytes = 0;
        skipping = true;
        askKey = true;
        keyAskAt = now;
    }
}
