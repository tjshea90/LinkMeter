package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/MotionPlanTest.java). Round 39, "MotionOff" (from the Deck, Shell and Hub plans): while an app
 * is shown on the tablet on a display of its own, the phone's three animation scales are 0, so a page change or a menu arrives as one
 * picture instead of a dozen half-drawn ones (each costs bitrate and shows as blur on the tablet). What the phone had is written down
 * BEFORE anything is changed, and put back when the app is closed (or at the service's start after a cut-off). A scale the user changed
 * while the app was shown (it is no longer 0) is left as the user set it. A scale that was never set on the phone is deleted again
 * rather than written as 1, so the phone is exactly as it was. Never for an app on the phone's own screen (Novig): no phone setting is
 * changed for those.
 */
final class MotionPlan {
    /** The three animation scales of Settings > Developer options, in Settings.Global. */
    static final String[] KEYS = {"window_animation_scale", "transition_animation_scale", "animator_duration_scale"};

    private MotionPlan() {
    }

    /** What to write down for a scale as the shell read it: a number as it is, anything else (null, an error) as "null" = was not set. */
    static String original(String shellValue) {
        String v = shellValue == null ? "" : shellValue.trim();
        return v.matches("[0-9]+(\\.[0-9]+)?") ? v : "null";
    }

    /** Whether the shell's value is a scale of 0 (what this class writes). */
    static boolean isOff(String shellValue) {
        String v = shellValue == null ? "" : shellValue.trim();
        if (!v.matches("[0-9]+(\\.[0-9]+)?")) {
            return false;
        }
        return Double.parseDouble(v) == 0.0;
    }

    /** The shell line that turns one scale off. Only the known keys ever reach the shell. */
    static String offCommand(String key) {
        return offCommand(key, false);
    }

    /**
     * Round 39, from Muse's Phase 1 follow-up: "fast" keeps the apps' own animations at a tenth of their time (animator 0.1) instead of
     * none. Window and page-change animations are still 0. Some apps' spinners and progress bars stand still at 0 and look frozen; at
     * 0.1 they still move, and a page change is still one picture.
     */
    static String offCommand(String key, boolean fast) {
        String v = value(key, fast);
        return v == null ? null : "settings put global " + key + " " + v;
    }

    /** What this class writes for a key: "0", or "0.1" for the animator scale in fast mode (null: not one of ours). */
    static String value(String key, boolean fast) {
        if (!known(key)) {
            return null;
        }
        return fast && "animator_duration_scale".equals(key) ? "0.1" : "0";
    }

    /** Whether the shell's value is what was written (so restoring will not undo a change the user made meanwhile). */
    static boolean isOurs(String shellValue, String wrote) {
        String v = shellValue == null ? "" : shellValue.trim();
        String w = wrote == null ? "0" : wrote.trim();
        if (!v.matches("[0-9]+(\\.[0-9]+)?") || !w.matches("[0-9]+(\\.[0-9]+)?")) {
            return false;
        }
        return Math.abs(Double.parseDouble(v) - Double.parseDouble(w)) < 0.0001;
    }

    /**
     * The shell line that puts one scale back, or null to leave it: when the user changed it while the app was shown (it is not 0 now),
     * or the key is not one of ours. "null" written down = it was not set: deleted again.
     */
    static String restoreCommand(String key, String original, String now) {
        return restoreCommand(key, original, now, "0");
    }

    /**
     * As above, where wrote is what was written for this key ("0", or "0.1" in fast mode). Round 40 (Mica A3.2): a value this class writes
     * in EITHER mode also counts as ours, unless the phone had that very value before: a mode change (fast to all off, or back) whose write
     * was cut off left the other mode's value with the new mode's note, and that scale was then never put back.
     */
    static String restoreCommand(String key, String original, String now, String wrote) {
        if (!known(key)) {
            return null;
        }
        boolean ours = isOurs(now, wrote)
                || ((isOurs(now, value(key, false)) || isOurs(now, value(key, true))) && !isOurs(now, original(original)));
        if (!ours) {
            return null;
        }
        String o = original(original);
        return "null".equals(o) ? "settings delete global " + key : "settings put global " + key + " " + o;
    }

    /** Round 40: one shell call that prints the three scales as "key=value" lines (PhoneReadings.parse reads them). */
    static String readCommand() {
        StringBuilder b = new StringBuilder();
        for (String k : KEYS) {
            b.append(b.length() > 0 ? "; " : "").append("echo \"").append(k).append("=$(settings get global ").append(k).append(")\"");
        }
        return b.toString();
    }

    /** Round 40: the three writes of a mode and their read-back, in one shell call (was seven). */
    static String writeAndReadCommand(boolean fast) {
        StringBuilder b = new StringBuilder();
        for (String k : KEYS) {
            b.append(offCommand(k, fast)).append(" 2>&1; ");
        }
        return b.append(readCommand()).toString();
    }

    /** Whether all three scales read are already what this mode writes (then nothing needs to be written: a reconnect). */
    static boolean allOurs(java.util.Map<String, String> now, boolean fast) {
        if (now == null) {
            return false;
        }
        for (String k : KEYS) {
            if (!isOurs(now.get(k), value(k, fast))) {
                return false;
            }
        }
        return true;
    }

    /** Whether a scale read after a restore is the phone's own value again ("null" written down: the setting is gone, which reads "null"). */
    static boolean isRestored(String now, String original) {
        String o = original(original);
        String v = now == null ? "" : now.trim();
        if ("null".equals(o)) {
            return !v.matches("[0-9]+(\\.[0-9]+)?");
        }
        return isOurs(v, o);
    }

    private static boolean known(String key) {
        for (String k : KEYS) {
            if (k.equals(key)) {
                return true;
            }
        }
        return false;
    }
}
