package com.tj.linkmeter;

/** Plain-Java test: once per install, three tries, only where Android takes it, never for a debug build. */
public final class SpeedRulesTest {
    private static int bad;

    private static void check(String what, boolean ok) {
        if (!ok) {
            bad++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] a) {
        long now = 1_000_000L;
        check("a new install is due", SpeedRules.due(29, false, now, -1, -1, 0));
        check("an update is due again", SpeedRules.due(29, false, now, now - 5, now - 5, 1));
        check("done: never again for this install", !SpeedRules.due(29, false, now, now, now, 1));
        check("a second and a third try", SpeedRules.due(29, false, now, -1, now, 1) && SpeedRules.due(29, false, now, -1, now, 2));
        check("no fourth try", !SpeedRules.due(29, false, now, -1, now, 3));
        check("the next version has its own three tries", SpeedRules.due(29, false, now + 1, -1, now, 3));
        check("not on Android 8 and 12 to 17", !SpeedRules.due(27, false, now, -1, -1, 0) && !SpeedRules.due(31, false, now, -1, -1, 0)
                && !SpeedRules.due(36, false, now, -1, -1, 0) && !SpeedRules.due(37, false, now, -1, -1, 0));
        check("not a debug build", !SpeedRules.due(29, true, now, -1, -1, 0));
        check("install time not known", !SpeedRules.due(29, false, 0, -1, -1, 0));
        check("32 KB beside 1.9 MB of code: not compiled", !SpeedRules.compiled(32 << 10, 1_900_000));
        check("5 MB beside 1.9 MB of code: compiled", SpeedRules.compiled(5 << 20, 1_900_000));
        check("no code, no file", !SpeedRules.compiled(0, 1_900_000) && !SpeedRules.compiled(100, 0));
        System.out.println(bad == 0 ? "SpeedRulesTest: all passed" : bad + " failed");
        if (bad > 0) {
            System.exit(1);
        }
    }
}
