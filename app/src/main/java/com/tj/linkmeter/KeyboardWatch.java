package com.tj.linkmeter;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.PopupWindow;

/**
 * Tablet: how tall the on-screen keyboard is right now, for a window that cannot be told (round 38). Run app's window is full screen
 * (FLAG_FULLSCREEN) and must not resize (SOFT_INPUT_ADJUST_NOTHING): Android 10 then neither resizes it nor gives it the keyboard's
 * insets, so the app never knew the keyboard was there, covered the field typed in, and lost track of a keyboard that closed itself.
 *
 * The usual way out: an invisible popup window, zero pixels wide and as tall as the screen, attached to that window, that DOES resize for
 * the keyboard (adjustResize, not full screen, never touched or focused). What its visible frame loses at the bottom is the keyboard. The
 * window's own insets are read too (Android 11 and later report the keyboard there), and the larger of the two counts.
 */
final class KeyboardWatch {
    interface Listener {
        /** The keyboard's height in pixels, 0 when it is not up. Called on the main thread when it changes. */
        void height(int px);
    }

    private final View anchor;
    private final Listener listener;
    private final View probe;
    private final PopupWindow pop;
    private final int minPx;
    private final Rect r = new Rect();
    private int fullBottom;
    /** The frame's right edge at the last look: a change means the tablet turned. */
    private int lastRight = -1;
    private int fromInsets;
    private int last = -1;
    /** The watch has seen a keyboard at least once: its 0 can be believed. */
    private volatile boolean works;
    private boolean stopped;

    private final ViewTreeObserver.OnGlobalLayoutListener onLayout = this::look;

    KeyboardWatch(Context c, View anchor, Listener l) {
        this.anchor = anchor;
        this.listener = l;
        this.minPx = Ui.dp(c, 80); // more than a navigation bar can be
        probe = new View(c);
        pop = new PopupWindow(probe, 0, WindowManager.LayoutParams.MATCH_PARENT, false);
        pop.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED);
        pop.setInputMethodMode(PopupWindow.INPUT_METHOD_NEEDED);
        pop.setTouchable(false);
        pop.setFocusable(false);
        pop.setOutsideTouchable(false);
        pop.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        probe.getViewTreeObserver().addOnGlobalLayoutListener(onLayout);
        anchor.getViewTreeObserver().addOnGlobalLayoutListener(onLayout);
        if (Build.VERSION.SDK_INT >= 30) {
            anchor.setOnApplyWindowInsetsListener((v, in) -> {
                fromInsets = in.getInsets(WindowInsets.Type.ime()).bottom;
                v.post(this::look);
                return in;
            });
        }
    }

    /** Shows the invisible popup once the anchor's window is there. */
    void start() {
        anchor.post(() -> {
            if (stopped || pop.isShowing() || anchor.getWindowToken() == null) {
                return;
            }
            try {
                pop.showAtLocation(anchor, Gravity.NO_GRAVITY, 0, 0);
            } catch (RuntimeException e) {
                // the window insets (Android 11+) and the TypingView's Back are what is left
            }
        });
    }

    void stop() {
        stopped = true;
        probe.getViewTreeObserver().removeOnGlobalLayoutListener(onLayout);
        anchor.getViewTreeObserver().removeOnGlobalLayoutListener(onLayout);
        try {
            if (pop.isShowing()) {
                pop.dismiss();
            }
        } catch (RuntimeException ignored) {
            // the window went first
        }
    }

    /** True once a keyboard has been seen: from then on a 0 means the keyboard is down. */
    boolean works() {
        return works;
    }

    /** The last height reported (0 when down or not known). */
    int height() {
        return Math.max(0, last);
    }

    private void look() {
        if (stopped) {
            return;
        }
        int h = 0;
        if (pop.isShowing()) {
            probe.getWindowVisibleDisplayFrame(r);
            if (r.right != lastRight) {
                // round 40 (Gemini B1): the tablet turned (the frame's width changed). The tallest frame of the old way round says nothing
                // about this one: turned from upright to sideways it read as a keyboard that was never there. Start again from now.
                lastRight = r.right;
                fullBottom = r.bottom;
                // pre-release R7: the keyboard may still be up as it turns, so this baseline may hold it: a 0 is not believed again
                // until a keyboard has been seen in this way round
                works = false;
            }
            if (r.bottom > fullBottom) {
                fullBottom = r.bottom; // the tallest it has been is the screen without a keyboard (whatever the bars do)
            }
            h = RemoteField.keyboard(fullBottom, r.bottom, minPx);
        }
        if (fromInsets >= minPx) {
            h = Math.max(h, fromInsets);
        }
        if (h > 0) {
            works = true;
        }
        if (h != last) {
            last = h;
            listener.height(h);
        }
    }
}
