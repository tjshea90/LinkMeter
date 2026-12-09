package com.tj.linkmeter;

/** Tablet side, pure: the size and density of the display an app is run on, from the tablet it will be shown on (tested offline). */
final class AppSizing {
    private AppSizing() {}

    /**
     * The density (dpi) of the app's own display. The tablet shows stageShortPx pixels across at tabletDpi, so a native tablet app has
     * stageShortPx * 160 / tabletDpi dp across. The app's display is picturePx wide; this density gives it that same dp width,
     * times 100 / pct (a bigger pct = fewer dp = bigger things). Within 120 to 640 dpi.
     */
    static int density(int picturePx, int stageShortPx, int tabletDpi, int pct) {
        double d = (double) picturePx * tabletDpi / Math.max(1, stageShortPx) * Math.max(50, Math.min(200, pct)) / 100.0;
        return (int) Math.max(120, Math.min(640, Math.round(d)));
    }

    /** The short side of the picture: the chosen width, but never more than the tablet's own pixels (rounded up to 16), multiple of 16. */
    static int shortSide(int chosenWidth, int stageShortPx) {
        int cap = (Math.max(16, stageShortPx) + 15) / 16 * 16;
        return Math.min(cap, Math.max(432, Math.min(1080, chosenWidth)) / 16 * 16);
    }
}
