package com.tj.linkmeter;

import android.app.AlertDialog;
import android.content.Context;
import android.view.View;
import android.view.inputmethod.InputMethodManager;

/**
 * A question with a box to type in. It opened the keyboard, so it also puts it away when it closes, whichever way that happens (a button,
 * Back, a tap beside it): on Android 10 the keyboard otherwise stays up over the screen below, which has nothing to type in.
 */
class TypeDialog extends AlertDialog {
    TypeDialog(Context c) {
        super(c);
    }

    /** Every way of closing comes through here, while the window (and with it the keyboard's connection) is still there. */
    @Override
    public void dismiss() {
        View box = getCurrentFocus();
        InputMethodManager im = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (box != null && im != null) {
            im.hideSoftInputFromWindow(box.getWindowToken(), 0);
        }
        super.dismiss();
    }
}
