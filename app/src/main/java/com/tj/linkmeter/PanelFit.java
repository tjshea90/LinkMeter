package com.tj.linkmeter;

/**
 * Round 42 (L9 of docs/REVIEW_v0.2.279.md, Mica B10): the Run app's side panel. One column of buttons as wide as a finger when they fit
 * the height; when the tablet is held sideways (about 600 px high) eleven buttons no longer fit at full size, so the panel becomes two
 * columns instead of squeezing every button. Pure Java so tools/test.sh checks it.
 */
public final class PanelFit {
    private PanelFit() {
    }

    /** How many columns n buttons of itemPx need in a panel heightPx high (1 when they fit, at most maxCols). */
    public static int columns(int n, int itemPx, int heightPx, int maxCols) {
        if (n <= 0 || itemPx <= 0 || heightPx <= 0 || maxCols <= 1) {
            return 1;
        }
        int cols = 1;
        while (cols < maxCols && rows(n, cols) * itemPx > heightPx) {
            cols++;
        }
        return cols;
    }

    /** Rows of n buttons in cols columns. */
    public static int rows(int n, int cols) {
        return cols <= 0 ? n : (n + cols - 1) / cols;
    }

    /** Each button's height: as tall as itemPx, smaller only when even the columns do not fit. */
    public static int item(int n, int cols, int itemPx, int heightPx) {
        int r = Math.max(1, rows(n, cols));
        return Math.max(1, Math.min(itemPx, heightPx / r));
    }
}
