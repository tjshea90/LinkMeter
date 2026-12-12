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
 * (READ, one shell call) and this pure class says what it saw. Pure Java, tested by tools/test/DisplayTopTest.java.
 *
 * It only says "elsewhere" or "not there" on clear evidence; when the phone's output has a shape it does not know, it says UNKNOWN and
 * the switch is taken as done, exactly as before round 40, so a new Android version can never make every switch fail.
 */
final class DisplayTop {
    private DisplayTop() {
    }

    /** One shell call: the display headings and every resumed-activity line of the activity manager's dump. */
    static final String READ = "dumpsys activity activities 2>/dev/null | grep -E 'Display #[0-9]+|ResumedActivity' | cut -c1-300 | head -60";

    static final int HERE = 1;
    static final int ELSEWHERE = 2;
    static final int NOT_THERE = 3;
    static final int UNKNOWN = 0;

    private static final Pattern DISPLAY = Pattern.compile("Display #(\\d+)");
    /** "ActivityRecord{1a2b u0 com.example.app/.Main t12}": the package before the slash. */
    private static final Pattern RECORD = Pattern.compile("ActivityRecord\\{[^ }]+ u\\d+ ([A-Za-z0-9_.]+)/");

    /** The packages resumed on each display, read from {@link #READ}'s output. */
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
            // round 40 (pre-release R5): "topResumedActivity=" is a global line printed after the last display's section: it names the
            // focused display's top, not the display listed above it. Only per-display lines count.
            if (line.trim().startsWith("topResumedActivity")) {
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
            return NOT_THERE;
        }
        return UNKNOWN;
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
