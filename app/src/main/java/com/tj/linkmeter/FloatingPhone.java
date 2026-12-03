package com.tj.linkmeter;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.Settings;

/**
 * Tablet only: the switchboard of the floating phone (docs/FLOATING_PHONE.md): whether it is wanted, whether Android allows it, and
 * starting and stopping the service that draws it. The service runs only while the floating phone can do something: the tablet role,
 * the setting on, calls working (the Calls tab found the phone allowing them) and Android's "Display over other apps" given. Anything
 * else and no service runs, so a tablet that does not use it pays nothing for it.
 *
 * <p>Accessibility on demand (docs/FLOATING_PHONE.md): for the user who chose "switch Accessibility on only while I use the floating phone", and
 * only where this app holds the one-time permission to change Android's secure settings, the accessibility service is not left on all day: this
 * class asks for it when the app is open and a call rings or is on ({@link #demand}) or the user presses "Show the phone now" ({@link #showNow}),
 * and {@link FloatingPhoneController} takes it away again a moment after the last reason ({@link FloatServiceRules}).
 */
final class FloatingPhone {
    private FloatingPhone() {}

    /** Tests only (tools/uipreview): a pretend answer to "may this app draw over other apps" (null = ask Android). */
    static volatile Boolean canDrawForTest;

    /** Tests only (tools/uipreview): a pretend answer to "is the accessibility overlay service switched on" (null = ask the service). */
    static volatile Boolean accessForTest;

    /** The accessibility service is switched on and connected: it draws the card, with no permission of Android's overlay kind. */
    static boolean accessOn() {
        Boolean t = accessForTest;
        return t != null ? t : FloatingPhoneAccess.connected();
    }

    /**
     * Accessibility on demand is chosen AND this app may switch its own service (the one-time permission is there): the service is something the
     * app starts and stops, and "off" is its normal state. Without the permission nothing changes: the service stays as the user set it.
     */
    static boolean onDemandActive(Context c) {
        return Cfg.TABLET.equals(Cfg.mode(c)) && Cfg.floatOnDemand(c) && FloatAccessToggle.canToggle(c);
    }

    // ---------------------------------------------------------------------------------- Accessibility is off by default ({@link A11yOffRules})

    /**
     * The app starts, was just updated, or the phone was restarted (tablet or phone): looks at Android's list of enabled accessibility services.
     * A service that is not on leaves nothing to switch off, so this settles the flag; a service that is on is left to its own connect.
     */
    static void lookAtAccess(Context c) {
        Context app = c.getApplicationContext();
        if (!Cfg.a11yOffDone(app) && A11yOffRules.doneAfterLook(false, FloatAccessToggle.listed(app))) {
            Cfg.setA11yOffDone(app, true);
        }
    }

    /**
     * The accessibility service has just connected. True: it was left on by an older version and must switch itself off now, once (the caller
     * calls {@link #switchedOff} when that worked). False: it stays, and the flag is settled here when the app itself manages the service.
     */
    static boolean switchOffAtConnect(Context c) {
        Context app = c.getApplicationContext();
        boolean done = Cfg.a11yOffDone(app);
        if (A11yOffRules.switchOffAtConnect(done, onDemandActive(app))) {
            return true;
        }
        if (!done) {
            Cfg.setA11yOffDone(app, true); // managed by the app (on demand): its switch-on is its own doing; nothing to switch off, not asked again
        }
        return false;
    }

    /** The service switched itself off (the one time): settled. */
    static void switchedOff(Context c) {
        Cfg.setA11yOffDone(c.getApplicationContext(), true);
    }

    /** The user is being taken to Android's Accessibility screen to switch the service on: what they do there is theirs and stays. */
    static void userSwitchesOn(Context c) {
        Cfg.setA11yOffDone(c.getApplicationContext(), true);
    }

    /** When "Show the phone now" was pressed while the service was off (the card shows as soon as the service has connected); 0 = none waits. */
    private static volatile long pendingShowAt;

    /** True once, when a "Show the phone now" waits for the service to come on and was asked for less than 20 seconds ago. */
    static boolean takePendingShow() {
        long at = pendingShowAt;
        pendingShowAt = 0;
        return at != 0 && SystemClock.elapsedRealtime() - at < 20_000;
    }

    private static volatile long demandAt;

    /**
     * The app is open and heard the phone: a call rings or is on. In on-demand mode this is what switches the accessibility service on, so the
     * card can follow the user out of the app. Cheap to call on every news from the phone (it looks at most every two seconds).
     */
    static void demand(Context c, boolean callOn) {
        Context app = c.getApplicationContext();
        if (!callOn || accessOn() || !onDemandActive(app)) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - demandAt < 2_000) {
            return;
        }
        demandAt = now;
        if (FloatServiceRules.wantOn(Cfg.floatOn(app), Cfg.callsWatch(app), true, false, false, 0)) {
            FloatAccessToggle.enableAsync(app);
        }
    }

    /**
     * The user switched "only while I use the floating phone" on or off (the choice is already saved). Switched on: a service that runs and has
     * nothing to do goes off at once; what the service was before is remembered. Switched off: back to the old way, the service is put back
     * where it was if it was on before the choice.
     */
    static void onDemandChanged(Context c) {
        Context app = c.getApplicationContext();
        if (Cfg.TABLET.equals(Cfg.mode(app)) && FloatAccessToggle.canToggle(app)) {
            if (Cfg.floatOnDemand(app)) {
                Cfg.setFloatAccessKept(app, accessOn() || FloatAccessToggle.listed(app));
            } else if (Cfg.floatAccessKept(app) && !accessOn()) {
                FloatAccessToggle.enableAsync(app);
            }
        }
        sync(app); // a running service looks again (on demand with nothing to do, it goes off now)
    }

    /**
     * Android turns "Display over other apps" off on low-memory devices (Android 10 Go: "Feature not available: this feature has been turned
     * off because it slows down your phone"): the permission can not be asked for, and the accessibility service is the way.
     */
    static boolean overlayUnavailable(Context c) {
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            return am != null && am.isLowRamDevice();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The card can be drawn now: by the accessibility service, or because Android allows it over other apps. */
    static boolean canShow(Context c) {
        return accessOn() || canDraw(c);
    }

    /** LinkMeter's own screens are in front (the card keeps out of their way, see {@link FloatRules.In#appInFront}). */
    private static volatile boolean appInFront;

    static boolean appInFront() {
        return appInFront;
    }

    /** The app came to the front or went away: the card hides or shows at once. Called by the main screen. */
    static void setAppInFront(boolean front) {
        if (appInFront == front) {
            return;
        }
        appInFront = front;
        FloatingPhoneController.poke();
    }

    /** Does Android let this app draw over other apps (the special permission "Display over other apps")? */
    static boolean canDraw(Context c) {
        Boolean t = canDrawForTest;
        if (t != null) {
            return t;
        }
        try {
            return Settings.canDrawOverlays(c);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** True when the foreground service (the "Display over other apps" way) should run now. The accessibility service needs no such service. */
    static boolean wanted(Context c) {
        return Cfg.TABLET.equals(Cfg.mode(c)) && Cfg.floatOn(c) && Cfg.callsWatch(c) && canDraw(c) && !accessOn();
    }

    /** Starts or stops the service to match {@link #wanted}. Safe to call as often as you like (the app calls it whenever it comes to the front). */
    static void sync(Context c) {
        Context app = c.getApplicationContext();
        try {
            if (wanted(app)) {
                app.startForegroundService(new Intent(app, FloatingPhoneService.class));
            } else if (FloatingPhoneService.running()) {
                app.stopService(new Intent(app, FloatingPhoneService.class));
            }
        } catch (RuntimeException e) {
            // Android refused a start from the background: the next time the app is open it tries again
        }
        FloatingPhoneController.poke(); // the accessibility card looks again (a setting changed, calls started to work)
    }

    /**
     * The user asked to see the floating phone now (a button): it stays until they close it. Returns false when Android's permission is
     * missing (the caller then sends the user to {@link #permissionIntent}).
     */
    static boolean showNow(Context c) {
        Context app = c.getApplicationContext();
        if (!Cfg.TABLET.equals(Cfg.mode(app))) {
            return false;
        }
        if (!canShow(app)) {
            if (!onDemandActive(app)) {
                return false;
            }
            // the service is off on purpose (on demand): switch it on now; the card shows when it has connected (FloatingPhoneController.start)
            if (!Cfg.callsWatch(app)) {
                Cfg.setCallsWatch(app, true);
            }
            pendingShowAt = SystemClock.elapsedRealtime();
            FloatAccessToggle.enableAsync(app);
            return true;
        }
        if (!Cfg.callsWatch(app)) {
            Cfg.setCallsWatch(app, true); // the user is using calls: the phone's picture is wanted
        }
        if (accessOn()) {
            return FloatingPhoneController.showNow();
        }
        try {
            app.startForegroundService(new Intent(app, FloatingPhoneService.class).setAction(FloatingPhoneService.ACTION_SHOW));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Android's own screen for the permission "Display over other apps", opened at this app. */
    static Intent permissionIntent(Context c) {
        return new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + c.getPackageName()))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** What the Settings card says about the state of the floating phone, in one line. */
    static String stateLine(Context c) {
        if (onDemandActive(c)) {
            if (accessOn()) {
                return Cfg.floatOn(c) ? "On: it pops up when the phone rings or a call is on. Accessibility is on now and goes off by itself after the last call."
                        : "Accessibility is on now for the card you asked for. It goes off by itself when you close it.";
            }
            return Cfg.floatOn(c) ? "Resting: Accessibility is off. It comes on by itself when a call rings or is on while LinkMeter is open, "
                    + "or when you press \"Show the phone now\"."
                    : "Resting: Accessibility is off. It comes on when you press \"Show the phone now\".";
        }
        if (accessOn()) {
            return Cfg.floatOn(c) ? "On, through Accessibility (you switched it on): it pops up when the phone rings or a call is on."
                    : "Off: it will not pop up by itself. \"Show the phone now\" still works.";
        }
        if (!canDraw(c)) {
            // Accessibility is off by default and LinkMeter never switches it on by itself: say so, and say what to press
            return overlayUnavailable(c)
                    ? "Accessibility is off, as it always is until you switch it on, so the floating phone does not show. Android turns "
                    + "\"Display over other apps\" off on this tablet: use the Accessibility button below."
                    : "Accessibility is off, as it always is until you switch it on, and Android's permission \"Display over other apps\" is "
                    + "not given: either one lets the floating phone show (the buttons below).";
        }
        if (!Cfg.floatOn(c)) {
            return "Off: it will not pop up by itself. \"Show the phone now\" still works.";
        }
        if (!Cfg.callsWatch(c)) {
            return "Ready once calls work: open the Calls tab once, with calls switched on at the phone.";
        }
        return FloatingPhoneService.running() ? "On: it pops up when the phone rings or a call is on." : "On, starting…";
    }
}
