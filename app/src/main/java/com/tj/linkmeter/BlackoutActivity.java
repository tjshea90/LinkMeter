package com.tj.linkmeter;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * Phone only: a plain black screen at the lowest brightness, shown on the phone's own display while an app that runs on a display of its
 * own is shown on the tablet ({@link AppDark}). The phone stays awake (the app would stop if it slept), but a black picture costs almost
 * nothing on an OLED panel and nobody can see the dimmed app that is not there.
 *
 * Opened only by LinkMeter itself: the shell starts it (Menus.openBlackout) right after {@link #allow()}; started any other way it closes
 * at once. Double-tap anywhere to leave it by hand. It closes itself when the app stops being shown ({@link AppDark#stop}).
 */
public class BlackoutActivity extends Activity {
    private static volatile long allowUntil;
    private static volatile BlackoutActivity cur;

    /** The next start within 20 seconds is wanted. */
    static void allow() {
        allowUntil = SystemClock.elapsedRealtime() + 20000;
    }

    static boolean showing() {
        return cur != null;
    }

    /** Closes the black screen, from any thread. */
    static void closeNow() {
        allowUntil = 0;
        final BlackoutActivity a = cur;
        if (a != null) {
            a.runOnUiThread(a::finish);
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (SystemClock.elapsedRealtime() > allowUntil) {
            finish();
            return;
        }
        cur = this;
        setShowWhenLocked(true);
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowManager.LayoutParams lp = w.getAttributes();
        lp.screenBrightness = 0f; // the lowest the phone allows
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        w.setAttributes(lp);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        final GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(MotionEvent e) {
                finish();
                return true;
            }
        });
        root.setOnTouchListener((v, e) -> gd.onTouchEvent(e) || true);
        setContentView(root);
        hideBars();
    }

    private void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideBars();
        }
    }

    @Override
    protected void onDestroy() {
        if (cur == this) {
            cur = null;
        }
        super.onDestroy();
    }
}
