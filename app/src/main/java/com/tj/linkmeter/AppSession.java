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
        SharedPreferences p = prefs(c);
        StringBuilder sb = new StringBuilder();
        if (p.getBoolean("fontOn", false)) {
            sb.append("text size changed");
        }
        if (p.getBoolean("densityOn", false)) {
            sb.append(sb.length() > 0 ? ", " : "").append("screen density changed");
        }
        if (p.getBoolean("locSet", false)) {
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
            H.removeCallbacks(RESTORE);
        }
        StringBuilder s = new StringBuilder();
        HotspotJournal.note("app session begin (text size " + fontPct + ", density " + dpi + ", location " + loc + ")");
        synchronized (WORK) {
            try {
                s.append(readings(c));
                if (fontPct > 0) {
                    s.append("; ").append(fontLocked(c, fontPct));
                }
                if (dpi > 0) {
                    s.append("; ").append(densityLocked(c, dpi));
                }
                if (loc) {
                    if (s.length() > 0) {
                        s.append("; ");
                    }
                    s.append(locationLocked(c, true));
                }
                if (kb) {
                    s.append(s.length() > 0 ? "; " : "").append(keyboardLocked(c));
                }
                if (motion > 0) {
                    s.append(s.length() > 0 ? "; " : "").append(motionLocked(c, motion == 2));
                }
            } catch (RuntimeException e) {
                s.append("failed: ").append(e);
            }
        }
        status = s.toString();
    }

    /** The video that called {@link #begin} ended. */
    static void end(Context c, boolean wasBegun) {
        if (!wasBegun) {
            return;
        }
        synchronized (LOCK) {
            if (users > 0) {
                users--;
            }
            if (users == 0) {
                H.postDelayed(RESTORE, RESTORE_DELAY_MS);
            }
        }
    }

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
                new Thread(() -> { restore(app); }, "linkmeter-appsession-restore").start();
            }
        }
    };

    /** Puts density and location back (from the service start too: the app died while an app was shown). */
    static void recover(Context c) {
        appCtx = c.getApplicationContext();
        if (prefs(c).getBoolean("densityOn", false) || prefs(c).getBoolean("locSet", false) || prefs(c).getBoolean("fontOn", false)
                || prefs(c).getBoolean("imeOn", false) || prefs(c).getBoolean("motionOn", false)) {
            new Thread(() -> { restore(c.getApplicationContext()); }, "linkmeter-appsession-recover").start();
        }
    }

    /**
     * Puts the three settings back RIGHT NOW and ends every session, for "put the phone to rest" ({@link PhoneTidy}): the delayed restore would
     * come 5 s after the last video, in the middle of the sleep. "" when this app had changed nothing. Safe to call at any time.
     */
    static String restoreNow(Context c) {
        appCtx = c.getApplicationContext();
        synchronized (LOCK) {
            users = 0;
            H.removeCallbacks(RESTORE);
        }
        if (holding(c).isEmpty()) {
            return "";
        }
        return restore(appCtx);
    }

    private static String restore(Context c) {
        HotspotJournal.note("app session restore");
        synchronized (WORK) {
            synchronized (LOCK) {
                if (users > 0) {
                    return ""; // an app was asked for again while this restore waited for its turn: it keeps what it needs (restoreNow sets 0 first)
                }
            }
            StringBuilder s = new StringBuilder();
            try {
                SharedPreferences p = prefs(c);
                if (p.getBoolean("densityOn", false)) {
                    String orig = p.getString("origDensity", "reset");
                    Priv.Result r = Priv.run(orig.matches("\\d+") ? "wm density " + orig : "wm density reset", 15);
                    if (r.ok()) {
                        p.edit().putBoolean("densityOn", false).commit();
                        s.append("density back");
                    } else {
                        s.append("density NOT back: ").append(r.out.trim());
                    }
                }
                if (p.getBoolean("fontOn", false)) {
                    String orig = p.getString("origFont", "null");
                    Priv.Result r = Priv.run(orig.matches("[0-9.]+") ? "settings put system font_scale " + orig : "settings delete system font_scale", 10);
                    if (r.ok()) {
                        p.edit().putBoolean("fontOn", false).commit();
                        s.append(s.length() > 0 ? "; " : "").append("text size back");
                    } else {
                        s.append(s.length() > 0 ? "; " : "").append("text size NOT back: ").append(r.out.trim());
                    }
                }
                if (p.getBoolean("imeOn", false)) {
                    s.append(s.length() > 0 ? "; " : "").append(keyboardBack(c, p));
                }
                if (p.getBoolean("motionOn", false)) {
                    s.append(s.length() > 0 ? "; " : "").append(motionBack(p));
                }
                if (p.getBoolean("locSet", false)) {
                    int orig = p.getInt("locOrig", -1);
                    if (orig == 0) {
                        SwitchWords.Said said = PhoneLocation.set(c, false);
                        if (said.done) {
                            p.edit().putBoolean("locSet", false).commit();
                        }
                        s.append(s.length() > 0 ? "; " : "").append(said.text);
                    } else {
                        p.edit().putBoolean("locSet", false).commit(); // it was on (or not known) before: left alone
                    }
                }
            } catch (IOException | RuntimeException e) {
                s.append("restore failed: ").append(e.getMessage());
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
    private static String keyboardLocked(Context c) {
        SharedPreferences p = prefs(c);
        String me = myKeyboard(c);
        try {
            String cur = Priv.run("settings get secure default_input_method", 8).out.trim();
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
        String cur = Priv.run("settings get secure default_input_method", 8).out.trim();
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

    /** What the phone says about its own screen and text size, as the first part of the status (so a wrong picture can be understood). */
    private static String readings(Context c) {
        try {
            Priv.Result r = Priv.run("echo \"font_scale=$(settings get system font_scale)\"; wm density 2>&1 | tr '\\n' ' '; wm size 2>&1 | tr '\\n' ' '", 8);
            return r.out.replaceAll("[^\\x20-\\x7e]", " ").trim().replaceAll("\\s+", " ");
        } catch (IOException e) {
            return "readings failed: " + e.getMessage();
        }
    }

    /** The system text size (Settings > font size) for as long as an app is shown: some apps size their text by it and clip it when it is large. */
    private static String fontLocked(Context c, int pct) {
        SharedPreferences p = prefs(c);
        try {
            Priv.Result now = Priv.run("settings get system font_scale 2>&1", 8);
            String v = now.out.trim();
            if (!p.getBoolean("fontOn", false)) {
                p.edit().putString("origFont", v.matches("[0-9.]+") ? v : "null").putBoolean("fontOn", true).commit(); // written down first
            }
            String scale = String.format(java.util.Locale.US, "%.2f", pct / 100.0);
            if (sameNumber(v, scale)) {
                return "text size " + scale + " (already)"; // round 39 (GemRev F4): nothing written, so no 0.8 s wait for a re-layout
            }
            Priv.Result r = Priv.run("settings put system font_scale " + scale + " 2>&1", 10);
            if (!r.ok()) {
                return "text size not changed: " + r.out.trim();
            }
            Thread.sleep(800);
            return "text size " + scale;
        } catch (IOException e) {
            return "text size not changed: " + e.getMessage();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "text size: interrupted";
        }
    }

    /**
     * Round 39 (MotionPlan): the three animation scales to 0 while the app is shown. The phone's own values are written down (commit, so a
     * cut-off cannot lose them) before the first is changed; the next app of the same session finds them written down already.
     */
    private static String motionLocked(Context c, boolean fast) {
        SharedPreferences p = prefs(c);
        try {
            SharedPreferences.Editor e = p.edit();
            if (!p.getBoolean("motionOn", false)) {
                for (String k : MotionPlan.KEYS) {
                    e.putString("origMotion_" + k, MotionPlan.original(Priv.run("settings get global " + k + " 2>&1", 8).out));
                }
                e.putBoolean("motionOn", true);
            }
            for (String k : MotionPlan.KEYS) {
                e.putString("wroteMotion_" + k, MotionPlan.value(k, fast)); // what restore looks for (a user's change is anything else)
            }
            e.commit(); // written down first
            StringBuilder cmd = new StringBuilder();
            for (String k : MotionPlan.KEYS) {
                cmd.append(cmd.length() > 0 ? "; " : "").append(MotionPlan.offCommand(k, fast));
            }
            Priv.Result r = Priv.run(cmd + " 2>&1", 10);
            if (!r.ok()) {
                return "animations not changed: " + r.out.trim(); // the app is still shown; restore finds nothing of ours to undo
            }
            int bad = 0; // read back: the phone really has them (Muse's Phase 1 follow-up)
            for (String k : MotionPlan.KEYS) {
                if (!MotionPlan.isOurs(Priv.run("settings get global " + k + " 2>&1", 8).out, MotionPlan.value(k, fast))) {
                    bad++;
                }
            }
            return bad == 0 ? (fast ? "animations off, app animations fast (checked)" : "animations off (checked)")
                    : "animations: " + bad + " of 3 did not take";
        } catch (IOException e) {
            return "animations not changed: " + e.getMessage();
        }
    }

    /** Puts the animation scales back as MotionPlan says (a scale the user changed meanwhile is left). */
    private static String motionBack(SharedPreferences p) throws IOException {
        int failed = 0;
        for (String k : MotionPlan.KEYS) {
            String now = Priv.run("settings get global " + k + " 2>&1", 8).out;
            String cmd = MotionPlan.restoreCommand(k, p.getString("origMotion_" + k, "null"), now, p.getString("wroteMotion_" + k, "0"));
            if (cmd != null && !Priv.run(cmd + " 2>&1", 8).ok()) {
                failed++;
            }
        }
        if (failed == 0) {
            p.edit().putBoolean("motionOn", false).commit();
            return "animations back";
        }
        return "animations NOT back (" + failed + " of 3)";
    }

    /** Whether two numbers written by the shell are the same value ("1.0" and "1.00"); false for anything that is not a number. */
    static boolean sameNumber(String a, String b) {
        try {
            return Math.abs(Double.parseDouble(a.trim()) - Double.parseDouble(b.trim())) < 0.001;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String densityLocked(Context c, int dpi) {
        SharedPreferences p = prefs(c);
        try {
            Priv.Result now = Priv.run("wm density 2>&1", 8);
            Matcher m = OVERRIDE.matcher(now.out);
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
            Thread.sleep(1200); // the phone re-lays-out its screens; the app's display is made after that
            return "density " + dpi;
        } catch (IOException e) {
            return "density not changed: " + e.getMessage();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "density: interrupted";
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
