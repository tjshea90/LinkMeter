package com.tj.linkmeter;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;

/**
 * Tablet only: switches the floating phone's own accessibility service on and off by editing Android's list of enabled services, for the user who
 * chose "switch Accessibility on only while I use the floating phone" (docs/FLOATING_PHONE.md, "Accessibility on demand"). It works only where this app
 * was given the permission WRITE_SECURE_SETTINGS once (one adb command, see {@link #GRANT_COMMAND}); without it nothing here does anything, and the
 * service stays as the user set it in Android's Accessibility settings. It touches ONLY its own entry ({@link AccessList}): every other service in the
 * list, the launcher's helper included, keeps its place and its spelling. After a write it reads the list back and tries once more if the entry is
 * not as wanted (another app may have written the same setting a moment earlier).
 */
final class FloatAccessToggle {
    private FloatAccessToggle() {}

    /** The one command that gives this app the permission (run once from a computer, or by the helper that already does this for other apps). */
    static final String GRANT_COMMAND = "adb shell pm grant com.tj.linkmeter android.permission.WRITE_SECURE_SETTINGS";

    private static final String LIST = "enabled_accessibility_services";
    private static final String ENABLED = "accessibility_enabled";

    /** Tests only (tools/uipreview): a pretend answer to "was this app given the permission" (null = ask Android). */
    static volatile Boolean canToggleForTest;

    static boolean canToggle(Context c) {
        Boolean t = canToggleForTest;
        if (t != null) {
            return t;
        }
        try {
            return c.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String mine(Context c) {
        return new ComponentName(c, FloatingPhoneAccess.class).flattenToShortString();
    }

    /** Does Android's list of enabled accessibility services name this app's service? (Readable by any app; false when it cannot be read.) */
    static boolean listed(Context c) {
        try {
            return AccessList.contains(Settings.Secure.getString(c.getContentResolver(), LIST), mine(c));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Puts this app's service in the list (and tells Android that accessibility is on). True when the list names it afterwards. */
    static boolean enable(Context c) {
        return edit(c, true);
    }

    /** Takes this app's service out of the list, so Android unbinds it. True when the list no longer names it afterwards. */
    static boolean disable(Context c) {
        return edit(c, false);
    }

    /**
     * One worker for the settings writes, so the screen's thread never waits for Android's settings provider and two requests (on, then off)
     * are carried out in the order they were made. It has no thread while nothing is asked.
     */
    private static final java.util.concurrent.ThreadPoolExecutor WORKER = new java.util.concurrent.ThreadPoolExecutor(0, 1, 10,
            java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<>(), r -> {
                Thread t = new Thread(r, "linkmeter-a11y-toggle");
                t.setDaemon(true);
                return t;
            });

    /** {@link #enable} off the screen's thread. */
    static void enableAsync(Context c) {
        final Context app = c.getApplicationContext();
        WORKER.execute(() -> edit(app, true));
    }

    /** {@link #disable} off the screen's thread. */
    static void disableAsync(Context c) {
        final Context app = c.getApplicationContext();
        WORKER.execute(() -> edit(app, false));
    }

    private static boolean edit(Context c, boolean on) {
        if (!canToggle(c)) {
            return false;
        }
        Context app = c.getApplicationContext();
        try {
            for (int attempt = 0; attempt < 2; attempt++) {
                String now = Settings.Secure.getString(app.getContentResolver(), LIST);
                String want = on ? AccessList.add(now, mine(app)) : AccessList.remove(now, mine(app));
                boolean same = (now == null ? "" : now).equals(want);
                if (!same) {
                    Settings.Secure.putString(app.getContentResolver(), LIST, want);
                }
                if (on && Settings.Secure.getInt(app.getContentResolver(), ENABLED, 0) != 1) {
                    Settings.Secure.putInt(app.getContentResolver(), ENABLED, 1);
                }
                String back = Settings.Secure.getString(app.getContentResolver(), LIST);
                if (AccessList.contains(back, mine(app)) == on) {
                    return true;
                }
            }
        } catch (RuntimeException e) {
            // the permission was taken back, or Android refused: the service stays as it was
        }
        return false;
    }
}
