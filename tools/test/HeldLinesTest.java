package com.tj.linkmeter;

import java.util.Arrays;
import java.util.List;

public final class HeldLinesTest {
    private static int checks;
    private static int failed;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    public static void main(String[] a) {
        HeldLines h = new HeldLines();
        check(h.isEmpty() && h.drain(0).isEmpty(), "nothing held");
        h.add("d 10 20", 1000);
        h.add("m 11 21", 1010);
        h.add("u 11 21", 1050);
        check(h.drain(1500).equals(Arrays.asList("d 10 20", "m 11 21", "u 11 21")), "a tap while reconnecting is sent once it is up");
        check(h.isEmpty(), "drained");
        h.add("d 10 20", 1000);
        h.add("u 10 20", 1050);
        check(h.drain(1000 + HeldLines.MAX_AGE_MS + 1).isEmpty(), "too old: dropped whole");
        h.add("d 1 1", 0);
        h.add("m 2 2", 100);
        h.add("m 3 3", 3000);
        h.add("u 3 3", 3100);
        h.add("d 5 5", 3200);
        h.add("u 5 5", 3250);
        check(h.drain(3300).equals(Arrays.asList("d 5 5", "u 5 5")), "an old drag's late moves never go without its down");
        h.add("d 1 1", 1000);
        h.add("m 2 2", 1100);
        List<String> mid = h.drain(1200);
        check(mid.equals(Arrays.asList("d 1 1", "m 2 2")), "a finger still down: sent so far, the rest follows live");
        h.add("t 6869", 1000);
        h.add("k 66 s", 1100);
        check(h.drain(1200).equals(Arrays.asList("t 6869", "k 66 s")), "typing held too, in order");
        h.add("t 61", 0);
        check(h.drain(5000).isEmpty(), "old typing dropped");
        h.add("d 1 1", 1000);
        h.add("m 2 2", 1000 + HeldLines.MAX_AGE_MS + 500);
        h.add("u 2 2", 1000 + HeldLines.MAX_AGE_MS + 600);
        check(h.drain(1000 + HeldLines.MAX_AGE_MS + 700).isEmpty(), "down too old: its moves and lift dropped too");
        h.add("d 1 1", 4000);
        h.add("m 2 2", 4010);
        h.add("u 2 2", 9000);
        check(h.drain(4100).equals(Arrays.asList("d 1 1", "m 2 2", "u 2 2")), "a sent down always gets its lift (no finger stuck down)");
        for (int i = 0; i < HeldLines.MAX_LINES + 50; i++) {
            h.add("m " + i + " 0", 100);
        }
        check(h.drain(200).isEmpty(), "capped, and moves with no down never go");
        h.add("", 1);
        h.add(null, 1);
        check(h.isEmpty(), "empty lines are not held");
        check(HeldLines.isTouch("d 1 2") && HeldLines.isTouch("u 3 4") && !HeldLines.isTouch("k 4") && !HeldLines.isTouch("dx"), "touch lines");
        h.add("d 1 1", 10);
        check(h.hasFresh(10) && h.hasFresh(10 + HeldLines.MAX_AGE_MS), "a line is fresh for its whole life");
        check(!h.hasFresh(11 + HeldLines.MAX_AGE_MS), "then no longer: no retry is scheduled for it (round 41)");
        h.clear();
        check(!h.hasFresh(10), "nothing held: nothing fresh");
        check(h.isEmpty(), "clear");
        System.out.println(checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
