package com.tj.linkmeter;

/** Round 46: only a PIN typed on a lit lock screen that stayed locked counts as a wrong PIN (UnlockTry). */
public final class UnlockTryTest {
    private static int fails;

    private static void check(String what, int got, int want) {
        if (got != want) {
            fails++;
            System.out.println("FAIL " + what + ": " + got + " (want " + want + ")");
        } else {
            System.out.println("ok   " + what);
        }
    }

    public static void main(String[] a) {
        check("unlocked is unlocked, whatever the screen did", UnlockTry.judge(false, false, false), UnlockTry.UNLOCKED);
        check("unlocked with a lit screen", UnlockTry.judge(true, true, false), UnlockTry.UNLOCKED);
        check("lit before and after, still locked: wrong PIN", UnlockTry.judge(true, true, true), UnlockTry.WRONG);
        check("dark before typing (slow wake): unsure", UnlockTry.judge(false, true, true), UnlockTry.UNSURE);
        check("went dark while typing: unsure", UnlockTry.judge(true, false, true), UnlockTry.UNSURE);
        check("dark all along: unsure", UnlockTry.judge(false, false, true), UnlockTry.UNSURE);
        check("the lock screen gets more than the old 1.8 s to go", UnlockTry.GONE_WAIT_MS >= 3000 ? 1 : 0, 1);
        check("the wake gets more than the old 0.5 s", UnlockTry.WAKE_WAIT_MS >= 2000 ? 1 : 0, 1);
        if (fails > 0) {
            System.out.println(fails + " FAILED");
            System.exit(1);
        }
        System.out.println("UnlockTryTest: all passed");
    }
}
