package com.tj.linkmeter;

/** Tests VideoQueue, the phone's rule for pictures that waited too long to be sent (round 47). Not part of the app. */
public final class VideoQueueTest {
    private static int checks;
    private static int fails;

    private VideoQueueTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    private static VideoQueue.Pic pic(int n, boolean key, long at) {
        return new VideoQueue.Pic(new byte[] {(byte) n}, 1000, key, at);
    }

    private static int id(VideoQueue.Pic p) {
        return p == null ? -1 : p.buf[0];
    }

    public static void main(String[] a) {
        // a link that keeps up: every picture goes, in order, nothing dropped, nothing asked
        VideoQueue q = new VideoQueue();
        long t = 10_000;
        boolean inOrder = true;
        for (int i = 0; i < 100; i++) {
            t += 16;
            q.put(pic(i % 100, i == 0, t));
            VideoQueue.Pic p = q.next(t + 3);
            inOrder &= id(p) == i % 100;
        }
        yes(inOrder && q.skips() == 0 && q.dropped() == 0 && !q.takeKeyAsk(), "a link that keeps up sends everything in order");
        yes(q.next(t + 5) == null, "an empty queue gives nothing");

        // a short hold-up (a keyframe that takes 200 ms to leave): the pictures behind it wait under the limit and all go
        q = new VideoQueue();
        t = 10_000;
        for (int i = 0; i < 12; i++) {
            q.put(pic(i, false, t + i * 16));
        }
        int sent = 0;
        while (q.next(t + 200) != null) {
            sent++;
        }
        yes(sent == 12 && q.skips() == 0, "a 0.2 s hold-up drops nothing (" + sent + " sent)");

        // a long hold-up with a keyframe waiting in the queue: everything before the newest keyframe goes, the keyframe is next
        q = new VideoQueue();
        t = 10_000;
        for (int i = 0; i < 30; i++) {
            q.put(pic(i, i == 10 || i == 20, t + i * 16));
        }
        VideoQueue.Pic p = q.next(t + 600);
        yes(id(p) == 20 && p.key, "jumps to the newest keyframe (" + id(p) + ")");
        yes(q.skips() == 1 && q.dropped() == 20, "counts one skip and 20 dropped (" + q.skips() + ", " + q.dropped() + ")");
        yes(id(q.next(t + 601)) == 21, "and goes on from there");
        yes(!q.takeKeyAsk(), "no keyframe asked for: one was there");
        int rest = 0;
        while (q.next(t + 602) != null) {
            rest++;
        }
        yes(rest == 8 && q.skips() == 1, "the late pictures after the keyframe all go: no second skip within a second (" + rest + ")");
        q.put(pic(50, false, t + 700));
        q.put(pic(51, false, t + 1690)); // the encoder still makes pictures
        yes(q.next(t + 1700) == null && q.skips() == 2, "a picture that is late again after the gap is a new skip");

        // a long hold-up with no keyframe waiting: drops everything, asks for a keyframe, sends nothing until it comes
        q = new VideoQueue();
        t = 10_000;
        for (int i = 0; i < 30; i++) {
            q.put(pic(i, false, t + i * 16));
        }
        yes(q.next(t + 600) == null && q.skipping(), "nothing to send while it waits for a keyframe");
        yes(q.takeKeyAsk() && !q.takeKeyAsk(), "asks for a keyframe once");
        q.put(pic(40, false, t + 610));
        yes(q.next(t + 611) == null && q.dropped() == 31, "an ordinary picture is dropped while skipping (" + q.dropped() + ")");
        yes(!q.takeKeyAsk(), "not asked again at once");
        q.put(pic(41, false, t + 1700));
        yes(q.next(t + 1701) == null && q.takeKeyAsk(), "asked again after a second without one");
        q.put(pic(42, true, t + 1720));
        q.put(pic(43, false, t + 1736));
        yes(id(q.next(t + 1740)) == 42 && !q.skipping(), "the keyframe ends the skip");
        yes(id(q.next(t + 1741)) == 43, "and the pictures after it go");
        yes(q.skips() == 1, "one skip (" + q.skips() + ")");

        // an old keyframe at the head with no newer one: it goes (it is the clean picture the tablet needs)
        q = new VideoQueue();
        q.put(pic(1, true, 10_000));
        q.put(pic(2, false, 10_016));
        yes(id(q.next(10_500)) == 1 && q.skips() == 0, "a late keyframe with nothing newer is sent, not dropped");

        // far too much waiting (the writer stuck): the queue empties itself on the reading side and awaits a keyframe
        q = new VideoQueue();
        t = 10_000;
        for (int i = 0; i < 5000; i++) {
            q.put(pic(i % 100, false, t + i));
        }
        yes(q.skipping() && q.dropped() > 4000, "more than 4 MB waiting is dropped (" + q.dropped() + ")");

        // close: the writer sees the end once the queue is empty
        q = new VideoQueue();
        q.put(pic(1, true, 10_000));
        q.close();
        yes(!q.closedAndEmpty() && id(q.next(10_001)) == 1 && q.closedAndEmpty(), "closed and empty only after the last picture");
        q = new VideoQueue();
        q.put(pic(1, true, 10_000));
        q.put(pic(2, false, 10_010));
        q.release();
        yes(q.closedAndEmpty() && q.next(10_020) == null, "release lets go of what waited");

        // pre-release R3: a late keyframe at the front is sent, and the pictures right behind it are not dropped at once
        q = new VideoQueue();
        t = 20_000;
        q.put(pic(1, true, t));
        for (int i = 2; i <= 11; i++) {
            q.put(pic(i, false, t + i * 16));
        }
        yes(id(q.next(t + 400)) == 1 && q.skips() == 0, "R3: the late keyframe goes");
        yes(id(q.next(t + 420)) == 2 && q.dropped() == 0 && !q.skipping(), "R3: the next picture goes too, nothing dropped, no keyframe asked");
        yes(!q.takeKeyAsk(), "R3: no keyframe asked for");

        // pre-release R4: a screen that stopped (the newest picture is old) is not skipped: no keyframe would come
        q = new VideoQueue();
        t = 30_000;
        q.put(pic(1, true, t));
        yes(id(q.next(t + 1)) == 1, "R4: start");
        for (int i = 2; i <= 6; i++) {
            q.put(pic(i, false, t + i * 16));
        }
        yes(id(q.next(t + 900)) == 2 && q.skips() == 0 && !q.skipping(), "R4: the last pictures of a still screen are sent, late or not");
        int sentR4 = 1;
        while (q.next(t + 901) != null) {
            sentR4++;
        }
        yes(sentR4 == 5 && q.dropped() == 0, "R4: all five went (" + sentR4 + ")");
        // but a screen still moving is skipped
        for (int i = 7; i <= 40; i++) {
            q.put(pic(i, false, t + 1000 + i * 16));
        }
        yes(q.next(t + 1000 + 40 * 16 + 5) == null && q.skipping() && q.takeKeyAsk(), "R4: a screen still moving is skipped and a keyframe asked for");

        // pre-release R5: over 4 MB with a keyframe at the front, everything goes and a keyframe is awaited
        q = new VideoQueue();
        t = 40_000;
        q.put(pic(1, true, t));
        for (int i = 0; i < 5000; i++) {
            q.put(pic(i % 100, false, t + i));
        }
        yes(q.skipping() && q.takeKeyAsk(), "R5: a keyframe at the front does not keep the queue growing past 4 MB");

        // pre-release R8: with Smart bitrate off the gap between skips is longer
        q = new VideoQueue(VideoQueue.SKIP_GAP_FIXED_MS);
        t = 50_000;
        for (int i = 0; i < 30; i++) {
            q.put(pic(i, i == 10, t + i * 16));
        }
        yes(id(q.next(t + 600)) == 10 && q.skips() == 1, "R8: first skip");
        for (int i = 30; i < 300; i++) {
            q.put(pic(i, false, t + 600 + (i - 30) * 16));
        }
        long at = t + 600 + 270 * 16 + 5;
        int n = 0;
        while (q.next(at) != null) {
            n++;
        }
        yes(q.skips() == 1, "R8: no second skip within five seconds with Smart bitrate off (" + q.skips() + ")");
        q = new VideoQueue();
        q.close();
        q.put(pic(2, false, 10_002));
        yes(q.next(10_003) == null, "nothing is taken in after close");

        // the longest wait is reported and reset
        q = new VideoQueue();
        q.put(pic(1, true, 10_000));
        q.next(10_120);
        yes(q.takeWorstWait() == 120 && q.takeWorstWait() == 0, "the longest wait is reported once");

        yes(VideoQueue.sendBuffer(3_000_000) == 32 * 1024, "3 Mbit/s: 32 KB (" + VideoQueue.sendBuffer(3_000_000) + ")");
        yes(VideoQueue.sendBuffer(6_000_000) == 46875, "6 Mbit/s: about 46 KB");
        yes(VideoQueue.sendBuffer(12_000_000) == 93750 && VideoQueue.sendBuffer(50_000_000) == 128 * 1024, "never over 128 KB");
        yes(VideoQueue.sendBuffer(500_000) == 32 * 1024, "never under 32 KB");

        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
