package com.tj.linkmeter;

/** Tests BandRules (5 GHz while the Screen tab is open). Not part of the app. */
public final class BandRulesTest {
    private static int checks;
    private static int fails;

    private BandRulesTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] a) {
        long now = 1_000_000;
        yes(BandRules.shouldSwitch(true, 2437, -55, now, 0), "strong 2.4 GHz: switch");
        yes(BandRules.shouldSwitch(true, 2412, -62, now, 0), "exactly the limit: switch");
        yes(!BandRules.shouldSwitch(true, 2437, -63, now, 0), "just under the limit: stay");
        yes(!BandRules.shouldSwitch(false, 2437, -40, now, 0), "option off: stay");
        yes(!BandRules.shouldSwitch(true, 5180, -40, now, 0), "already 5 GHz: nothing to do");
        yes(!BandRules.shouldSwitch(true, 2437, 0, now, 0), "no reading: stay");
        yes(!BandRules.shouldSwitch(true, 2437, 5, now, 0), "nonsense reading: stay");
        yes(!BandRules.shouldSwitch(true, 0, -40, now, 0), "no frequency: stay");
        yes(!BandRules.shouldSwitch(true, 2437, -40, now, now + 1), "blocked after a failure: stay");
        yes(BandRules.shouldSwitch(true, 2437, -40, now, now), "block over: switch");
        yes(BandRules.tooWeakOn5(5240, -80), "weak 5 GHz: back");
        yes(!BandRules.tooWeakOn5(5240, -74), "5 GHz at the limit: keep");
        yes(!BandRules.tooWeakOn5(5240, 0), "no reading is not weak");
        yes(!BandRules.tooWeakOn5(2437, -90), "weak 2.4 GHz is not this rule's business");
        yes(!BandRules.restoreDue(false, 0, 1_000_000, 1_000_000), "nothing swapped: nothing to restore");
        yes(!BandRules.restoreDue(true, 1, 1_000_000, 1_000_000), "a stream is open: keep 5 GHz");
        yes(!BandRules.restoreDue(true, 0, 60_000, 1_000_000), "tablet only quiet for a minute: keep");
        yes(!BandRules.restoreDue(true, 0, 1_000_000, 30_000), "just swapped: hold");
        yes(BandRules.restoreDue(true, 0, 180_000, 60_000), "gone for three minutes: restore");
        System.out.println(checks + " checks, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }
}
