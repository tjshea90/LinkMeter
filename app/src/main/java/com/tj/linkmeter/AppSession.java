package com.tj.linkmeter;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Phone only: two things the phone's settings do for as long as an app is shown on the tablet, both undone a few seconds after the last
 * app video ends (a restart of the video does not flip them) and recorded in SharedPreferences BEFORE they change, so a cut-off can still
 * be undone ({@link #recover}, from the service start):
 * - the phone's SCREEN DENSITY (`wm density`). Field report 2026-12-09 (screenshots of Novig and Kalshi): with the app's own display at the
 *   tablet's density the layout was right but every text was about 2.4 times too big and clipped: the text kept the size of the phone's real
 *   density (420 dpi). So while an app is shown the phone's own density is set to the SAME value as the app's display (the phone's screen is
 *   dark meanwhile, or shows only what the user chose), and put back after.
 * - the phone's LOCATION (for Kalshi and Novig, or the Location button of the app's side bar): switched on, and back to what it was before.
 * - the phone's KEYBOARD (Run app's option "Open the tablet's keyboard by itself", ?kb=1, round 38): {@link RemoteKeyboard} while the app
 *   is shown, so the tablet hears at once when the app wants a keyboard and its typing goes straight into the field; the user's own keyboard
 *   is put back after. RemoteKeyboard also switches back by itself if it is ever asked to show with no app on the tablet.
 */
final class AppSession {
    private AppSession() {}

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();
    private static final Object WORK = new Object();
    private static final long RESTORE_DELAY_MS = 5000;
    private static final Pattern OVERRIDE = Pattern.compile("Override density:\\s*(\\d+)");
    private static int users;
    private static volatile Context appCtx;
    private static volatile String status = "";
    /** RemoteKeyboard is the phone's keyboard because of this class (set when the swap was read back, cleared when it was put back). */
    private static volatile boolean kbOn;

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("appsession", Context.MODE_PRIVATE);
    }

    static String status() {
        return status;
    }

    /** "" when the phone's settings are as the user left them, else which ones this app changed for an app shown on the tablet. */
    static String holding(Context c) {
        return holding(c, true);
    }

    /** As {@link #holding(Context)}; withLocation false leaves the location out (an app that asks for the location itself keeps it on). */
    static String holding(Context c, boolean withLocation) {
        SharedPreferences p = prefs(c);
        StringBuilder sb = new StringBuilder();
        if (p.getBoolean("fontOn", false)) {
            sb.append("text size changed");
        }
        if (p.getBoolean("densityOn", false)) {
            sb.append(sb.length() > 0 ? ", " : "").append("screen density changed");
        }
        if (withLocation && p.getBoolean("locSet", false)) {
            sb.append(sb.length() > 0 ? ", " : "").append("location switched");
        }
        if (p.getBoolean("imeOn", false)) {
            sb.append(sb.length() > 0 ? ", " : "").append("keyboard switched to the tablet's");
        }
        if (p.getBoolean("motionOn", false)) {
            sb.append(sb.length() > 0 ? ", " : "").append("animations off");
        }
        return sb.toString();
    }

    /** An app is shown on the tablet now (a session has begun and not ended; false in the 5 s before its settings go back). */
    static boolean active() {
        synchronized (LOCK) {
            return users > 0;
        }
    }

    /** RemoteKeyboard is the phone's keyboard for an app shown on the tablet now. */
    static boolean keyboardOn() {
        return kbOn;
    }

    /** The user's own keyboard, saved before RemoteKeyboard took its place ("" when none was saved). */
    static String origKeyboard(Context c) {
        return prefs(c).getString("origIme", "");
    }

    /**
     * Before the app's display is made: density (dpi > 0), location (loc) and the tablet's keyboard (kb). Blocks for a second or two.
     * Pair with {@link #end}.
     */
    static void begin(Context c, int dpi, boolean loc, int fontPct, boolean kb) {
        begin(c, dpi, loc, fontPct, kb, false);
    }

    /** As above, and (round 39) motion: the phone's animations off while the app is shown (MotionPlan). */
    static void begin(Context c, int dpi, boolean loc, int fontPct, boolean kb, boolean motion) {
        begin(c, dpi, loc, fontPct, kb, motion ? 1 : 0);
    }

    /** motion: 0 animations as they are, 1 all three scales 0, 2 the same but the apps' own animations at 0.1 (MotionPlan "fast"). */
    static void begin(Context c, int dpi, boolean loc, int fontPct, boolean kb, int motion) {
        appCtx = c.getApplicationContext();
        synchronized (LOCK) {
            users++;
            BEGAN_GEN.set(gen); // read with the count, under the same lock (R3)
            H.removeCallbacks(RESTORE);
        }
        StringBuilder s = new StringBuilder();
        HotspotJournal.note("app session begin (text size " + fontPct + ", density " + dpi + ", location " + loc + ", keyboard " + kb
                + ", animations " + motion + ")");
        synchronized (WORK) {
            int[] settle = new int[1]; // round 41 (Gemini S3): the longest re-layout wait any step asked for, waited for ONCE at the end
            try {
                // Round 40 (M5 / S1 / A3): ONE shell call reads everything the steps below need (text size, density, keyboard, the three
                // animation scales); each step then writes only what is not already as wanted. A reconnect, where all is set already, now
                // costs one shell call instead of about nine.
                String raw = readAll();
                java.util.Map<String, String> now = raw == null ? null : PhoneReadings.parse(raw);
                s.append(raw == null ? "readings failed" : PhoneReadings.summary(raw));
                if (fontPct > 0) {
                    s.append("; ").append(fontLocked(c, fontPct, now == null ? null : now.get("font_scale"), settle));
                }
                if (dpi > 0) {
                    s.append("; ").append(densityLocked(c, dpi, raw, settle));
                }
                if (loc) {
                    if (s.length() > 0) {
                        s.append("; ");
                    }
                    s.append(locationLocked(c, true));
                }
                if (kb) {
                    s.append(s.length() > 0 ? "; " : "").append(keyboardLocked(c, now == null ? null : now.get("ime")));
                }
                if (motion > 0) {
                    s.append(s.length() > 0 ? "; " : "").append(motionLocked(c, motion == 2, now));
                }
            } catch (RuntimeException e) {
                s.append("failed: ").append(e);
            }
            if (settle[0] > 0) {
                // Round 41 (Gemini S3): the text size and the density each re-lay-out the phone's screens; they used to be waited for one
                // after the other (0.8 s, then 1.2 s). Both writes (and the keyboard, location and animation steps) now go first and the
                // app's display is made after ONE wait, as long as the longest of them.
                try {
                    Thread.sleep(settle[0]);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        status = s.toString();
    }

    /** The video that called {@link #begin} ended. */
    static void end(Context c, boolean wasBegun) {
        end(c, wasBegun, -1);
    }

    /**
     * Round 40 (pre-release R3): began is the {@link #generation} read just before {@link #begin}. A session that began before a reset
     * (restoreBeforeRealScreen, restoreNow set the count to 0) was counted out already: its late end must not take one off the session
     * that began after the reset (Novig's location would go off while Novig uses it). -1: no generation known (counted as before).
     */
    static void end(Context c, boolean wasBegun, int began) {
        if (!wasBegun) {
            return;
        }
        synchronized (LOCK) {
            if (began >= 0 && began != gen) {
                return;
            }
            if (users > 0) {
                users--;
            }
            if (users == 0) {
                // Round 61 (R1): Close app puts the phone to sleep at this moment, and the wait below stands still while the processor sleeps: the
                // text size and the keyboard would only go back once somebody has the phone in the hand. Let go right after the restore.
                Awake.work(c, HOLD, RESTORE_DELAY_MS + 15000);
                H.postDelayed(RESTORE, RESTORE_DELAY_MS);
            }
        }
    }

    /** The processor is kept awake for the delayed restore in this name (Awake). */
    private static final Object HOLD = new Object();

    private static final Runnable RESTORE = new Runnable() {
        @Override
        public void run() {
            synchronized (LOCK) {
                if (users > 0) {
                    return;
                }
            }
            final Context app = appCtx;
            if (app != null) {
                new Thread(() -> {
                    try {
                        restore(app, true);
                    } finally {
                        Awake.workDone(HOLD);
                    }
                    retryLater(app); // round 40 (pre-release R2): a restore that failed (Shizuku busy) is tried again
                }, "linkmeter-appsession-restore").start();
            }
        }
    };

    /**
     * Puts everything back (from the service start too: the app died while an app was shown). Round 40 (M2 of docs/REVIEW_v0.2.279.md):
     * right after a phone restart Shizuku is often not running yet when LinkMeter starts, and one try then failed and nothing tried again
     * until the next service start (density, text size and animations stayed changed). Now it tries every 15 s for about five minutes,
     * as AppDark.recover does, and stops as soon as nothing is left or an app is shown again (that app's own end puts things back).
     */
    static void recover(Context c) {
        recover(c, false);
    }

    /**
     * Round 40 (pre-release R2): after a restore that left something changed (the shell was busy or Shizuku restarting), the same
     * retries as after a service start, the first one 15 s later (never in the moment the next app is starting).
     */
    static void retryLater(Context c) {
        if (!holding(c).isEmpty()) {
            recover(c, true);
        }
    }

    private static void recover(Context c, final boolean waitFirst) {
        appCtx = c.getApplicationContext();
        if (holding(c).isEmpty()) {
            return;
        }
        final Context app = c.getApplicationContext();
        synchronized (LOCK) {
            if (retrying) {
                return; // one retry loop at a time
            }
            retrying = true;
        }
        new Thread(() -> {
            try {
                retryLoop(app, waitFirst);
            } finally {
                synchronized (LOCK) {
                    retrying = false;
                }
            }
        }, "linkmeter-appsession-recover").start();
    }

    /** Counts the resets of the session count (round 40, R3). Guarded by LOCK. */
    private static int gen;

    /** The reset count when this thread's last {@link #begin} was counted: given back to {@link #end}. */
    static int beganGeneration() {
        return BEGAN_GEN.get();
    }

    private static final ThreadLocal<Integer> BEGAN_GEN = new ThreadLocal<Integer>() {
        @Override
        protected Integer initialValue() {
            return -1;
        }
    };

    /** A retry loop is running (round 40). Guarded by LOCK. */
    private static boolean retrying;

    private static void retryLoop(Context app, boolean waitFirst) {
        if (waitFirst) {
            try {
                Thread.sleep(15000);
            } catch (InterruptedException e) {
                return;
            }
        }
        for (int i = 0; i < 20; i++) {
            synchronized (LOCK) {
                if (users > 0) {
                    return;
                }
            }
            if (Priv.ready()) {
                restore(app, true);
                if (holding(app).isEmpty()) {
                    return;
                }
            }
            try {
                Thread.sleep(15000);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /**
     * Round 40 (Gemini B3, Mica A3.1): an app that stays on the phone's own screen (Novig) is about to open: whatever an app on a display of
     * its own changed is put back NOW, not 5 s later. Ends every session (the app display before it has ended already, Screen waited for it).
     * keepLocation: this app asks for the location itself, so the location stays as it is and its own end puts it back.
     */
    static String restoreBeforeRealScreen(Context c, boolean keepLocation) {
        appCtx = c.getApplicationContext();
        synchronized (LOCK) {
            users = 0;
            gen++; // R3: the sessions counted out here end without counting
            H.removeCallbacks(RESTORE);
        }
        if (holding(c).isEmpty()) {
            return "";
        }
        String said = restore(appCtx, !keepLocation);
        // R2: anything not put back is tried again. Round 41 (Gemini B5): the location an app keeps on is not "not put back": no retry
        // thread for it alone (it used to sleep 15 s for nothing on every switch to Novig with the location on)
        if (!holding(appCtx, !keepLocation).isEmpty()) {
            recover(appCtx, true);
        }
        return said;
    }

    /**
     * Puts the three settings back RIGHT NOW and ends every session, for "put the phone to rest" ({@link PhoneTidy}): the delayed restore would
     * come 5 s after the last video, in the middle of the sleep. "" when this app had changed nothing. Safe to call at any time.
     */
    static String restoreNow(Context c) {
        appCtx = c.getApplicationContext();
        synchronized (LOCK) {
            users = 0;
            gen++; // R3: the sessions counted out here end without counting
            H.removeCallbacks(RESTORE);
        }
        if (holding(c).isEmpty()) {
            return "";
        }
        String said = restore(appCtx, true);
        retryLater(appCtx); // round 41 (Gemini B5, pre-release R2 of v0.2.285): a restore that failed here is tried again too
        return said;
    }

    /** One step of restore: its words, or why it failed (round 40, Mica A3.3: one step that throws no longer skips the steps after it). */
    private interface Step {
        String run() throws IOException;
    }

    private static void step(StringBuilder s, String what, Step st) {
        String t;
        try {
            t = st.run();
        } catch (IOException | RuntimeException e) {
            t = what + " NOT back: " + e.getMessage();
        }
        if (t != null && !t.isEmpty()) {
            s.append(s.length() > 0 ? "; " : "").append(t);
        }
    }

    private static String restore(final Context c, final boolean location) {
        HotspotJournal.note("app session restore");
        synchronized (WORK) {
            synchronized (LOCK) {
                if (users > 0) {
                    return ""; // an app was asked for again while this restore waited for its turn: it keeps what it needs (restoreNow sets 0 first)
                }
            }
            final StringBuilder s = new StringBuilder();
            final SharedPreferences p = prefs(c);
            if (p.getBoolean("densityOn", false)) {
                step(s, "density", () -> {
                    String orig = p.getString("origDensity", "reset");
                    Priv.Result r = Priv.run(orig.matches("\\d+") ? "wm density " + orig : "wm density reset", 15);
                    if (r.ok()) {
                        p.edit().putBoolean("densityOn", false).commit();
                        return "density back";
                    }
                    return "density NOT back: " + r.out.trim();
                });
            }
            if (p.getBoolean("fontOn", false)) {
                step(s, "text size", () -> {
                    String orig = p.getString("origFont", "null");
                    Priv.Result r = Priv.run(isScale(orig) ? "settings put system font_scale " + orig : "settings delete system font_scale", 10);
                    if (r.ok()) {
                        p.edit().putBoolean("fontOn", false).commit();
                        return "text size back";
                    }
                    return "text size NOT back: " + r.out.trim();
                });
            }
            if (p.getBoolean("imeOn", false)) {
                step(s, "keyboard", () -> keyboardBack(c, p));
            }
            if (p.getBoolean("motionOn", false)) {
                step(s, "animations", () -> motionBack(p));
            }
            if (location && p.getBoolean("locSet", false)) {
                step(s, "location", () -> {
                    int orig = p.getInt("locOrig", -1);
                    if (orig == 0) {
                        SwitchWords.Said said = PhoneLocation.set(c, false);
                        if (said.done) {
                            p.edit().putBoolean("locSet", false).commit();
                        }
                        return said.text;
                    }
                    p.edit().putBoolean("locSet", false).commit(); // it was on (or not known) before: left alone
                    return "";
                });
            }
            if (s.length() > 0) {
                status = s.toString();
            }
            return s.toString();
        }
    }

    /** RemoteKeyboard's id as Android writes it in default_input_method ("com.tj.linkmeter/.RemoteKeyboard"). */
    private static String myKeyboard(Context c) {
        return new android.content.ComponentName(c, RemoteKeyboard.class).flattenToShortString();
    }

    /** Only an input method id ("package/.Class") ever reaches the shell. */
    private static boolean isImeId(String s) {
        return s != null && s.matches("[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+");
    }

    /**
     * Makes RemoteKeyboard the phone's keyboard. The user's keyboard is written down BEFORE anything changes, so a cut-off can still
     * put it back; the change is believed only when the phone reads it back.
     */
    private static String keyboardLocked(Context c, String read) {
        SharedPreferences p = prefs(c);
        String me = myKeyboard(c);
        try {
            // round 40: the keyboard as begin's one read saw it (a second read only when that read failed)
            String cur = read != null ? read.trim() : Priv.run("settings get secure default_input_method", 8).out.trim();
            if (cur.equals(me)) {
                kbOn = isImeId(p.getString("origIme", "")); // still in place from a session that was cut off: its saved keyboard stands
                if (!kbOn) {
                    return "the tablet's keyboard NOT used: the phone's own keyboard is not known";
                }
                p.edit().putBoolean("imeOn", true).commit();
                return "the tablet's keyboard";
            }
            if (!isImeId(cur)) {
                return "the tablet's keyboard NOT used: the phone did not say which keyboard it has (" + cur + ")";
            }
            p.edit().putString("origIme", cur).putBoolean("imeOn", true).commit();
            Priv.Result r = Priv.run("ime enable " + me + " >/dev/null 2>&1; ime set " + me + " >/dev/null 2>&1; settings get secure default_input_method", 10);
            String now = r.out.trim();
            if (now.endsWith(me)) {
                kbOn = true;
                return "the tablet's keyboard";
            }
            Priv.run("ime disable " + me + " >/dev/null 2>&1", 8);
            p.edit().putBoolean("imeOn", false).commit();
            return "the tablet's keyboard NOT used: the phone kept " + now;
        } catch (IOException e) {
            return "the tablet's keyboard NOT used: " + e.getMessage();
        }
    }

    /** Puts the user's own keyboard back (only while RemoteKeyboard is still the phone's keyboard: a keyboard the user chose meanwhile stays). */
    private static String keyboardBack(Context c, SharedPreferences p) throws IOException {
        String me = myKeyboard(c);
        String orig = p.getString("origIme", "");
        Priv.Result read = Priv.run("settings get secure default_input_method", 8);
        String cur = read.out.trim();
        if (read.timedOut || !isImeId(cur)) {
            // round 41 (pre-release R2): a read that timed out or said nothing usable is not "the user chose another keyboard": nothing is
            // disabled, the journal stays, and the retries put it back later (Priv.run does not throw for a slow shell)
            return "keyboard NOT back: could not read the phone's keyboard (" + cur + ")";
        }
        if (cur.equals(me)) {
            if (!isImeId(orig)) {
                return "keyboard NOT back: the phone's own keyboard is not known (choose it in the phone's settings)";
            }
            Priv.Result r = Priv.run("ime set " + orig + " >/dev/null 2>&1; settings get secure default_input_method", 10);
            if (!r.out.trim().endsWith(orig)) {
                return "keyboard NOT back: " + r.out.trim();
            }
        }
        Priv.run("ime disable " + me + " >/dev/null 2>&1", 8);
        kbOn = false;
        p.edit().putBoolean("imeOn", false).commit();
        return "keyboard back";
    }

    /**
     * Round 40: everything begin needs, in ONE shell call (PhoneReadings.READ_ALL; it parses the answer): the text size, the keyboard, the
     * three animation scales and what `wm density` / `wm size` say. null when the call failed (each step then reads for itself).
     */
    private static String readAll() {
        try {
            Priv.Result r = Priv.run(PhoneReadings.READ_ALL, 10);
            // round 41 (Mica B7): a read cut off by its time limit is not believed (each step then reads for itself)
            return r.out == null || r.timedOut ? null : r.out;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Round 44 (Mica K8): a text size as Android writes it, a plain number of a believable size ("1.15"); "...", "1.2.3" or "" are not,
     * and are never written down or put back (the regex before took any run of digits and dots).
     */
    static boolean isScale(String v) {
        if (v == null || !v.matches("[0-9]{1,2}(\\.[0-9]{1,12})?")) {
            return false;
        }
        double d = Double.parseDouble(v);
        return d >= 0.25 && d <= 4;
    }

    /** The system text size (Settings > font size) for as long as an app is shown: some apps size their text by it and clip it when it is large. */
    private static String fontLocked(Context c, int pct, String read, int[] settle) {
        SharedPreferences p = prefs(c);
        try {
            String v = read != null ? read.trim() : Priv.run("settings get system font_scale 2>&1", 8).out.trim(); // round 40: begin's one read
            if (!isScale(v) && !"null".equals(v)) {
                // round 43 (Mica C4): begin's read came back empty, ask once more; round 44 (Mica K8): a read of its own that came back
                // garbled gets its second ask too
                v = Priv.run("settings get system font_scale 2>&1", 8).out.trim();
            }
            if (!p.getBoolean("fontOn", false) && !isScale(v) && !"null".equals(v)) {
                // round 43 (Mica C4): an empty or garbled answer used to be written down as "null" (never set), and the restore then deleted
                // the user's own text size. Not knowing the phone's value now means not changing it.
                return "text size not changed: could not read it (" + v + ")";
            }
            if (!p.getBoolean("fontOn", false)) {
                p.edit().putString("origFont", isScale(v) ? v : "null").putBoolean("fontOn", true).commit(); // written down first
            }
            String scale = String.format(java.util.Locale.US, "%.2f", pct / 100.0);
            if (sameNumber(v, scale)) {
                return "text size " + scale + " (already)"; // round 39 (GemRev F4): nothing written, so no 0.8 s wait for a re-layout
            }
            Priv.Result r = Priv.run("settings put system font_scale " + scale + " 2>&1", 10);
            if (!r.ok()) {
                return "text size not changed: " + r.out.trim();
            }
            settle[0] = Math.max(settle[0], 800); // waited for by begin, once (round 41)
            return "text size " + scale;
        } catch (IOException e) {
            return "text size not changed: " + e.getMessage();
        }
    }

    /**
     * Round 39 (MotionPlan): the three animation scales to 0 while the app is shown. The phone's own values are written down (commit, so a
     * cut-off cannot lose them) before the first is changed; the next app of the same session finds them written down already.
     * Round 40 (M5 / S1 / A3.2): at most ONE shell call here (was up to seven): begin's read gives the values now; when all three are
     * already what this mode wants (a reconnect, the next app of a session) nothing is written at all; otherwise the three writes and
     * their read-back go in one call. A scale left at either of this class's values by an earlier mode still counts as ours when it is
     * put back (MotionPlan.restoreCommand), so a mode change cut off half way can no longer leave a scale behind.
     */
    /** Round 43 (Mica C4): every scale reads as a number or as "null" (never set), so what is written down is the phone's own value. */
    private static boolean readable(java.util.Map<String, String> now) {
        for (String k : MotionPlan.KEYS) {
            String v = now == null ? null : now.get(k);
            v = v == null ? "" : v.trim();
            if (!v.matches("[0-9]+(\\.[0-9]+)?") && !"null".equals(v)) {
                return false;
            }
        }
        return true;
    }

    private static String motionLocked(Context c, boolean fast, java.util.Map<String, String> read) {
        SharedPreferences p = prefs(c);
        try {
            java.util.Map<String, String> now = read;
            if (now == null || !now.keySet().containsAll(java.util.Arrays.asList(MotionPlan.KEYS))) {
                now = PhoneReadings.parse(Priv.run(MotionPlan.readCommand(), 8).out);
            }
            if (!p.getBoolean("motionOn", false) && !readable(now)) {
                // round 43 (Mica C4): an empty or garbled value used to be written down as "null" (never set), and the restore then
                // deleted the user's own scale. Ask once more; not knowing the phone's values means not changing them.
                now = PhoneReadings.parse(Priv.run(MotionPlan.readCommand(), 8).out);
                if (!readable(now)) {
                    return "animations not changed: could not read them";
                }
            }
            SharedPreferences.Editor e = p.edit();
            if (!p.getBoolean("motionOn", false)) {
                for (String k : MotionPlan.KEYS) {
                    e.putString("origMotion_" + k, MotionPlan.original(now.get(k)));
                }
                e.putBoolean("motionOn", true);
            }
            for (String k : MotionPlan.KEYS) {
                e.putString("wroteMotion_" + k, MotionPlan.value(k, fast)); // what restore looks for (a user's change is anything else)
            }
            e.commit(); // written down first
            String words = fast ? "animations off, app animations fast" : "animations off";
            if (MotionPlan.allOurs(now, fast)) {
                return words + " (already)";
            }
            java.util.Map<String, String> back = PhoneReadings.parse(Priv.run(MotionPlan.writeAndReadCommand(fast), 12).out);
            int bad = 0;
            StringBuilder which = new StringBuilder();
            for (String k : MotionPlan.KEYS) {
                if (!MotionPlan.isOurs(back.get(k), MotionPlan.value(k, fast))) {
                    bad++;
                    which.append(which.length() > 0 ? ", " : "").append(k).append("=").append(back.get(k));
                }
            }
            return bad == 0 ? words + " (checked)" : "animations: " + bad + " of 3 did not take (" + which + ")";
        } catch (IOException e) {
            return "animations not changed: " + e.getMessage();
        }
    }

    /** Puts the animation scales back as MotionPlan says (a scale the user changed meanwhile is left). Round 40: one read and one write call. */
    private static String motionBack(SharedPreferences p) throws IOException {
        Priv.Result read = Priv.run(MotionPlan.readCommand(), 8);
        java.util.Map<String, String> now = PhoneReadings.parse(read.out);
        for (String k : MotionPlan.KEYS) {
            if (read.timedOut || now.get(k) == null || now.get(k).trim().isEmpty()) {
                // round 41 (pre-release R2): a cut-off or empty read made every step look "changed by the user" and cleared the journal with
                // the scales still at 0: now nothing is cleared and the retries try again
                return "animations NOT back: could not read them";
            }
        }
        StringBuilder cmd = new StringBuilder();
        for (String k : MotionPlan.KEYS) {
            String one = MotionPlan.restoreCommand(k, p.getString("origMotion_" + k, "null"), now.get(k), p.getString("wroteMotion_" + k, "0"));
            if (one != null) {
                cmd.append(one).append(" 2>&1; ");
            }
        }
        if (cmd.length() > 0) {
            java.util.Map<String, String> after = PhoneReadings.parse(Priv.run(cmd + MotionPlan.readCommand(), 12).out);
            int failed = 0;
            for (String k : MotionPlan.KEYS) {
                if (MotionPlan.restoreCommand(k, p.getString("origMotion_" + k, "null"), now.get(k), p.getString("wroteMotion_" + k, "0")) != null
                        && !MotionPlan.isRestored(after.get(k), p.getString("origMotion_" + k, "null"))) {
                    failed++;
                }
            }
            if (failed > 0) {
                return "animations NOT back (" + failed + " of 3)";
            }
        }
        p.edit().putBoolean("motionOn", false).commit();
        return "animations back";
    }

    /** Whether two numbers written by the shell are the same value ("1.0" and "1.00"); false for anything that is not a number. */
    static boolean sameNumber(String a, String b) {
        try {
            return Math.abs(Double.parseDouble(a.trim()) - Double.parseDouble(b.trim())) < 0.001;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String densityLocked(Context c, int dpi, String read, int[] settle) {
        SharedPreferences p = prefs(c);
        try {
            String said = PhoneReadings.densityReadWhole(read) ? read : null; // round 40: begin's one read ("Override density: N")
            if (said == null) {
                // round 41 (Mica B7): begin's read failed or was cut off. Its lack of an "Override density" line meant "the user had none",
                // and restore later RESET a density the user had set. Read again; with no whole answer the density is not touched at all.
                Priv.Result own = Priv.run("wm density 2>&1", 8);
                if (own.timedOut || !PhoneReadings.densityReadWhole(own.out)) {
                    return "density not changed: the phone's density could not be read (" + own.out.trim() + ")";
                }
                said = own.out;
            }
            Matcher m = OVERRIDE.matcher(said);
            boolean has = m.find();
            if (!p.getBoolean("densityOn", false)) {
                p.edit().putString("origDensity", has ? m.group(1) : "reset").putBoolean("densityOn", true).commit(); // written down first
            }
            if (has && sameNumber(m.group(1), String.valueOf(dpi))) {
                return "density " + dpi + " (already)"; // round 39 (GemRev F4): the next app of a session skips the 1.2 s re-layout wait
            }
            Priv.Result r = Priv.run("wm density " + dpi + " 2>&1", 15);
            if (!r.ok()) {
                return "density not changed: " + r.out.trim();
            }
            settle[0] = Math.max(settle[0], 1200); // the phone re-lays-out its screens; begin waits once, then the app's display is made
            return "density " + dpi;
        } catch (IOException e) {
            return "density not changed: " + e.getMessage();
        }
    }

    private static String locationLocked(Context c, boolean on) {
        SharedPreferences p = prefs(c);
        if (!p.getBoolean("locSet", false)) {
            Boolean before = PhoneLocation.on(c);
            p.edit().putInt("locOrig", before == null ? -1 : before ? 1 : 0).putBoolean("locSet", true).commit(); // written down first
        }
        return PhoneLocation.set(c, on).text;
    }

    /** The side bar's Location button (and a plain read when on is null). Answer: JSON. */
    static String location(Context c, Boolean on) {
        synchronized (WORK) {
            String text = "";
            boolean active;
            synchronized (LOCK) {
                active = users > 0;
            }
            if (on != null) {
                // during an app: remembered, so that it goes back to what it was when the app is left
                text = active ? locationLocked(c, on) : PhoneLocation.set(c, on).text;
            }
            Boolean now = PhoneLocation.on(c);
            return "{\"on\":" + (now != null && now) + ",\"known\":" + (now != null) + ",\"msg\":" + org.json.JSONObject.quote(text) + "}";
        }
    }
}
