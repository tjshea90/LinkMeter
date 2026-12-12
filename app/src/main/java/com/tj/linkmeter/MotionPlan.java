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
        return known(key) ? "settings put global " + key + " 0" : null;
    }

    /**
     * The shell line that puts one scale back, or null to leave it: when the user changed it while the app was shown (it is not 0 now),
     * or the key is not one of ours. "null" written down = it was not set: deleted again.
     */
    static String restoreCommand(String key, String original, String now) {
        if (!known(key) || !isOff(now)) {
            return null;
        }
        String o = original(original);
        return "null".equals(o) ? "settings delete global " + key : "settings put global " + key + " " + o;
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
