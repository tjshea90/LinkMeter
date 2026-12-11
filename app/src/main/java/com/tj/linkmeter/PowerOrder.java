package com.tj.linkmeter;

/**
 * Phone side, no Android in here (tested in tools/test/PowerOrderTest.java). Keeps a Wake that a later Sleep of the same tablet overtook on
 * the way from undoing that Sleep.
 *
 * The trouble: Run app wakes the phone while the user picks an app, and a Cancel puts it back to sleep. Screen.power carries out one Wake or
 * Sleep at a time, in the order they ARRIVE; the two leave the tablet on separate connections, so a Sleep sent a moment after the Wake can
 * arrive first, and the Wake then runs last: the phone stays awake and unlocked after the Cancel (audit 4, D1).
 *
 * So Run app's Wake and Sleep carry where they come from ("o": a number the tablet app picks once per run) and which pick they belong to
 * ("g": AppStream's pick number, which only grows, and grows before every Sleep). A Wake whose pick number is lower than that of a Sleep from
 * the same tablet run that was already carried out is stale: the tablet decided to sleep after sending it. Anything without both words (the
 * Screen tab's buttons, Home, an older tablet app) is neither compared nor remembered, as before. An older phone app ignores the words.
 * Getting this wrong costs little: Run app's launch wakes and unlocks the phone by itself.
 */
final class PowerOrder {
    private String origin = "";
    private long sleptGen = -1;

    /** The "o" word, or "" when it is missing or not a short plain token (then nothing is compared). */
    static String origin(String s) {
        if (s == null || s.isEmpty() || s.length() > 16) {
            return "";
        }
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (!(ch >= '0' && ch <= '9') && !(ch >= 'a' && ch <= 'z')) {
                return "";
            }
        }
        return s;
    }

    /** The "g" word, or -1 when it is missing or not a plain number. */
    static long gen(String s) {
        if (s == null || s.isEmpty() || s.length() > 18) {
            return -1;
        }
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch < '0' || ch > '9') {
                return -1;
            }
        }
        return Long.parseLong(s);
    }

    /** A Sleep from this tablet run and pick is being carried out (called before it runs, so a Wake waiting behind it sees it). */
    synchronized void sleeping(String o, long g) {
        if (o.isEmpty() || g < 0) {
            return;
        }
        if (!o.equals(origin)) {
            origin = o; // a new tablet run (the tablet app restarted): its numbers start again, the old run's are forgotten
            sleptGen = g;
        } else if (g > sleptGen) {
            sleptGen = g;
        }
    }

    /** Whether this Wake was overtaken by a Sleep from the same tablet run that the tablet sent after it: then it is not carried out. */
    synchronized boolean overtaken(String o, long g) {
        return !o.isEmpty() && g >= 0 && o.equals(origin) && g < sleptGen;
    }

    /** The words Run app adds to its Wake and Sleep requests ("o" and "g"), for the tablet side. */
    static String words(String o, long g) {
        return "o=" + o + "&g=" + g;
    }
}
