package com.tj.linkmeter;

import java.util.HashMap;
import java.util.Map;

/**
 * No Android in here (tested in tools/test/PhoneReadingsTest.java). Round 40 (M5 of docs/REVIEW_v0.2.279.md, Gemini S1, Mica A3): what
 * AppSession.begin needs to know about the phone, read in ONE shell call instead of one per setting (each call starts a shell through
 * Shizuku, tens to hundreds of milliseconds on the A15, added to every Run app start and reconnect).
 */
final class PhoneReadings {
    private PhoneReadings() {
    }

    /** The settings read as "key=value" lines. Only these keys are parsed. */
    static final String[] KEYS = {"font_scale", "ime", "window_animation_scale", "transition_animation_scale", "animator_duration_scale"};

    /** The one shell call: the key lines, then what `wm density` and `wm size` say (for the status and the "Override density" read). */
    static final String READ_ALL = "echo \"font_scale=$(settings get system font_scale)\"; "
            + "echo \"ime=$(settings get secure default_input_method)\"; "
            + "echo \"window_animation_scale=$(settings get global window_animation_scale)\"; "
            + "echo \"transition_animation_scale=$(settings get global transition_animation_scale)\"; "
            + "echo \"animator_duration_scale=$(settings get global animator_duration_scale)\"; "
            + "wm density 2>&1 | tr '\\n' ' '; echo; wm size 2>&1 | tr '\\n' ' '";

    /** The known "key=value" lines of the shell's answer (the last one wins; a key that is missing is not in the map). */
    static Map<String, String> parse(String out) {
        Map<String, String> m = new HashMap<>();
        if (out == null) {
            return m;
        }
        for (String line : out.split("\n")) {
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String k = line.substring(0, eq).trim();
            for (String known : KEYS) {
                if (known.equals(k)) {
                    m.put(k, line.substring(eq + 1).trim());
                }
            }
        }
        return m;
    }

    /** The status's first part as before round 40: the text size and what wm says, on one line of printable characters. */
    static String summary(String out) {
        if (out == null) {
            return "";
        }
        StringBuilder b = new StringBuilder();
        for (String line : out.split("\n")) {
            String t = line.trim();
            if (t.isEmpty()) {
                continue;
            }
            int eq = t.indexOf('=');
            String k = eq > 0 ? t.substring(0, eq) : "";
            if (!k.isEmpty() && !"font_scale".equals(k) && parse(t).containsKey(k)) {
                continue; // the keyboard and the scales have their own words later in the status
            }
            b.append(b.length() > 0 ? " " : "").append(t);
        }
        return b.toString().replaceAll("[^\\x20-\\x7e]", " ").replaceAll("\\s+", " ").trim();
    }

    /**
     * Round 41 (Mica B7): wm density's answer is whole when it names the physical density, which it always does, with or without an
     * override. A cut-off or failed read does not, and then its missing "Override density" must not be taken for "no override".
     */
    static boolean densityReadWhole(String said) {
        return said != null && PHYSICAL.matcher(said).find();
    }

    private static final java.util.regex.Pattern PHYSICAL = java.util.regex.Pattern.compile("Physical density:\\s*\\d+");
}
