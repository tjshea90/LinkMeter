package com.tj.linkmeter;

/** Round 44 (Mica K2): the "before" a switch leaves for the next one. */
public class AppShownTest {
    static int fail;
    static int n;

    static void eq(String what, String want, String got) {
        n++;
        if (!want.equals(got)) {
            fail++;
            System.out.println("FAIL " + what + ": want '" + want + "' got '" + got + "'");
        }
    }

    public static void main(String[] a) {
        eq("confirmed and seen alone", "a.app", AppShown.after("a.app", "a.app", true, true, false));
        eq("hand-off to a listed app", "c.app", AppShown.after("a.app", "c.app", true, true, false));
        eq("hand-off to a dialog", "", AppShown.after("a.app", "com.android.permissioncontroller", false, true, false));
        eq("confirmed, several resumed", "a.app", AppShown.after("a.app", "", false, true, false));
        eq("taken as done, nothing seen", "", AppShown.after("a.app", "", false, false, false));
        eq("superseded, old app still there", "", AppShown.after("a.app", "old.app", true, false, true));
        eq("superseded, already there", "a.app", AppShown.after("a.app", "a.app", true, false, true));
        eq("superseded, nothing seen", "", AppShown.after("a.app", "", false, false, true));
        eq("not confirmed, other app", "", AppShown.after("a.app", "c.app", true, false, false));
        eq("null sole", "a.app", AppShown.after("a.app", null, false, true, false));
        System.out.println("AppShownTest: " + n + " checks, " + fail + " failed");
        if (fail > 0) {
            System.exit(1);
        }
    }
}
