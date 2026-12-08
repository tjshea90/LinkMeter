package com.tj.linkmeter;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;

/** Tests PacketCutter, the phone's rule for when to send what screenrecord has written. Not part of the app. */
public final class PacketCutterTest {
    private static int checks;
    private static int fails;

    private PacketCutterTest() {}

    private static void eq(Object want, Object got, String what) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            fails++;
            System.out.println("FAIL " + what + ": wanted " + want + " but got " + got);
        }
    }

    private static List<byte[]> run(Object[] script) throws Exception {
        final LinkedBlockingQueue<byte[]> q = new LinkedBlockingQueue<>();
        final List<byte[]> out = new ArrayList<>();
        Thread feeder = new Thread(() -> {
            try {
                for (Object o : script) {
                    if (o instanceof Integer) {
                        Thread.sleep((Integer) o);
                    } else {
                        q.put((byte[]) o);
                    }
                }
            } catch (InterruptedException ignored) {
                // test over
            }
        });
        feeder.start();
        long total = PacketCutter.pump(q, out::add);
        long sum = 0;
        for (byte[] b : out) {
            sum += b.length;
        }
        eq(total, sum, "every byte seen is sent");
        feeder.join();
        return out;
    }

    private static byte[] n(int len, int fill) {
        byte[] b = new byte[len];
        java.util.Arrays.fill(b, (byte) fill);
        return b;
    }

    public static void main(String[] a) throws Exception {
        // two small pieces close together are one packet; a pause makes the next one a new packet
        List<byte[]> r = run(new Object[] {n(100, 1), n(100, 2), 60, n(50, 3), PacketCutter.END});
        eq(2, r.size(), "small pieces close together join, a pause splits");
        eq(200, r.get(0).length, "first packet");
        eq(50, r.get(1).length, "second packet");
        eq(1, r.get(0)[0], "order kept (first)");
        eq(2, r.get(0)[100], "order kept (second)");

        // END alone: nothing is sent
        r = run(new Object[] {PacketCutter.END});
        eq(0, r.size(), "an empty stream sends nothing");

        // the last bytes before END are not lost
        r = run(new Object[] {n(10, 7), PacketCutter.END});
        eq(1, r.size(), "bytes before END are sent");
        eq(10, r.get(0).length, "length");

        // a big piece waits longer for its tail: a gap of 8 ms does not split it (QUIET_BIG_MS = 12), a 60 ms gap does
        r = run(new Object[] {n(5000, 1), 8, n(2000, 2), 80, n(5000, 3), PacketCutter.END});
        eq(2, r.size(), "big piece: a short gap joins its tail, a long one splits");
        eq(7000, r.get(0).length, "joined");

        // over 2 MB is sent without waiting for quiet
        r = run(new Object[] {n(1 << 20, 1), n(1 << 20, 1), n(1 << 20, 1), PacketCutter.END});
        long sum = 0;
        for (byte[] b : r) {
            sum += b.length;
            eq(true, b.length <= (3 << 20), "no packet bigger than the pile limit plus one chunk");
        }
        eq(3 << 20, sum, "all of it arrives");

        // many small pieces with gaps shorter than the quiet time are one packet
        Object[] s = new Object[40];
        for (int i = 0; i < 39; i += 2) {
            s[i] = n(20, i);
            s[i + 1] = 1;
        }
        s[39] = PacketCutter.END;
        r = run(s);
        eq(true, r.size() <= 3, "a steady trickle is not cut into twenty packets (got " + r.size() + ")");

        System.out.println(checks + " checks, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }
}
