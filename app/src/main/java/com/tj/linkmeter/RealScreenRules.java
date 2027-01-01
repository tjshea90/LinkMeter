package com.tj.linkmeter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure (tested offline): which apps must stay on the phone's OWN screen, for "Run app" (the tablet decides) and for the sharing of the phone's
 * screen (round 77: the phone's helper does, {@link FrontWatch}).
 *
 * Why (field report 2026-12-09): Novig rejected the phone's location as spoofed or remotely controlled when it was shown through Run
 * app, but not when the phone's screen was shared and controlled the ordinary way. Run app puts an app on a display of its own (a
 * public virtual display that Android lists to every app, and the app runs ON it); the ordinary way leaves the app on the phone's
 * real screen and only copies the picture. So an app on this list is not given a display of its own: the phone opens it on its own
 * screen, the tablet shows the phone's screen and sends the touches there, and nothing else about the phone is changed for it
 * (no text size, density, panel or black screen, no sound capture unless asked).
 *
 * The list is a few words; an app is on it when a word is part of its package name or its label. Four are always on it (round 77, Tj:
 * "always open and use them on the phone's own screen just like novig app already does"), the user adds more in Options > "Apps that stay
 * on the phone's own screen".
 */
final class RealScreenRules {
    private RealScreenRules() {}

    /**
     * Always on the list. Each is part of the app's package (us.novig.app, com.polymarket.android, com.prophetxsweepstake, com.kalshi.mobile)
     * and of its name. "prophetx", not "prophet": other apps are called Prophet.
     */
    static final String DEFAULT_WORDS = "novig, polymarket, prophetx, kalshi";
    /** A word shorter than this (letters and digits only) would match half the phone's apps, so it is ignored. */
    static final int MIN_WORD = 3;
    /** At most this many words are kept, and no more than this many characters are stored: the user's 30 and 400, and room for the four above. */
    static final int MAX_WORDS = 34;
    static final int MAX_TEXT = 440;

    /** The words of the text: separated by commas, semicolons or lines; lower case; short words dropped; each once; in order. Never null. */
    static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        String t = text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text;
        for (String raw : t.split("[,;\\n\\r]")) {
            String w = raw.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
            if (squash(w).length() < MIN_WORD || out.contains(w)) {
                continue;
            }
            out.add(w);
            if (out.size() >= MAX_WORDS) {
                break;
            }
        }
        return out;
    }

    /** The text as it is stored and shown: the kept words, joined by ", ". Normalizing it again changes nothing. */
    static String normalize(String text) {
        StringBuilder sb = new StringBuilder();
        for (String w : words(text)) {
            sb.append(sb.length() > 0 ? ", " : "").append(w);
        }
        return sb.toString();
    }

    /** The list that counts: the four that are always on it, then the user's own words (round 77: a list saved before that has only "novig"). */
    static String withDefault(String saved) {
        List<String> all = words(DEFAULT_WORDS);
        for (String w : words(saved)) {
            if (!all.contains(w)) {
                all.add(w);
            }
        }
        return String.join(", ", all);
    }

    /** The same list for the phone's helper: letters, digits and commas only, so it can stand in a shell command as it is. */
    static String arg(String text) {
        StringBuilder sb = new StringBuilder();
        for (String w : words(text)) {
            sb.append(sb.length() > 0 ? "," : "").append(squash(w));
        }
        return sb.toString();
    }

    /** True when this app must stay on the phone's own screen: a word of the list is part of its package name or its label. */
    static boolean stays(String pkg, String label, String text) {
        return staysBy(pkg, label, words(text));
    }

    /** The same for many apps: the list is read once ({@link #words}). */
    static boolean staysBy(String pkg, String label, List<String> words) {
        String ps = squash(pkg == null ? "" : pkg);
        String ls = squash(label == null ? "" : label);
        for (String w : words) {
            String s = squash(w); // letters and digits only: "Draft Kings", "draftkings" and "com.draftkings.app" are the same name
            if (ps.contains(s) || ls.contains(s)) {
                return true;
            }
        }
        return false;
    }

    /** Only letters and digits, lower case: "Draft Kings" and "draftkings" are the same name. */
    private static String squash(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = Character.toLowerCase(s.charAt(i));
            if ((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9')) {
                sb.append(ch);
            }
        }
        return sb.toString();
    }
}
