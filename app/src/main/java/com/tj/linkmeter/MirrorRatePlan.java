package com.tj.linkmeter;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Round 43 (Tj: yes to a 60 Hz phone screen while the Screen tab shares it). Pure Java, tested (tools/test/MirrorRatePlanTest.java).
 *
 * Why: the phone's panel draws 90 pictures a second and the tablet shows 60, so the video of the phone's own screen keeps two of every
 * three pictures, 11 ms then 22 ms apart, and motion steps unevenly. Run app has its own 60 Hz display and moves evenly. While the phone's
 * screen is shared, its panel is asked for 60 Hz; when sharing stops it is put back as it was.
 *
 * How: two Android settings, each only where the first was not enough, each written down before it is changed and put back only while
 * it still holds what was written (a change the user made meanwhile stays):
 *   1. {@code settings system peak_refresh_rate}: the "smooth display" cap Android itself reads (DisplayModeDirector);
 *   2. the user-preferred display mode ({@code cmd display set-user-preferred-display-mode W H 60}), when the panel still runs above 60.
 * The rate the panel really runs at is read back from {@code dumpsys display} ("renderFrameRate").
 */
final class MirrorRatePlan {
    private MirrorRatePlan() {
    }

    static final String TARGET = "60";

    /** What dumpsys display says about the built-in screen. */
    static final class Panel {
        float renderFps = -1; // -1: not found
        int userPreferredModeId = -2; // -2: not found; -1: none chosen (Android's default)
        int width = -1;
        int height = -1;
        float preferredFps = -1; // the fps of the user-preferred mode, when one is chosen
        boolean has60; // a 60 Hz mode at the panel's own size
        float fps60 = -1; // that mode's own rate as Android prints it (the mode command wants an exact match)

        boolean known() {
            return renderFps > 0 && width > 0 && height > 0;
        }
    }

    static final String READ = "dumpsys display 2>&1 | grep -m 1 -E 'DisplayDeviceInfo\\{\"Built-in' | cut -c1-4000";

    private static final Pattern RENDER = Pattern.compile("renderFrameRate ([0-9]+(?:\\.[0-9]+)?)");
    private static final Pattern PREF = Pattern.compile("userPreferredModeId (-?[0-9]+)");
    private static final Pattern SIZE = Pattern.compile("\"Built-in[^\"]*\":[^,]*, ([0-9]+) x ([0-9]+)");
    private static final Pattern MODE = Pattern.compile("\\{id=([0-9]+),[^}]*?width=([0-9]+), height=([0-9]+), fps=([0-9]+(?:\\.[0-9]+)?)");

    static Panel parse(String out) {
        Panel p = new Panel();
        if (out == null) {
            return p;
        }
        Matcher m = RENDER.matcher(out);
        if (m.find()) {
            p.renderFps = Float.parseFloat(m.group(1));
        }
        m = PREF.matcher(out);
        if (m.find()) {
            p.userPreferredModeId = Integer.parseInt(m.group(1));
        }
        m = SIZE.matcher(out);
        if (m.find()) {
            p.width = Integer.parseInt(m.group(1));
            p.height = Integer.parseInt(m.group(2));
        }
        m = MODE.matcher(out);
        while (m.find()) {
            int id = Integer.parseInt(m.group(1));
            int w = Integer.parseInt(m.group(2));
            int h = Integer.parseInt(m.group(3));
            float fps = Float.parseFloat(m.group(4));
            if (w == p.width && h == p.height && Math.abs(fps - 60f) < 0.5f) {
                p.has60 = true;
                p.fps60 = fps;
            }
            if (id == p.userPreferredModeId) {
                p.preferredFps = fps;
            }
        }
        return p;
    }

    /** Whether the panel runs faster than the tablet can show (worth asking it for 60). */
    static boolean aboveTarget(Panel p) {
        return p.known() && p.renderFps > 61f;
    }

    /** The value read for a setting as it is written down: a number, or "null" (never set). Anything else cannot be written down. */
    static String original(String shellValue) {
        String v = shellValue == null ? "" : shellValue.trim();
        if (v.matches("[0-9]+(\\.[0-9]+)?") || "null".equals(v)) {
            return v;
        }
        return null;
    }

    static String peakWrite() {
        return "settings put system peak_refresh_rate " + TARGET + ".0 2>&1";
    }

    static String peakRead() {
        return "settings get system peak_refresh_rate 2>&1";
    }

    /** Whether the setting still holds what this class wrote (else the user changed it: left alone). */
    static boolean peakIsOurs(String now) {
        String v = now == null ? "" : now.trim();
        try {
            return Math.abs(Float.parseFloat(v) - 60f) < 0.01f;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    static String peakRestore(String original) {
        return original == null || "null".equals(original) ? "settings delete system peak_refresh_rate 2>&1"
                : "settings put system peak_refresh_rate " + original + " 2>&1";
    }

    static String modeWrite(Panel p) {
        return "cmd display set-user-preferred-display-mode " + p.width + " " + p.height + " " + (p.fps60 > 0 ? p.fps60 : 60f) + " 2>&1";
    }

    /**
     * Review R6: the phone maker's own rate choices (Samsung's Motion smoothness, its lowest rate). Written down at the first change; if they
     * differ at the put-back, the user changed the rate themselves meanwhile and it is left as they set it.
     */
    static final String OWN = "settings get secure refresh_rate_mode 2>&1; settings get system min_refresh_rate 2>&1";

    /** The OWN read as one comparable line; null when it could not be read. */
    static String own(String out) {
        if (out == null) {
            return null;
        }
        String v = out.trim().replaceAll("\\s+", " ");
        return v.isEmpty() || v.contains("xception") || v.contains("rror") ? null : v;
    }

    /**
     * Review R4: whether 60 Hz helps the video at a frame-rate cap (0 = none). 60 and 20 divide 60 evenly but not 90, so they step unevenly
     * from a 90 Hz screen; 10, 15 and 30 divide 90 evenly already, and 45 steps evenly only at 90.
     */
    static boolean helpsAt(int fpsCap) {
        return fpsCap == 0 || fpsCap == 60 || fpsCap == 20;
    }

    /**
     * Putting the user-preferred mode back: none chosen before means clearing ours; a mode chosen before is chosen again (its size and
     * rate). Null when what was before cannot be written as a command.
     */
    static String modeRestore(int originalId, int width, int height, float originalFps) {
        if (originalId == -1) {
            return "cmd display clear-user-preferred-display-mode 2>&1";
        }
        if (originalId >= 0 && width > 0 && height > 0 && originalFps > 0) {
            return "cmd display set-user-preferred-display-mode " + width + " " + height + " " + originalFps + " 2>&1";
        }
        return null;
    }

    /** Whether the user-preferred mode now is the one this class chose (a 60 Hz mode at the panel's size). */
    static boolean modeIsOurs(Panel now) {
        return now.userPreferredModeId >= 0 && Math.abs(now.preferredFps - 60f) < 0.5f;
    }
}
