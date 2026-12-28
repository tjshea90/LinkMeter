package com.tj.linkmeter;

/** Tests HoldRules: how long an app waits for the tablet, whether it can be shown again as it is, and what a return does (round 74). */
public final class HoldRulesTest {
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
        check(HoldRules.seconds(600, 0) == 600, "asked for 10 minutes: 10 minutes");
        check(HoldRules.seconds(0, 0) == 0 && HoldRules.seconds(-5, 0) == 0, "an older tablet asks for nothing: not kept");
        check(HoldRules.seconds(99999, 0) == HoldRules.MAX_S, "never longer than the phone's own limit");
        check(HoldRules.seconds(600, 60_000) == 600, "a sign of life up to a minute old is normal");
        check(HoldRules.seconds(600, 120_000) == 600, "still");
        check(HoldRules.seconds(600, 240_000) == 360, "a tablet that vanished 4 minutes ago: 6 minutes are left");
        check(HoldRules.seconds(600, 598_000) == 0 && HoldRules.seconds(600, 9_000_000) == 0, "vanished long ago: not kept at all");

        check(HoldRules.fits(720, 1168, 213, 720, 1168, 213), "the same request: fits");
        check(HoldRules.fits(1168, 720, 213, 720, 1168, 213), "the tablet turned meanwhile: fits (the picture is fitted in)");
        check(HoldRules.fits(720, 1120, 213, 720, 1168, 213), "a little less room (a bar of the tablet): fits");
        check(!HoldRules.fits(1080, 1744, 319, 720, 1168, 213), "another picture size was chosen: does not fit");
        check(!HoldRules.fits(720, 1168, 160, 720, 1168, 213), "another app size was chosen: does not fit");
        check(!HoldRules.fits(720, 720, 213, 720, 1168, 213), "another shape: does not fit");
        check(!HoldRules.fits(720, 1168, 213, 0, 0, 213), "a helper that did not say its size: does not fit");

        long t = 5_000_000;
        check(HoldRules.back(true, t, t + 60_000) == HoldRules.GO_ON, "back after a minute: it goes on by itself");
        check(HoldRules.back(true, t, t + 599_000) == HoldRules.GO_ON, "just in time");
        check(HoldRules.back(true, t, t + 600_000) == HoldRules.OVER, "too late: said, opened again only by a tap");
        check(HoldRules.back(false, t, t + 5_000) == HoldRules.STAY, "Pause was pressed and nobody went anywhere: it stays paused");
        check(HoldRules.back(false, t, t + 700_000) == HoldRules.OVER, "nor does it wait for ever then");
        check(HoldRules.expired(t, t - 1), "the tablet restarted: over");
        check(HoldRules.KEEP_S * 1000L > ScreenPace.RUN_AWAY_MS, "it waits longer than the half minute after which the window pauses");
        System.out.println("HoldRulesTest: " + checks + " checks, " + failed + " failed");
        System.exit(failed == 0 ? 0 : 1);
    }
}
