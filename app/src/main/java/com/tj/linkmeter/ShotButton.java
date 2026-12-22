package com.tj.linkmeter;

import android.widget.Toast;

/**
 * Tablet side, round 62 (docs/SCREENSHOT.md): what the Screenshot button of the Screen tab and of Run app's side panel does. Tj: "allows me
 * to take screenshots of the phone screen which are saved on the phone while I'm using it remotely from the tablet, just as though I was
 * using the phone itself". One request to the phone, which takes the picture and keeps it; the button is lit until the phone has answered.
 */
final class ShotButton {
    private ShotButton() {}

    /** Longer than the phone can need: its helper's start (10 s) and picture (12 s), and the saving. */
    private static final int WAIT_MS = 30000;
    /** One at a time. UI thread only. */
    private static boolean busy;

    /** app: an app on a display of its own is shown (Run app); else the phone's own screen. */
    static void press(final MainActivity act, final BarButton button, boolean app) {
        if (busy) {
            Toast.makeText(act, "Still saving the last screenshot…", Toast.LENGTH_SHORT).show();
            return;
        }
        busy = true;
        button.setActive(true);
        Call.runOverHotspot(act, "POST", app ? "/screen/shot?app=1" : "/screen/shot", WAIT_MS, (ok, text, json) -> {
            busy = false;
            button.setActive(false);
            String s = ShotRules.tabletText(ok, text);
            Toast.makeText(act, s, ok && s.length() < 50 ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show();
        });
    }
}
