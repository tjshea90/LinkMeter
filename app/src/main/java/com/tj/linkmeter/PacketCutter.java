package com.tj.linkmeter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Pure Java (no Android classes), so it is tested on a computer: tools/test/PacketCutterTest.java.
 *
 * Phone side. Decides when the bytes screenrecord has written so far are sent to the tablet as one packet: when the pipe has
 * been quiet for a moment, or when a lot has piled up. The old loop looked at the pipe every millisecond (a thousand wake-ups a
 * second while video ran, and on a phone whose CPU is held back by Android's Battery saver the loop itself arrived late and
 * cut pictures in two). This one WAITS on a queue that the reader thread fills, so the thread sleeps until bytes arrive, wakes
 * at once when they do, and uses no CPU in between.
 */
final class PacketCutter {
    private PacketCutter() {}

    /** Put on the queue by the reader when the pipe ended (the process stopped or was destroyed). */
    static final byte[] END = new byte[0];

    /** Up to this many bytes, a picture is written by screenrecord in one go and reaches us in one piece. */
    static final int ONE_PIECE = 3000;
    /** Quiet time after a small piece, in milliseconds. */
    static final int QUIET_SMALL_MS = 3;
    /** Quiet time after a big piece (its other pieces can arrive with gaps on a busy phone), in milliseconds. */
    static final int QUIET_BIG_MS = 12;
    /** A packet is sent at the latest when this much has piled up. */
    static final int MAX_PACKET = 2 << 20;

    interface Sink {
        void packet(byte[] bytes) throws IOException;
    }

    /**
     * Takes chunks from the queue until END arrives, and passes them on as packets. Returns the number of bytes seen.
     * Chunks are never empty except END.
     */
    static long pump(BlockingQueue<byte[]> q, Sink sink) throws IOException, InterruptedException {
        ByteArrayOutputStream acc = new ByteArrayOutputStream(128 * 1024);
        long total = 0;
        while (true) {
            byte[] c = q.take();
            if (c == END) {
                return total;
            }
            acc.write(c, 0, c.length);
            total += c.length;
            while (true) {
                if (acc.size() > MAX_PACKET) {
                    flush(acc, sink);
                    break;
                }
                byte[] n = q.poll(acc.size() < ONE_PIECE ? QUIET_SMALL_MS : QUIET_BIG_MS, TimeUnit.MILLISECONDS);
                if (n == null) { // quiet: what has arrived is one packet
                    flush(acc, sink);
                    break;
                }
                if (n == END) {
                    flush(acc, sink);
                    return total;
                }
                acc.write(n, 0, n.length);
                total += n.length;
            }
        }
    }

    private static void flush(ByteArrayOutputStream acc, Sink sink) throws IOException {
        byte[] pkt = acc.toByteArray();
        acc.reset();
        sink.packet(pkt);
    }
}
