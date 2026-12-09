package com.tj.linkmeter;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import java.io.IOException;
import java.util.List;

/**
 * Phone only: "close and tidy everything LinkMeter has open on the phone", the real phone behind {@link TidyRules} (the order and the reasons are
 * there). Run first by every request that puts the phone to rest: the Launcher's pocket return (its own step, and again as the first step of
 * {@link DeepSleep#sleep}), Hotspot off (deep) and Standby. Needs Shizuku for the parts that go through it (closing an app, the home screen, the
 * text size and density); the parts that are this app's own (connections, wake locks, the panel it switched off) work without.
 *
 * It also opens a short REST WINDOW: for {@link #REST_MS} after it ran, the phone refuses new picture / sound / touch connections from the tablet
 * ({@link #resting}). Without it a tablet that tries again a moment after its connections were closed would light the screen, type the stored PIN
 * and start the app again in the middle of the sleep, undoing the very steps that were just made. "Hotspot on" ends the window at once.
 */
final class PhoneTidy implements TidyRules.Phone {
    /** The refusal window after a tidy: longer than the sleep's own steps (about 45 s), shorter than anything a person does by hand. */
    static final long REST_MS = 90_000L;
    private static volatile long restUntil;

    private final Context app;

    private PhoneTidy(Context app) {
        this.app = app.getApplicationContext();
    }

    /** Runs the tidy, once at a time, and opens the rest window. Returns the words and whether everything was done. */
    static synchronized TidyRules.Result run(Context app) {
        restUntil = SystemClock.elapsedRealtime() + REST_MS;
        TidyRules.Result r = TidyRules.run(new PhoneTidy(app));
        HotspotJournal.note("tidy: " + r.text);
        return r;
    }

    /** True while new connections from the tablet are refused (see the class comment). */
    static boolean resting() {
        return SystemClock.elapsedRealtime() < restUntil;
    }

    /** "Hotspot on" and the other wake-ups: the phone is wanted again. */
    static void wake() {
        restUntil = 0;
    }

    // ------------------------------------------------------------------------------------------------------ the steps

    @Override
    public int closeStreams() {
        return StreamGuard.releaseAll();
    }

    @Override
    public boolean streamsGone(long ms) {
        long end = SystemClock.elapsedRealtime() + ms;
        while (Screen.openStreams() > 0) {
            if (SystemClock.elapsedRealtime() >= end || Thread.currentThread().isInterrupted()) {
                return false;
            }
            try {
                Thread.sleep(150);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return true;
    }

    @Override
    public List<String> openedApps() {
        return OpenedApps.apps(app);
    }

    @Override
    public String appName(String pkg) {
        try {
            PackageManager pm = app.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return String.valueOf(pm.getApplicationLabel(ai));
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return pkg;
        }
    }

    @Override
    public SwitchWords.Said closeApp(String pkg) {
        if (!Screen.mayClose(app, pkg)) {
            OpenedApps.closed(app, pkg); // gone from the phone, or not an app LinkMeter will stop: nothing to do, nothing to keep
            return new SwitchWords.Said(true, "");
        }
        try {
            Priv.Result r = Priv.run("am force-stop " + pkg, 8);
            if (r.ok()) {
                OpenedApps.closed(app, pkg);
                return new SwitchWords.Said(true, appName(pkg) + " was closed.");
            }
            return new SwitchWords.Said(false, "the phone could not close it: " + firstLine(r.out));
        } catch (IOException e) {
            return new SwitchWords.Said(false, "the phone could not close it: " + e.getMessage());
        }
    }

    @Override
    public boolean screenOpened() {
        return OpenedApps.screenOpened(app);
    }

    @Override
    public SwitchWords.Said homeScreen() {
        // Cosmetic: the phone's screen goes off right after, so a home screen that cannot be shown is not a failure (and is not said).
        try {
            String why = Menus.goHome(app);
            OpenedApps.screenClosed(app); // either way it is not something LinkMeter keeps track of any more
            return new SwitchWords.Said(true, why == null ? "The screen LinkMeter opened on the phone was put away." : "");
        } catch (IOException e) {
            OpenedApps.screenClosed(app);
            return new SwitchWords.Said(true, "");
        }
    }

    @Override
    public SwitchWords.Said sessionBack() {
        String did = AppSession.restoreNow(app);
        String left = AppSession.holding(app);
        if (!left.isEmpty()) {
            return new SwitchWords.Said(false, "The phone's settings could not all be put back (" + left + ")" + (did.isEmpty() ? "" : ": " + did));
        }
        return new SwitchWords.Said(true, did.isEmpty() ? "" : "The phone's settings are back as they were (" + did + ")");
    }

    @Override
    public SwitchWords.Said panelBack() {
        String held = AppDark.holding(app);
        if (held.isEmpty()) {
            return new SwitchWords.Said(true, "");
        }
        AppDark.restore(app);
        String left = AppDark.holding(app);
        return left.isEmpty() ? new SwitchWords.Said(true, "The phone's own screen was put back (it is put to sleep next).")
                : new SwitchWords.Said(false, "The phone's own screen could not be put back (" + left + ")");
    }

    @Override
    public SwitchWords.Said timeoutBack() {
        if (!RemoteProfile.isOn(app)) {
            return new SwitchWords.Said(true, "");
        }
        try {
            String said = RemoteProfile.end(app);
            boolean fine = !RemoteProfile.isOn(app);
            return new SwitchWords.Said(fine, said);
        } catch (IOException e) {
            return new SwitchWords.Said(false, "The phone's screen timeout could not be put back: " + e.getMessage());
        }
    }

    @Override
    public String stillHeld() {
        return Status.holds(app);
    }

    private static String firstLine(String s) {
        String t = s == null ? "" : s.trim();
        int nl = t.indexOf('\n');
        return nl >= 0 ? t.substring(0, nl).trim() : t;
    }
}
