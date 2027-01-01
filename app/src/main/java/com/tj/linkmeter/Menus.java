package com.tj.linkmeter;

import android.content.Context;
import java.io.IOException;

/**
 * Phone only: opens a screen of the phone by name (what is allowed is decided in {@link MenuScan}). Everything goes through
 * {@link Priv}, so it needs Shizuku. Nothing here changes a setting by itself: it only opens a screen that the user then works with,
 * for example from the tablet's Screen tab. This app dials nothing and looks for no menus (see MenuScan).
 */
final class Menus {
    private Menus() {}

    /** Opens one screen, for example "com.android.phone/.settings.RadioInfo". The shell may start screens that are not exported. */
    static String open(Context c, String component) throws IOException {
        if (!MenuScan.isComponent(component)) {
            throw new IOException("that is not a screen name (it looks like package/.Class)");
        }
        if (!MenuScan.safeScreen(component)) {
            throw new IOException("this app does not open that screen: its name suggests it can erase, reset, flash or unlock the phone");
        }
        // 224 = wake up: a screen opened on a sleeping phone is not seen
        Priv.Result r = Priv.run("input keyevent 224; am start -n '" + component + "' 2>&1 | head -8", 20);
        if (MenuScan.started(r.out)) {
            menuOpened(c);
            return "Opened " + component + ". Look at the phone's screen (the Screen tab shows it; unlock the phone first if it is locked).";
        }
        return "Could not open " + component + ": " + firstLines(r.out);
    }

    /**
     * Opens an app's launcher screen on another display (an app shown full screen on the tablet runs on a display of its own, see
     * AppStream). Same rules as every screen here: by name only, and only a name MenuScan accepts. Returns null when it opened, else why not.
     */
    static String openOnDisplay(String component, int displayId) throws IOException {
        if (!MenuScan.isComponent(component)) {
            return "that is not a screen name (it looks like package/.Class)";
        }
        if (!MenuScan.safeScreen(component)) {
            return "this app does not open that screen: its name suggests it can erase, reset, flash or unlock the phone";
        }
        if (displayId < 1 || displayId > 9999) {
            return "that is not a display of its own";
        }
        // Round 44 (Mica K1): as the launcher's own tap (MAIN + LAUNCHER), so an app already open on that display is brought forward as the
        // user left it (its screen, scroll and draft), not started again as a new screen on top. A bare -n started a fresh copy of the
        // launcher screen in apps whose screen is "standard", which reset what was there. A first start is the same as before.
        Priv.Result r = Priv.run("am start -n '" + component + "' -a android.intent.action.MAIN -c android.intent.category.LAUNCHER --display "
                + displayId + " 2>&1 | head -8", 20); // still by name: -n fixes the screen, the action and category are the launcher's own
        return MenuScan.started(r.out) ? null : firstLines(r.out);
    }

    /**
     * Opens an app's launcher screen on the phone's OWN screen, the plain way a person would: no display of its own. For the apps that must
     * stay on the real screen (RealScreenRules: Novig rejected the phone's location when it ran on a display of its own). Same rules as
     * every screen here: by name only, and only a name MenuScan accepts. Opened as its icon opens it (round 77, as openOnDisplay since round 44):
     * an app that is open already comes forward as it was; by the bare name it could get a second first screen on top, at every reconnect.
     * Returns null when it opened, else why not.
     */
    static String openOnScreen(String component) throws IOException {
        if (!MenuScan.isComponent(component)) {
            return "that is not a screen name (it looks like package/.Class)";
        }
        if (!MenuScan.safeScreen(component)) {
            return "this app does not open that screen: its name suggests it can erase, reset, flash or unlock the phone";
        }
        Priv.Result r = Priv.run("am start -n '" + component + "' -a android.intent.action.MAIN -c android.intent.category.LAUNCHER"
                + " 2>&1 | head -8", 20);
        return MenuScan.started(r.out) ? null : firstLines(r.out);
    }

    /**
     * Shows the phone's home screen, opened by name like every screen here (the home app is found by asking the system which one it uses).
     * Used to put away a screen that this app opened on the phone's own display when the phone is put to rest. Null when it opened, else why not.
     */
    static String goHome(Context c) throws IOException {
        android.content.Intent home = new android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME);
        android.content.pm.ResolveInfo ri = c.getPackageManager().resolveActivity(home, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
        if (ri == null || ri.activityInfo == null) {
            return "this phone's home screen could not be found";
        }
        String component = ri.activityInfo.packageName + "/" + ri.activityInfo.name;
        if (!MenuScan.isComponent(component) || !MenuScan.safeScreen(component)) {
            return "that is not a screen LinkMeter opens";
        }
        Priv.Result r = Priv.run("am start -n '" + component + "' 2>&1 | head -8", 15);
        return MenuScan.started(r.out) ? null : firstLines(r.out);
    }

    /** Opens LinkMeter's own black screen on the phone (BlackoutActivity; it closes at once unless AppDark asked for it). Null when it opened, else why not. */
    static String openBlackout(Context c) throws IOException {
        Priv.Result r = Priv.run("am start -n '" + c.getPackageName() + "/.BlackoutActivity' 2>&1 | head -8", 20);
        return MenuScan.started(r.out) ? null : firstLines(r.out);
    }

    /**
     * Opens the plain Phone info screen: the first of MenuScan.PHONE_INFO_SCREENS that this phone has. The phone's screen is woken
     * once, with the first try (a screen opened on a sleeping phone is not seen). Older tablets still send this as "the usual ones".
     */
    static String usual(Context c) throws IOException {
        StringBuilder missed = new StringBuilder();
        for (int i = 0; i < MenuScan.PHONE_INFO_SCREENS.length; i++) {
            String comp = MenuScan.PHONE_INFO_SCREENS[i];
            Priv.Result r = Priv.run((i == 0 ? "input keyevent 224; " : "") + "am start -n '" + comp + "' 2>&1 | head -8", 20);
            if (MenuScan.started(r.out)) {
                menuOpened(c);
                return "Opened the Phone info screen (" + comp + "). Look at the phone's screen (the Screen tab shows it; unlock the phone first if it is locked)."
                        + (missed.length() == 0 ? "" : "\nNot on this phone: " + missed.toString().trim());
            }
            missed.append(comp).append("; ");
        }
        return "This phone has no Phone info screen that LinkMeter could open (" + missed.toString().trim() + ").";
    }

    /** Opens the phone's own Bluetooth settings screen (the first of MenuScan.BLUETOOTH_SCREENS that this phone has). */
    static String bluetoothSettings() throws IOException {
        StringBuilder missed = new StringBuilder();
        for (int i = 0; i < MenuScan.BLUETOOTH_SCREENS.length; i++) {
            String comp = MenuScan.BLUETOOTH_SCREENS[i];
            Priv.Result r = Priv.run((i == 0 ? "input keyevent 224; " : "") + "am start -n '" + comp + "' 2>&1 | head -8", 20);
            if (MenuScan.started(r.out)) {
                return "Opened the phone's Bluetooth settings.";
            }
            missed.append(comp).append("; ");
        }
        return "";
    }

    /**
     * A screen was opened: for the next two hours the safety net watches mobile data, because a change made INSIDE a phone menu
     * (a band, a network type) is something LinkMeter cannot see. If data dies, it resets what the phone's own software lets it
     * reset (network types); a band chosen inside a menu itself is put back by choosing "all bands" / "auto" there.
     */
    private static void menuOpened(Context c) {
        OpenedApps.screen(c); // a system screen on the phone's own display: put away with the home screen when the phone is put to rest (PhoneTidy)
        Saved.rememberMenuAt(c, System.currentTimeMillis());
        Guard.arm(c);
    }

    private static String firstLines(String s) {
        String t = s == null ? "" : s.trim();
        if (t.isEmpty()) {
            return "(the phone said nothing)";
        }
        return t.length() > 300 ? t.substring(0, 300) : t;
    }
}
