package com.tj.linkmeter;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Phone only: what LinkMeter opened on the phone for the tablet, written down so that "put the phone to rest" ({@link PhoneTidy}) can close it again.
 * Two kinds, kept apart on purpose:
 * - an APP started on a display of its own for the tablet's "Run app" ({@link Menus#openOnDisplay}): its package, to be force-stopped at the end
 *   (closing the display ends the app's screen, but the app's process, its connections and its notifications would stay behind);
 * - a SCREEN opened on the phone's own display (a Phone info or Bluetooth settings screen, {@link Menus}): only a note that one was opened,
 *   because a system screen is never force-stopped; it is put away by showing the phone's home screen.
 * Stored in SharedPreferences, so a restart of this app does not forget what it opened. Nothing here touches the phone.
 */
final class OpenedApps {
    private OpenedApps() {}

    private static final String PREFS = "opened_apps";
    private static final int MAX = 12;
    private static final Object LOCK = new Object();

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** An app was started on a display of its own. Call it only when the phone said it started. */
    static void app(Context c, String pkg) {
        if (c == null || pkg == null || pkg.isEmpty()) {
            return;
        }
        synchronized (LOCK) {
            SharedPreferences p = sp(c);
            Set<String> now = new HashSet<>(p.getStringSet("pkgs", new HashSet<String>()));
            if (now.size() < MAX) {
                now.add(pkg);
                p.edit().putStringSet("pkgs", now).commit();
            }
        }
    }

    /** A screen was opened on the phone's own display. */
    static void screen(Context c) {
        if (c != null) {
            sp(c).edit().putBoolean("screen", true).commit();
        }
    }

    /** The packages opened for the tablet and not closed yet. */
    static List<String> apps(Context c) {
        synchronized (LOCK) {
            return new ArrayList<>(sp(c).getStringSet("pkgs", new HashSet<String>()));
        }
    }

    static boolean screenOpened(Context c) {
        return sp(c).getBoolean("screen", false);
    }

    /** One package was closed (or is not there any more): forget it. */
    static void closed(Context c, String pkg) {
        synchronized (LOCK) {
            SharedPreferences p = sp(c);
            Set<String> now = new HashSet<>(p.getStringSet("pkgs", new HashSet<String>()));
            if (now.remove(pkg)) {
                p.edit().putStringSet("pkgs", now).commit();
            }
        }
    }

    static void screenClosed(Context c) {
        sp(c).edit().putBoolean("screen", false).commit();
    }

    /** "" when nothing opened for the tablet is left, else what (for the line "what LinkMeter holds on the phone"). */
    static String holding(Context c) {
        List<String> a = apps(c);
        StringBuilder sb = new StringBuilder();
        if (!a.isEmpty()) {
            sb.append(a.size() == 1 ? "1 app opened for the tablet" : a.size() + " apps opened for the tablet");
        }
        if (screenOpened(c)) {
            sb.append(sb.length() > 0 ? ", " : "").append("a phone screen opened for the tablet");
        }
        return sb.toString();
    }
}
