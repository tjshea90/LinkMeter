package com.tj.linkmeter;

import android.app.AlertDialog;
import android.content.Intent;
import android.provider.Settings;
import android.widget.Toast;

/**
 * Tablet: the prompt that takes the user to Android's Accessibility settings (docs/FLOATING_PHONE.md, "Accessibility is off by default").
 * LinkMeter's accessibility service is OFF until the user switches it on there themselves ({@link A11yOffRules}); whenever the user asks for the
 * floating phone while it is off (the handset button on the Calls tab, "Show the phone now", the pop-up switch) this says why it is off, what it
 * is for, and opens Android's own screen on a button. Where Android allows "Display over other apps" (not on a Go tablet) a third button offers
 * that way, which needs no accessibility service at all. Nothing here switches the service on: only the user does, on Android's screen.
 */
final class AccessPrompt {
    private AccessPrompt() {}

    /**
     * "Show the phone now": shows the floating phone, or, when it can not be drawn because the service is off, asks. When it can be drawn but did
     * not start this time (the service is still coming up) it only says so: that is not a missing setup.
     *
     * @param overlayWay what the third button does (where Android allows the other way): the caller's way to ask for "Display over other apps"
     */
    static void showNowOrAsk(MainActivity act, Runnable overlayWay) {
        if (FloatingPhone.showNow(act)) {
            return;
        }
        if (FloatingPhone.canShow(act)) {
            Toast.makeText(act, "The floating phone is not ready yet. Press the button again in a moment.", Toast.LENGTH_SHORT).show();
            return;
        }
        show(act, overlayWay);
    }

    /** The prompt itself ({@link A11yOffRules#promptText}); "Not now" does nothing. */
    static AlertDialog show(MainActivity act, Runnable overlayWay) {
        final boolean goTablet = FloatingPhone.overlayUnavailable(act);
        AlertDialog.Builder b = new AlertDialog.Builder(act)
                .setTitle(A11yOffRules.PROMPT_TITLE)
                .setMessage(A11yOffRules.promptText(goTablet))
                .setPositiveButton(A11yOffRules.PROMPT_OPEN, (d, i) -> openSettings(act))
                .setNegativeButton(A11yOffRules.PROMPT_LATER, null);
        if (!goTablet && overlayWay != null) {
            b.setNeutralButton(A11yOffRules.PROMPT_OVERLAY, (d, i) -> overlayWay.run());
        }
        return TextsViews.show(b);
    }

    /** Opens Android's Accessibility settings to switch "LinkMeter floating phone" ON ({@link #openSettings(MainActivity, boolean)}). */
    static void openSettings(MainActivity act) {
        openSettings(act, true);
    }

    /**
     * Opens Android's Accessibility settings, where "LinkMeter floating phone" is switched on (or off). The user is handling it themselves from
     * here, so the one-time switch-off of an older install is settled now: whatever they do there stays ({@link A11yOffRules}).
     */
    static void openSettings(MainActivity act, boolean switchOn) {
        FloatingPhone.userSwitchesOn(act);
        try {
            act.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            Toast.makeText(act, switchOn ? "Open \"LinkMeter floating phone\", switch it on and allow it, then come back."
                    : "Open \"LinkMeter floating phone\" and switch it off.", Toast.LENGTH_LONG).show();
        } catch (RuntimeException e) {
            Toast.makeText(act, "Open Settings > Accessibility > LinkMeter floating phone.", Toast.LENGTH_LONG).show();
        }
    }
}
