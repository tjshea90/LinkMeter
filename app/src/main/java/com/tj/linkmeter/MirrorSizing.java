package com.tj.linkmeter;

/**
 * How wide the picture of the phone's OWN screen (the Screen tab's mirror, an app kept on the phone's own screen) needs to be for the
 * tablet that shows it. Pure: tested by tools/test/MirrorSizingTest.java.
 *
 * Why (round 35): the tablet (600 x 1024, portrait) fits a portrait phone picture into the space between its two 56 dp button columns,
 * about 470 px wide at most, but the phone encoded the preset's width (720 on Balanced, 1080 on Sharp): 2.5 times the pixels the tablet
 * can show, at the same bitrate, so every shown pixel got far fewer bits (scrolling text blurred), and the phone's encoder, the radio and
 * the tablet's decoder did the extra work for nothing. The width is now capped to what can be shown, times {@link #MARGIN_PCT} (the
 * tablet's scaler then shrinks a little rather than enlarging), on whichever way the tablet is held (it may be turned while the video
 * runs). Never wider than asked.
 */
final class MirrorSizing {
    private MirrorSizing() {}

    /** Encode this much wider than the largest size the picture is shown at, in percent. */
    static final int MARGIN_PCT = 125;
    /** Never narrower than this (multiple of 16). */
    static final int MIN_W = 320;

    /**
     * The width to encode.
     * @param askedW   the width the tablet asked for (the preset's), a multiple of 16
     * @param phoneW   the phone screen's width as it is held now (its real pixels)
     * @param phoneH   its height
     * @param stages   the places the picture can be shown on the tablet, {w0, h0, w1, h1, ...} in pixels (each way the tablet can be held);
     *                 null or empty = not known (an older tablet app): the asked width as before
     * @return a multiple of 16, at most askedW
     */
    static int width(int askedW, int phoneW, int phoneH, int[] stages) {
        if (stages == null || stages.length < 2 || phoneW <= 0 || phoneH <= 0) {
            return askedW;
        }
        double shown = 0;
        for (int i = 0; i + 1 < stages.length; i += 2) {
            int sw = stages[i];
            int sh = stages[i + 1];
            if (sw <= 0 || sh <= 0) {
                continue;
            }
            double s = Math.min((double) sw / phoneW, (double) sh / phoneH); // the picture keeps the phone's shape inside the stage
            shown = Math.max(shown, phoneW * s);
        }
        if (shown <= 0) {
            return askedW;
        }
        int cap = (int) Math.ceil(shown * MARGIN_PCT / 100.0 / 16.0) * 16;
        cap = Math.max(MIN_W, cap);
        return Math.min(askedW, cap);
    }

    /** Parses the tablet's "st" parameter: "480x1024,904x600" (at most 4 stages). null when absent or not understood. */
    static int[] parseStages(String q) {
        if (q == null || q.isEmpty() || q.length() > 64) {
            return null;
        }
        String[] parts = q.split(",");
        if (parts.length > 4) {
            return null;
        }
        int[] out = new int[parts.length * 2];
        for (int i = 0; i < parts.length; i++) {
            String[] wh = parts[i].split("x");
            if (wh.length != 2) {
                return null;
            }
            try {
                int w = Integer.parseInt(wh[0].trim());
                int h = Integer.parseInt(wh[1].trim());
                if (w < 16 || h < 16 || w > 8192 || h > 8192) {
                    return null;
                }
                out[i * 2] = w;
                out[i * 2 + 1] = h;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return out;
    }

    /**
     * The tablet's "st" value: the stage (the screen less the two button columns) for the tablet held either way, from its full screen size
     * (system bars hidden in full screen). realW x realH is the screen as held now; barPx one button column.
     */
    static String stages(int realW, int realH, int barPx) {
        int a = Math.min(realW, realH);
        int b = Math.max(realW, realH);
        return Math.max(16, a - 2 * barPx) + "x" + b + "," + Math.max(16, b - 2 * barPx) + "x" + a;
    }
}
