package com.tj.linkmeter;

public class AppSizingTest {
    static int fails;

    static void eq(String what, int got, int want) {
        if (got != want) {
            System.out.println("FAIL " + what + ": got " + got + ", want " + want);
            fails++;
        }
    }

    public static void main(String[] a) {
        // the user's tablet: 600 px across at 170 dpi (565 dp)
        eq("shortSide capped to the tablet's pixels", AppSizing.shortSide(720, 600), 608);
        eq("shortSide smaller preset kept", AppSizing.shortSide(540, 600), 528);
        eq("shortSide never below 432", AppSizing.shortSide(100, 600), 432);
        eq("a 1080 px tablet may take 1080", AppSizing.shortSide(1080, 1080), 1072);
        // native: 608 px picture for 600 px of tablet at 170 dpi -> 172 dpi, so 565 dp across
        eq("native density", AppSizing.density(608, 600, 170, 100), 172);
        // the old fixed 360 dp rule gave 608 * 160 / 360 = 270 dpi: 1.57 times too big
        int d = AppSizing.density(608, 600, 170, 100);
        double dp = 608 * 160.0 / d;
        if (Math.abs(dp - 565) > 4) {
            System.out.println("FAIL dp width " + dp);
            fails++;
        }
        eq("larger", AppSizing.density(608, 600, 170, 115), 198);
        eq("smaller", AppSizing.density(608, 600, 170, 85), 146);
        eq("clamped low", AppSizing.density(200, 600, 100, 50), 120);
        eq("clamped high", AppSizing.density(1080, 300, 640, 200), 640);
        System.out.println(fails == 0 ? "AppSizingTest ok" : fails + " FAILED");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
