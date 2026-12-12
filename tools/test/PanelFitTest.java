package com.tj.linkmeter;

public final class PanelFitTest {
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
        // the tablet: 600 x 973 px upright; a 56 dp button is about 60 px there
        int item = 60;
        check(PanelFit.columns(11, item, 973, 2) == 1, "upright, 11 buttons fit one column");
        check(PanelFit.item(11, 1, item, 973) == item, "upright: full size");
        check(PanelFit.columns(11, item, 600, 2) == 2, "sideways, 11 buttons: two columns");
        check(PanelFit.item(11, 2, item, 600) == item, "sideways in two columns: full size again");
        check(PanelFit.rows(11, 2) == 6 && PanelFit.rows(10, 2) == 5 && PanelFit.rows(1, 2) == 1, "rows round up");
        check(PanelFit.columns(9, item, 600, 2) == 1, "nine buttons (the phone's own screen) fit sideways in one column");
        check(PanelFit.columns(30, item, 300, 2) == 2, "never more columns than allowed");
        check(PanelFit.item(30, 2, item, 300) == 20, "and then the buttons shrink to fit");
        check(PanelFit.columns(0, item, 600, 2) == 1 && PanelFit.columns(5, 0, 600, 2) == 1 && PanelFit.columns(5, item, 0, 2) == 1,
                "nothing to fit or no size yet: one column");
        check(PanelFit.columns(11, item, 600, 1) == 1, "one column allowed: one column");
        for (int n = 1; n <= 14; n++) {
            for (int h = 100; h <= 1300; h += 7) {
                int c = PanelFit.columns(n, item, h, 2);
                int it = PanelFit.item(n, c, item, h);
                check(c >= 1 && c <= 2, "columns in range " + n + " " + h);
                check(it >= 1 && it <= item, "item in range " + n + " " + h);
                check(PanelFit.rows(n, c) * it <= h, "every button inside the height " + n + " " + h);
                if (c == 2) {
                    check(n * item > h, "two columns only when one did not fit " + n + " " + h);
                }
            }
        }
        System.out.println("PanelFitTest: " + checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
