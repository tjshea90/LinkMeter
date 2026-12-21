package com.tj.linkmeter;

/**
 * Tests HeadsetMicRules (round 55, T2): when the tablet's "Keep the headset mic on" lets go of the headset's call mode with the screen off, and
 * takes it back. Every combination of the inputs against a second way of working the answer out, then whole nights of a simulated tablet that
 * drives the rules the way HeadsetMicService does. Not part of the app.
 */
public final class HeadsetMicRulesTest {
    private static int checks;
    private static int fails;

    private HeadsetMicRulesTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    private static void eq(Object want, Object got, String what) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            fails++;
            System.out.println("FAIL " + what + ": wanted " + want + " but got " + got);
        }
    }

    public static void main(String[] args) {
        table();
        nights();
        balance();
        System.out.println(checks + " checks, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }

    private static void table() {
        eq(120000L, HeadsetMicRules.REST_AFTER_MS, "two minutes of screen off before anything changes");
        eq(60000L, HeadsetMicRules.RECHECK_MS, "a recording is looked at again every minute");
        // battery audit 2026-12-21 (B-11a): the wait grows while the same recording goes on, and never when the screen is on or it rested
        eq(60000L, HeadsetMicRules.nextLookMs(false, false, 0), "first look after a recording: 1 minute");
        eq(60000L, HeadsetMicRules.nextLookMs(false, false, 4), "fifth: still 1 minute");
        eq(180000L, HeadsetMicRules.nextLookMs(false, false, 5), "sixth: 3 minutes");
        eq(180000L, HeadsetMicRules.nextLookMs(false, false, 9), "tenth: 3 minutes");
        eq(300000L, HeadsetMicRules.nextLookMs(false, false, 10), "after that: 5 minutes");
        eq(300000L, HeadsetMicRules.nextLookMs(false, false, 5000), "and never longer");
        eq(-1L, HeadsetMicRules.nextLookMs(true, false, 7), "screen on: no more looks");
        eq(-1L, HeadsetMicRules.nextLookMs(false, true, 7), "rested: no more looks");
        boolean[] tf = {false, true};
        Boolean[] rec = {null, Boolean.FALSE, Boolean.TRUE};
        for (boolean on : tf) {
            for (Boolean r : rec) {
                boolean want = !on && r != null && !r; // only a dark screen with nothing recording, known for sure
                eq(want, HeadsetMicRules.restNow(on, r), "restNow screenOn=" + on + " recording=" + r);
                for (boolean rested : tf) {
                    long next = HeadsetMicRules.nextLookMs(on, rested);
                    eq(on || rested ? -1L : 60000L, next, "nextLookMs screenOn=" + on + " rested=" + rested);
                }
            }
        }
        for (boolean sw : tf) {
            for (boolean resting : tf) {
                eq(sw && !resting, HeadsetMicRules.mayAsk(sw, resting), "mayAsk switch=" + sw + " resting=" + resting);
                eq(sw && resting, HeadsetMicRules.askOnScreenOn(sw, resting), "askOnScreenOn switch=" + sw + " resting=" + resting);
            }
            eq(true, HeadsetMicRules.headsetEventCounts(false), "a headset event counts while not resting");
            eq(false, HeadsetMicRules.headsetEventCounts(true), "the call mode dropping while resting is the rest itself, not a reason to ask again");
        }
        yes(!HeadsetMicRules.restNow(false, null), "Android could not say whether something records: keep the call mode (the old behaviour)");
        yes(!HeadsetMicRules.restNow(false, true), "a voice message or a call app records with the screen off: keep it");
        yes(HeadsetMicRules.restNow(false, false), "screen off, nothing records: let go");
        yes(!HeadsetMicRules.restNow(true, false), "screen on: never let go");
        String w = HeadsetMicRules.RESTING_WORDS;
        yes(w.contains("screen") && w.chars().allMatch(c -> c >= 32 && c < 127), "the resting words are plain and say why: " + w);
    }

    /** A tablet whose screen and recordings follow a script, minute by minute, driving the rules as HeadsetMicService does. */
    private static final class Tablet {
        boolean sw = true;
        boolean screenOn = true;
        boolean resting;
        boolean sco = true; // the call mode is up at the start (the switch is on and a headset is connected)
        long look = -1; // when the next look is due (the AlarmManager listener), -1 none
        long asks;
        int looksSoFar; // round 59 review R7: the looks of this dark period that did not rest (the service's counter, reset with the screen)
        long scoMinutesOff; // minutes with the screen off and the call mode up
        long scoMinutesOffRecording; // ...of which an app was recording (kept on purpose)

        void screenOff(long now) {
            screenOn = false;
            looksSoFar = 0;
            look = now + HeadsetMicRules.REST_AFTER_MS;
        }

        void screenOnAt(long now) {
            screenOn = true;
            look = -1;
            looksSoFar = 0;
            if (HeadsetMicRules.askOnScreenOn(sw, resting)) {
                resting = false;
                ask();
            }
        }

        void ask() {
            if (HeadsetMicRules.mayAsk(sw, resting)) {
                asks++;
                sco = true;
            }
        }

        void lookAt(long now, Boolean recording) {
            look = -1;
            boolean rest = HeadsetMicRules.restNow(screenOn, recording);
            if (rest) {
                resting = true;
                sco = false;
            }
            long next = HeadsetMicRules.nextLookMs(screenOn, rest, looksSoFar); // as HeadsetMicService.restLook does
            if (next > 0) {
                look = now + next;
                looksSoFar++;
            }
        }

        /** The headset dropped the call mode (it does so when let go, or by itself). */
        void scoDropped() {
            if (HeadsetMicRules.headsetEventCounts(resting)) {
                ask(); // the service asks again (after 3 s); here at once
            }
        }
    }

    private static final long MIN = 60_000L;

    private static void nights() {
        // 1. A plain night: screen off at 23:00 (minute 0), on at 07:00 (minute 480), nothing records.
        Tablet t = new Tablet();
        t.screenOff(0);
        for (long m = 0; m <= 480; m++) {
            long now = m * MIN;
            if (m == 480) {
                t.screenOnAt(now);
            }
            if (t.look >= 0 && now >= t.look) {
                t.lookAt(now, false);
                t.scoDropped();
            }
            if (!t.screenOn && t.sco) {
                t.scoMinutesOff++;
            }
        }
        eq(2L, t.scoMinutesOff, "a night with nothing recording: the call mode is up only for the first two minutes of the screen off (was 480)");
        yes(t.sco && !t.resting, "the screen on in the morning: the call mode is asked for again at once");
        eq(1L, t.asks, "one ask in the morning, none in the night (the drop of the rest itself is not answered)");

        // 2. A voice message recorded for five minutes right after the screen went off: kept while it records, let go within a minute after.
        t = new Tablet();
        t.screenOff(0);
        for (long m = 0; m <= 60; m++) {
            long now = m * MIN;
            boolean rec = m < 5;
            if (t.look >= 0 && now >= t.look) {
                t.lookAt(now, rec);
                if (t.resting) {
                    t.scoDropped();
                }
            }
            if (!t.screenOn && t.sco) {
                t.scoMinutesOff++;
                if (rec) {
                    t.scoMinutesOffRecording++;
                }
            }
        }
        yes(t.resting && !t.sco, "after the recording ended the call mode was let go");
        yes(t.scoMinutesOff <= 6, "kept only while recording plus at most a minute: " + t.scoMinutesOff + " minutes");
        eq(5L, t.scoMinutesOffRecording, "never let go while an app was recording");

        // 2b. Round 59 (B-11a + review R7): a recording of 45 minutes: looked at with a growing wait, let go within five minutes after it ended.
        t = new Tablet();
        t.screenOff(0);
        int looksRec = 0;
        for (long m = 0; m <= 120; m++) {
            long now = m * MIN;
            boolean rec = m < 45;
            if (t.look >= 0 && now >= t.look) {
                looksRec++;
                t.lookAt(now, rec);
                if (t.resting) {
                    t.scoDropped();
                }
            }
            if (!t.screenOn && t.sco) {
                t.scoMinutesOff++;
                if (rec) {
                    t.scoMinutesOffRecording++;
                }
            }
        }
        yes(t.resting && !t.sco, "after a long recording ended the call mode was let go");
        yes(t.scoMinutesOff <= 45 + 5, "kept while recording plus at most five minutes: " + t.scoMinutesOff + " minutes");
        eq(45L, t.scoMinutesOffRecording, "never let go while an app was recording (45 minutes)");
        yes(looksRec <= 5 + 5 + 8, "a 45-minute recording costs few looks, not 45: " + looksRec);

        // 3. Android cannot say whether something records: the old behaviour (kept all night), and still looked at only once a minute.
        t = new Tablet();
        t.screenOff(0);
        int looks = 0;
        for (long m = 0; m <= 480; m++) {
            long now = m * MIN;
            if (t.look >= 0 && now >= t.look) {
                looks++;
                t.lookAt(now, null);
            }
        }
        yes(t.sco && !t.resting, "unknown recording state: the call mode stays (nothing changes for such a tablet)");
        yes(looks <= 480, "at most one look a minute: " + looks);
        yes(looks <= 5 + 5 + (480 - 2 - 5 - 15) / 5 + 2, "round 59 (B-11a): a whole night of looks is about a hundred, not 480: " + looks);

        // 4. Short screen-offs during the day (a minute each, every ten minutes): never let go, nothing asked again.
        t = new Tablet();
        for (long m = 0; m < 600; m++) {
            long now = m * MIN;
            if (m % 10 == 0) {
                t.screenOff(now);
            } else if (m % 10 == 1) {
                t.screenOnAt(now);
            }
            if (t.look >= 0 && now >= t.look) {
                t.lookAt(now, false);
            }
        }
        yes(t.sco && !t.resting && t.asks == 0, "screen-offs shorter than two minutes change nothing (no rest, no ask)");

        // 5. The switch is off: the screen coming on never asks for the call mode.
        t = new Tablet();
        t.sw = false;
        t.sco = false;
        t.screenOff(0);
        t.lookAt(2 * MIN, false);
        t.screenOnAt(10 * MIN);
        yes(!t.sco && t.asks == 0, "with the switch off nothing is ever asked for");

        // 6. While resting a headset connects (ACL / its call profile): not asked for until the screen comes on.
        t = new Tablet();
        t.screenOff(0);
        t.lookAt(2 * MIN, false);
        t.scoDropped();
        t.ask(); // the "headset connected" path goes through mayAsk too
        yes(!t.sco && t.resting && t.asks == 0, "a headset that connects while the tablet rests does not bring the call mode back");
        t.screenOnAt(30 * MIN);
        yes(t.sco && t.asks == 1, "...the screen coming on does");
    }
    /** Review R1: whatever order the events come in, starts minus stops never goes above one, and a release always brings it to zero. */
    private static void balance() {
        eq(HeadsetMicRules.SKIP_START, HeadsetMicRules.stopsBeforeStart(1, true), "the call mode is up from our start: no second start");
        eq(1, HeadsetMicRules.stopsBeforeStart(1, false), "our start got nothing yet: stop it before starting again");
        eq(0, HeadsetMicRules.stopsBeforeStart(0, false), "nothing outstanding: just start");
        eq(0, HeadsetMicRules.stopsBeforeStart(0, true), "connected by someone else, nothing of ours outstanding: start (one)");
        eq(1, HeadsetMicRules.stopsOnRelease(0), "a release always sends one stop");
        eq(3, HeadsetMicRules.stopsOnRelease(3), "a release sends a stop for every outstanding start");
        java.util.Random r = new java.util.Random(55);
        for (int run = 0; run < 2000; run++) {
            int count = 0; // Android 10's per-app count
            boolean connected = false;
            boolean ok = true;
            for (int step = 0; step < 60; step++) {
                int e = r.nextInt(4);
                if (e == 0 || e == 1) { // engage (ACL connected, profile up, retry, screen on)
                    int stops = HeadsetMicRules.stopsBeforeStart(count, connected);
                    if (stops != HeadsetMicRules.SKIP_START) {
                        count = Math.max(0, count - stops);
                        count++;
                    }
                } else if (e == 2) { // Android announces a state
                    connected = r.nextBoolean() && count > 0;
                } else { // release (rest, switch off)
                    count = Math.max(0, count - HeadsetMicRules.stopsOnRelease(count));
                    connected = false;
                    ok &= count == 0;
                }
                ok &= count <= 1;
            }
            if (!ok) {
                yes(false, "run " + run + ": the start count went above one or a release left it above zero");
                return;
            }
        }
        yes(true, "2000 random event orders: never more than one start outstanding, every release ends at zero");
    }
}
