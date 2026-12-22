package com.tj.linkmeter;

/** Round 61: the display an app of Run app runs on must not fall asleep under an idle app (Tj: "the screen turns black"). */
public class DisplayAwakeRulesTest {
    static int fail;
    static int n;

    static void ok(String what, boolean c) {
        n++;
        if (!c) {
            fail++;
            System.out.println("FAIL " + what);
        }
    }

    /** A pretend phone: the app's display sleeps by itself after its timeout unless something keeps it awake. */
    static final class Phone {
        final long timeout;
        /** A lock on the display really holds it. */
        final boolean lockWorks;
        /** This Android can say whether a display is awake. */
        final boolean canSay;
        boolean displayAwake = true;
        boolean phoneAwake = true;
        /** Something puts the display to sleep again right after every wake. */
        boolean stubborn;
        long lastUse;
        int signals;
        int wakes;
        int looks;
        long worstBlack;
        long blackSince = -1;

        Phone(long timeout, boolean lockWorks, boolean canSay) {
            this.timeout = timeout;
            this.lockWorks = lockWorks;
            this.canSay = canSay;
        }

        void clock(long now, boolean lock) {
            if (displayAwake && ((!(lock && lockWorks) && now - lastUse >= timeout) || stubborn)) {
                displayAwake = false;
                blackSince = now;
            }
            if (!displayAwake) {
                worstBlack = Math.max(worstBlack, now - blackSince);
            }
        }

        /** What DisplayAwake.tick does with the rules, against this phone. */
        void tick(DisplayAwakeRules r, long now, boolean still) {
            if (!r.due(now, still)) {
                return;
            }
            looks++;
            Boolean mine = canSay ? displayAwake : null;
            int todo = r.step(mine, Boolean.FALSE.equals(mine) ? (Boolean) phoneAwake : null);
            if (todo == DisplayAwakeRules.SIGNAL) {
                signals++;
                lastUse = now;
            } else if (todo == DisplayAwakeRules.WAKE) {
                wakes++;
                displayAwake = true;
                blackSince = -1;
                lastUse = now;
            }
        }
    }

    /** An hour of an app nobody touches; the helper's loop comes round every 2 s on a still picture. */
    static Phone idleHour(Phone p, boolean lock, boolean still) {
        DisplayAwakeRules r = new DisplayAwakeRules(lock, 0);
        for (long now = 0; now <= 3_600_000; now += still ? 2000 : 33) {
            p.clock(now, lock);
            p.tick(r, now, still);
        }
        return p;
    }

    public static void main(String[] a) {
        // the bug, for the record: without any of this the display goes black one timeout after the last touch and stays black
        Phone old = new Phone(120_000, false, true);
        for (long now = 0; now <= 3_600_000; now += 2000) {
            old.clock(now, true); // LinkMeter's old lock held only the phone's own screen
        }
        ok("the old way goes black", !old.displayAwake && old.worstBlack > 3_400_000);

        // Android 17 with the lock: never black, and nothing but a look every 4 s
        Phone p = idleHour(new Phone(120_000, true, true), true, true);
        ok("lock holds: awake", p.displayAwake && p.worstBlack == 0);
        ok("lock holds: no signals, no wakes", p.signals == 0 && p.wakes == 0);
        ok("lock holds: looks every 4 s at most", p.looks <= 3_600_000 / DisplayAwakeRules.LOOK_MS + 1);
        p = idleHour(new Phone(120_000, true, true), true, false);
        ok("a playing video with the lock costs nothing", p.looks == 0 && p.displayAwake);

        // the lock is refused: the signals alone keep it awake, also with the shortest timeout Android allows, still or playing
        for (long timeout : new long[] {10_000, 15_000, 30_000, 120_000}) {
            for (boolean still : new boolean[] {true, false}) {
                for (boolean canSay : new boolean[] {true, false}) {
                    p = idleHour(new Phone(timeout, false, canSay), false, still);
                    ok("no lock, timeout " + timeout + " still " + still + " canSay " + canSay, p.displayAwake && p.worstBlack == 0 && p.wakes == 0);
                    ok("no lock: at most one signal per 4 s", p.signals <= 3_600_000 / DisplayAwakeRules.LOOK_MS + 1);
                }
            }
        }

        // the lock was taken but does not hold (the phone's maker): black once, for one look, then the signals keep it awake
        p = idleHour(new Phone(30_000, false, true), true, true);
        ok("lock without effect: woken once, black for one look at most", p.displayAwake && p.wakes == 1 && p.worstBlack <= DisplayAwakeRules.LOOK_MS + 2000);

        // the phone was put to sleep on purpose: its app display is left alone until the phone is awake again
        DisplayAwakeRules r = new DisplayAwakeRules(true, 0);
        ok("phone asleep: left alone", r.step(false, false) == DisplayAwakeRules.NOTHING);
        ok("phone not known: left alone", r.step(false, null) == DisplayAwakeRules.NOTHING);
        ok("phone awake again: woken", r.step(false, true) == DisplayAwakeRules.WAKE);
        ok("then told every time", r.step(true, null) == DisplayAwakeRules.SIGNAL);
        ok("no signal while it sleeps with the phone", r.step(false, false) == DisplayAwakeRules.NOTHING);

        // something keeps putting it to sleep: LinkMeter gives up instead of fighting for ever
        Phone s = new Phone(30_000, false, true);
        s.stubborn = true;
        idleHour(s, true, true);
        ok("gives up after " + DisplayAwakeRules.WAKES_MAX, s.wakes == DisplayAwakeRules.WAKES_MAX);

        // the pace
        r = new DisplayAwakeRules(true, 1000);
        ok("not at once", !r.due(1000, true) && !r.due(4999, true));
        ok("after 4 s, once", r.due(5000, true) && !r.due(5001, true) && r.due(9000, true));
        ok("a moving picture is not asked about", !r.due(60_000, false) && r.due(60_001, true));

        System.out.println("DisplayAwakeRulesTest: " + n + " checks, " + fail + " failed");
        if (fail > 0) {
            System.exit(1);
        }
    }
}
