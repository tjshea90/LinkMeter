package com.tj.linkmeter;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Round 40 (M3 of docs/REVIEW_v0.2.279.md, Mica A1): where an app really came up after the tablet's Home or Recents opened it on the
 * display shown on the tablet. "am start --display N" can print success while Android brought the app's old task up on the phone's own
 * screen instead (an app that was already open there), or the app closed at once. The phone reads the resumed activities per display
 * (READ_OWNER, one shell call) and this pure class says what it saw. Pure Java, tested by tools/test/DisplayTopTest.java.
 *
 * It only says "elsewhere" or "not there" on clear evidence; when the phone's output has a shape it does not know, it says UNKNOWN and
 * the switch is taken as done, exactly as before round 40, so a new Android version can never make every switch fail.
 */
final class DisplayTop {
    private DisplayTop() {
    }

    /**
     * Round 74 (Tj: "linkmeter thinks a different app is open on screen than the app which is actually open"): the dump's own last line,
     * "  ResumedActivity: ..." with exactly two spaces, is printed after ALL displays and names the app in use on the whole phone. Android 17
     * prints the display made last first and the phone's own screen last, so the app that had just opened on the tablet's display was read as
     * "on the phone's own screen", and every switch ended after a second with "it was already open there". The lines that belong to a display
     * stand deeper ("    topResumedActivity=", in Android 11 and before "    mResumedActivity: "), and Android 10 adds one of its own with a
     * single space. Read on an Android 17 phone (simulated) and in the A15's own report of 2026-12-12; tools/test/DisplayTopTest.java has both.
     */
    private static final Pattern WHOLE_PHONE = Pattern.compile("^ {2}(?:topR|mR|R)esumedActivity");

    static final int HERE = 1;
    static final int ELSEWHERE = 2;
    static final int NOT_THERE = 3;
    static final int UNKNOWN = 0;
    /**
     * Round 41 (Mica B1.3): this display shows another app resumed that is NOT the one shown before the switch: the app opened a screen of
     * another package as it started (a sign-in or browser tab, a permission question, a splash of another package). The switch did
     * happen; the round 40 rule called this NOT_THERE and the tablet kept the old app while the new one was showing.
     */
    static final int HANDED_OFF = 4;

    /**
     * One shell call: the display headings, every resumed-activity line of the activity manager's dump, and (round 74) the first screen of
     * every task: whose task it is ({@link #owner}).
     */
    static final String READ_OWNER = "dumpsys activity activities 2>/dev/null | grep -E 'Display #[0-9]+|ResumedActivity|Hist +#0:' | cut -c1-300 | head -200";

    private static final Pattern DISPLAY = Pattern.compile("Display #(\\d+)");
    /** "ActivityRecord{1a2b u0 com.example.app/.Main t12}": the package before the slash. */
    private static final Pattern RECORD = Pattern.compile("ActivityRecord\\{[^ }]+ u\\d+ ([A-Za-z0-9_.]+)/");

    /** The same with its task's number: "... t12}". */
    private static final Pattern TASK = Pattern.compile("ActivityRecord\\{[^ }]+ u\\d+ ([A-Za-z0-9_.]+)/[^ }]* t(\\d+)");

    /**
     * Round 74: the app a person would say is open on that display, as Android's own list of recent apps names it: the app whose task is in
     * front, also when another app's screen (a sign-in page in the browser) stands on top of it. "" when nothing is, or it cannot be told.
     */
    static String owner(String out, int displayId) {
        if (out == null) {
            return "";
        }
        int display = -1;
        String top = "";
        String task = "";
        Map<String, String> first = new HashMap<>();
        for (String line : out.split("\n")) {
            Matcher d = DISPLAY.matcher(line);
            boolean resumedLine = line.contains("ResumedActivity");
            if (d.find() && !resumedLine) {
                display = Integer.parseInt(d.group(1).length() > 9 ? "-1" : d.group(1));
                continue;
            }
            Matcher r = TASK.matcher(line);
            if (display != displayId || !r.find()) {
                continue;
            }
            if (!resumedLine) {
                if (line.contains("#0:")) { // the screen its task began with
                    first.put(r.group(2), r.group(1));
                }
            } else if (top.isEmpty() && !WHOLE_PHONE.matcher(line).find()) {
                top = r.group(1);
                task = r.group(2);
            }
        }
        String o = first.get(task);
        return o == null ? top : o;
    }

    /**
     * Round 74: nothing is open on that display: its heading stands in {@link #READ_OWNER}'s output, and no app's screen under it. False also
     * when the output does not name the display (it could not be read).
     */
    static boolean empty(String out, int displayId) {
        boolean heading = false;
        int display = -1;
        for (String line : out == null ? new String[0] : out.split("\n")) {
            Matcher d = DISPLAY.matcher(line);
            if (d.find() && !line.contains("ResumedActivity")) {
                display = d.group(1).length() > 9 ? -1 : Integer.parseInt(d.group(1));
                heading |= display == displayId;
            } else if (display == displayId && line.contains("#0:") && RECORD.matcher(line).find()) {
                return false;
            }
        }
        return heading;
    }

    /** The packages resumed on each display, read from {@link #READ_OWNER}'s output. */
    static Map<Integer, Set<String>> resumed(String out) {
        Map<Integer, Set<String>> m = new HashMap<>();
        if (out == null) {
            return m;
        }
        int display = -1;
        for (String line : out.split("\n")) {
            Matcher d = DISPLAY.matcher(line);
            if (d.find() && !line.contains("ResumedActivity")) {
                try {
                    display = Integer.parseInt(d.group(1));
                } catch (NumberFormatException e) {
                    display = -1;
                }
                continue;
            }
            if (display < 0 || !line.contains("ResumedActivity")) {
                continue;
            }
            if (WHOLE_PHONE.matcher(line).find()) {
                continue;
            }
            Matcher r = RECORD.matcher(line);
            if (r.find()) {
                Set<String> s = m.get(display);
                if (s == null) {
                    s = new HashSet<>();
                    m.put(display, s);
                }
                s.add(r.group(1));
            }
        }
        return m;
    }

    /**
     * Where pkg is: HERE when it is resumed on that display; ELSEWHERE when it is resumed on another display and not on this one (the
     * phone's own screen, most likely); NOT_THERE when this display shows another app resumed and pkg is nowhere; UNKNOWN otherwise.
     */
    static int where(String out, String pkg, int displayId) {
        return where(out, pkg, displayId, null);
    }

    /**
     * As above, knowing which app was shown on that display before the switch (null: not known). When the display shows neither pkg nor
     * that app, but something else, the answer is HANDED_OFF instead of NOT_THERE (round 41). With before known, NOT_THERE means the
     * display still (or again) shows the app from before: pkg has not come up yet, or it closed at once.
     */
    static int where(String out, String pkg, int displayId, String before) {
        Map<Integer, Set<String>> m = resumed(out);
        Set<String> here = m.get(displayId);
        if (here != null && here.contains(pkg)) {
            return HERE;
        }
        for (Map.Entry<Integer, Set<String>> e : m.entrySet()) {
            if (e.getKey() != displayId && e.getValue().contains(pkg)) {
                return ELSEWHERE;
            }
        }
        if (here != null && !here.isEmpty()) {
            if (before != null && !before.isEmpty() && !here.contains(before)) {
                return HANDED_OFF;
            }
            if (pkg.equals(owner(out, displayId))) {
                return HANDED_OFF; // round 74: it opened a screen of the very app shown before (a sign-in tab of the browser), in its own task
            }
            return NOT_THERE;
        }
        return UNKNOWN;
    }

    /** The resumed packages per display in a few words for the Probe ("0: a.b; 7: c.d"), or "none" (round 41, Mica B1.1). */
    static String brief(String out) {
        Map<Integer, Set<String>> m = resumed(out);
        if (m.isEmpty()) {
            return "none";
        }
        StringBuilder b = new StringBuilder();
        for (Map.Entry<Integer, Set<String>> e : new java.util.TreeMap<>(m).entrySet()) {
            b.append(b.length() > 0 ? "; " : "").append(e.getKey()).append(": ").append(String.join(",", new java.util.TreeSet<>(e.getValue())));
        }
        return b.toString();
    }

    // ---- round 41: when to look again and when to answer (Mica B1, Gemini B1/S1). Pure, tested in tools/test/DisplayTopTest.java.

    /** The answers of {@link #decide}. */
    static final int AGAIN = -1;
    static final int CONFIRMED = 10;
    /** Not seen, but nothing says it failed (an output this phone does not give, or nothing resumed yet after the wait): taken as done. */
    static final int ASSUMED = 11;
    static final int FAIL_ELSEWHERE = 12;
    static final int FAIL_NOT_THERE = 13;

    /** Nothing resumed on the display yet (still starting): looked at this long, then taken as done, as in round 40. */
    static final long UNKNOWN_LIMIT_MS = 2000;
    /** The app from before is still (or again) the one shown: a cold start on a phone in Battery Saver may take this long (round 74: was 4 s). */
    static final long NOT_THERE_LIMIT_MS = 6000;
    /** The app is resumed on another display: Android moves an existing task within a moment; a slow phone gets 3 s (round 74: was 1 s). */
    static final long ELSEWHERE_LIMIT_MS = 3000;

    /** The wait before look number i (0 = the first, right after am start returned). The first look comes after 100 ms (round 40 waited 250 ms). */
    static long delayBefore(int i) {
        final long[] d = {100, 150, 200, 250, 300, 400, 500, 600, 700};
        return d[Math.min(i, d.length - 1)];
    }

    /**
     * What to do after one look. where is {@link #where(String, String, int, String)}'s answer, known whether the output had any resumed
     * line at all, elapsedMs the time since am start returned.
     */
    static int decide(int where, boolean known, long elapsedMs) {
        if (!known) {
            return ASSUMED; // a dump shape this phone does not give: as before round 40 (the Probe shows the shape)
        }
        switch (where) {
            case HERE:
            case HANDED_OFF:
                return CONFIRMED;
            case ELSEWHERE:
                return elapsedMs >= ELSEWHERE_LIMIT_MS ? FAIL_ELSEWHERE : AGAIN;
            case NOT_THERE:
                return elapsedMs >= NOT_THERE_LIMIT_MS ? FAIL_NOT_THERE : AGAIN;
            default:
                return elapsedMs >= UNKNOWN_LIMIT_MS ? ASSUMED : AGAIN;
        }
    }

    /** The phone's display that shows pkg resumed, other than displayId; -1 when none. For the words to the user. */
    static int otherDisplay(String out, String pkg, int displayId) {
        for (Map.Entry<Integer, Set<String>> e : resumed(out).entrySet()) {
            if (e.getKey() != displayId && e.getValue().contains(pkg)) {
                return e.getKey();
            }
        }
        return -1;
    }
}
