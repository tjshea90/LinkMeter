package com.tj.linkmeter;

/** Round 44 (Mica F12): the Probe's list of the last videos. */
public class VideoRingTest {
    static int fail;
    static int n;

    static void ok(String what, boolean c) {
        n++;
        if (!c) {
            fail++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] a) {
        VideoRing ring = new VideoRing();
        ok("empty", ring.report().equals("none since LinkMeter started"));
        VideoRing.Rec r = new VideoRing.Rec(1000);
        r.engine = "built-in H.264";
        r.firstMs = 640;
        r.end = "the link was lost";
        String l = VideoRing.line(r, 1000 + 75000, "10:00:00");
        ok("line " + l, l.equals("10:00:00 screen, built-in H.264, first picture 640 ms, 75 s, the link was lost"));
        VideoRing.Rec s = new VideoRing.Rec(0);
        s.oldLate = true;
        String m = VideoRing.line(s, 4200, "10:01:00");
        ok("no picture " + m, m.equals("10:01:00 screen, not started, no picture, 4.2 s, ended (an earlier video was still ending)"));
        VideoRing.Rec t = new VideoRing.Rec(0);
        t.end = "xé";
        ok("minutes and plain letters", VideoRing.line(t, 185000, "c").equals("c screen, not started, no picture, 3 min 5 s, x "));
        VideoRing.Rec w = new VideoRing.Rec(0);
        w.kind = "app Claude";
        w.woken = 2;
        ok("round 61: a display found asleep is said", VideoRing.line(w, 5000, "c").equals("c app Claude, not started, no picture, 5.0 s, display woken 2x, ended"));
        for (int i = 0; i < 25; i++) {
            ring.add("v" + i);
        }
        String rep = ring.report();
        ok("keeps 20", rep.split("\n").length == 20);
        ok("oldest first", rep.startsWith("v5\n") && rep.endsWith("\nv24"));
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            big.append('x');
        }
        VideoRing.Rec u = new VideoRing.Rec(0);
        u.end = big.toString();
        ok("cut at 240", VideoRing.line(u, 0, "c").length() == 240);
        System.out.println("VideoRingTest: " + n + " checks, " + fail + " failed");
        if (fail > 0) {
            System.exit(1);
        }
    }
}
