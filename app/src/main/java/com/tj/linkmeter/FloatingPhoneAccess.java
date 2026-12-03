package com.tj.linkmeter;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.res.Configuration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

/**
 * Tablet only: hosts the floating phone ({@link FloatingPhoneController}) as an accessibility overlay (docs/FLOATING_PHONE.md). Android
 * 10 Go turns "Display over other apps" off for every app ("Feature not available: this feature has been turned off because it slows down
 * your phone"), but an enabled accessibility service may draw its own window over other apps ({@code TYPE_ACCESSIBILITY_OVERLAY}), and
 * that is all this service is for: it declares no window content and no events (res/xml/floating_phone_access.xml), {@link
 * #onAccessibilityEvent} does nothing, and it never looks at what is on the screen. The user switches it on once in Android's
 * Accessibility settings. Android keeps an enabled accessibility service running, so there is no notification and no foreground service.
 *
 * <p>It is OFF by default (docs/FLOATING_PHONE.md, {@link A11yOffRules}): Android never switches a new service on, the app only ever
 * sends the user to Android's Accessibility screen (the prompt, {@link AccessPrompt}) to do it themselves, and an install that was updated
 * while the service was left on by an older version switches the service off ONCE at its first connect ({@link #disableSelf}, no
 * permission needed). What the user switches on afterwards stays on. The one exception is the advanced on-demand switch with its permission,
 * where the app itself switches this service on and off ({@link FloatAccessToggle}).
 */
public final class FloatingPhoneAccess extends AccessibilityService {
    private static volatile boolean connected;

    /** The service is switched on in Android's Accessibility settings and connected. */
    static boolean connected() {
        return connected;
    }

    /** Tests only (tools/uipreview): runs in place of {@link #disableSelf} (Robolectric has no Android system to take the service away). */
    static volatile Runnable disableForTest;

    private FloatingPhoneController controller;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        if (FloatingPhone.switchOffAtConnect(this)) {
            // off by default: an older version left this service on, so it switches itself off, once; the user's own switch-on stays
            try {
                Runnable t = disableForTest;
                if (t != null) {
                    t.run();
                } else {
                    disableSelf();
                }
                FloatingPhone.switchedOff(this);
                return; // not connected: no card, nothing listens; Android unbinds the service (onUnbind below)
            } catch (RuntimeException e) {
                // Android refused: it stays on this time and the next connect tries again
            }
        }
        connected = true;
        if (Cfg.TABLET.equals(Cfg.mode(this))) {
            controller = new FloatingPhoneController(this, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, () -> {
            });
            controller.start();
        }
        FloatingPhone.sync(this); // the foreground service has nothing left to do: this one carries the card
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // receives none (see the configuration) and never looks at one
    }

    @Override
    public void onInterrupt() {
        // nothing is spoken
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (controller != null) {
            controller.configurationChanged();
        }
    }

    private void release() {
        connected = false;
        if (controller != null) {
            controller.stop();
            controller = null;
        }
        FloatingPhone.sync(this); // the other way (Display over other apps) may take over where Android allows it
    }

    @Override
    public boolean onUnbind(Intent intent) {
        release();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        release();
        super.onDestroy();
    }
}
