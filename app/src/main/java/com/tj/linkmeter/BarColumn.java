package com.tj.linkmeter;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * Lays its children out in a column, each as tall as the bar is wide (at most maxItem), shrinking them
 * evenly if the column is too short, and centred as a group. Used for the remote screen's side bars, which
 * must fit whatever height the keyboard leaves.
 */
final class BarColumn extends ViewGroup {
    private final int maxItem;
    /** Round 42 (L9): how many columns side by side (1 unless the Run app's panel asks for two when held sideways). */
    private int cols = 1;

    BarColumn(Context c, int maxItemPx) {
        super(c);
        maxItem = maxItemPx;
    }

    /** Lays the buttons out in this many columns (row by row); 1 is the plain column. */
    void setColumns(int n) {
        n = Math.max(1, n);
        if (n != cols) {
            cols = n;
            requestLayout();
        }
    }

    private int visibleCount() {
        int n = 0;
        for (int i = 0; i < getChildCount(); i++) {
            if (getChildAt(i).getVisibility() != View.GONE) {
                n++;
            }
        }
        return Math.max(1, n);
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int h = MeasureSpec.getSize(hSpec);
        setMeasuredDimension(w, h);
        int item = PanelFit.item(visibleCount(), cols, maxItem, h);
        int cw = w / cols;
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() != View.GONE) {
                c.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(item, MeasureSpec.EXACTLY));
            }
        }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l;
        int h = b - t;
        int n = visibleCount();
        int item = PanelFit.item(n, cols, maxItem, h);
        int cw = w / cols;
        int y = (h - item * PanelFit.rows(n, cols)) / 2;
        int k = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() != View.GONE) {
                int col = k % cols;
                int row = k / cols;
                c.layout(col * cw, y + row * item, (col + 1) * cw, y + (row + 1) * item);
                k++;
            }
        }
    }
}
