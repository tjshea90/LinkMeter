package com.tj.linkmeter;

import android.content.Context;
import android.graphics.PixelFormat;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.WindowManager;

/**
 * The big X at the bottom of the screen that appears while a floating card is being dragged (docs/FLOATING_PHONE.md, "Closing the card"):
 * let go of the card over it and the card closes, like a chat bubble. It never takes a touch (the drag goes on in the card's own window)
 * and it is only there while a drag is on. Closing the phone card during a call does not touch the call. The decision "is the card over
 * the X" is {@link FloatRules#overTrash}; this class only draws it and says where it is.
 */
final class FloatTrash {
    private static final int SIZE_DP = 64;
    private static final int BOTTOM_DP = 40;
    private static final int GRAB_DP = 56; // the card's middle must come this close to the X's middle (more than the X's own radius: forgiving)

    private final Context ctx;
    private final WindowManager wm;
    private final int windowType;
    private IconButton button;
    private WindowManager.LayoutParams lp;
    private boolean hot;

    FloatTrash(Context ctx, WindowManager wm, int windowType) {
        this.ctx = ctx;
        this.wm = wm;
        this.windowType = windowType;
    }

    boolean shown() {
        return button != null;
    }

    /** Puts the X on the screen (does nothing when it already is). */
    void show() {
        if (button != null) {
            return;
        }
        int size = Ui.dp(ctx, SIZE_DP);
        button = new IconButton(ctx, Icons.Kind.CLOSE, 0xFFFFFFFF, 0xCC2A2F38, "Drop the card here to close it", null);
        button.setScale(0.5f);
        button.setElevation(Ui.dp(ctx, 8));
        lp = new WindowManager.LayoutParams(size, size, windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.y = Ui.dp(ctx, BOTTOM_DP);
        lp.setTitle("LinkMeter floating close");
        hot = false;
        try {
            wm.addView(button, lp);
        } catch (RuntimeException e) {
            button = null; // Android refused: the card can still be closed with its cross
        }
    }

    /** Lights the X red and bigger while the card is over it. */
    void setHot(boolean on) {
        if (button == null || on == hot) {
            return;
        }
        hot = on;
        button.set(Icons.Kind.CLOSE, 0xFFFFFFFF, on ? 0xF0E53935 : 0xCC2A2F38);
        button.setScaleX(on ? 1.25f : 1f);
        button.setScaleY(on ? 1.25f : 1f);
    }

    boolean hot() {
        return hot;
    }

    /** Is the card, whose top-left corner is at x, y and which is w by h, over the X? */
    boolean isOver(int x, int y, int w, int h) {
        if (button == null) {
            return false;
        }
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int tx = dm.widthPixels / 2;
        int ty = dm.heightPixels - Ui.dp(ctx, BOTTOM_DP) - Ui.dp(ctx, SIZE_DP) / 2;
        if (button.getWidth() > 0) {
            int[] at = new int[2];
            button.getLocationOnScreen(at);
            tx = at[0] + button.getWidth() / 2;
            ty = at[1] + button.getHeight() / 2;
        }
        return FloatRules.overTrash(x + w / 2, y + h / 2, tx, ty, Ui.dp(ctx, GRAB_DP));
    }

    void hide() {
        if (button == null) {
            return;
        }
        try {
            wm.removeView(button);
        } catch (RuntimeException ignored) {
            // it was not attached
        }
        button = null;
        hot = false;
    }
}
