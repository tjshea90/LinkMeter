package com.tj.linkmeter;

/**
 * Round 62, the Screenshot button (docs/SCREENSHOT.md): the decisions and texts, with no Android in here so tools/test.sh checks them.
 * Where a screenshot goes and what it is called on the phone, the lines between the phone app and its shell helper (ShellShot), and
 * what is said when an app does not allow screenshots.
 */
final class ShotRules {
    private ShotRules() {}

    /** The two folders phones keep their own screenshots in, as Android's media database writes them. */
    static final String DCIM = "DCIM/Screenshots/";
    static final String PICTURES = "Pictures/Screenshots/";

    /** Where the shell helper leaves a picture for the phone app (only the shell user can write and read there; see PhoneShot.copy). */
    static final String DIR = "/data/local/tmp/";
    static final String PREFIX = "linkmeter-shot-";

    /** The folder and the kind of file ("jpg" or "png") a screenshot is saved as. */
    static final class Place {
        final String folder;
        final String ext;

        Place(String folder, String ext) {
            this.folder = folder;
            this.ext = ext;
        }

        String mime() {
            return "png".equals(ext) ? "image/png" : "image/jpeg";
        }
    }

    /**
     * Where the phone itself would put a screenshot: the folder and the kind of its newest one. A phone that has none yet: the folder that is
     * there, else its maker's usual one (Samsung: DCIM and jpg; others: Pictures and png).
     */
    static Place place(String newestFolder, String newestMime, String maker, boolean dcimThere, boolean picturesThere) {
        boolean samsung = maker != null && maker.trim().equalsIgnoreCase("samsung");
        String folder;
        if (DCIM.equals(newestFolder) || PICTURES.equals(newestFolder)) {
            folder = newestFolder;
        } else {
            newestMime = null; // not one of the phone's own: says nothing about the kind either
            folder = dcimThere != picturesThere ? (dcimThere ? DCIM : PICTURES) : samsung ? DCIM : PICTURES;
        }
        boolean png = newestMime == null ? !samsung : newestMime.equalsIgnoreCase("image/png");
        return new Place(folder, png ? "png" : "jpg");
    }

    private static final int LABEL_MAX = 40;

    /** Samsung's own way: Screenshot_20261222_091530_Claude.jpg; without an app's name when none is known. stamp: yyyyMMdd_HHmmss. */
    static String fileName(String stamp, String app, String ext) {
        StringBuilder sb = new StringBuilder();
        String a = app == null ? "" : app;
        int n = 0;
        for (int i = 0; i < a.length() && n < LABEL_MAX; n++) {
            int cp = a.codePointAt(i);
            i += Character.charCount(cp);
            boolean bad = cp < 0x20 || (cp >= 0x7f && cp < 0xa0) || "\\/:*?\"<>|".indexOf(cp) >= 0 || (cp >= 0xd800 && cp < 0xe000);
            sb.appendCodePoint(bad ? '_' : cp);
        }
        String label = sb.toString().trim();
        while (label.endsWith(".") || label.endsWith(" ")) {
            label = label.substring(0, label.length() - 1);
        }
        return "Screenshot_" + stamp + (label.isEmpty() ? "" : "_" + label) + "." + ext;
    }

    // ------------------------------------------------------------ phone app <-> shell helper

    /** What the phone app writes to the helper: a picture of this display (0 = the phone's own screen), as this kind of file. */
    static String askLine(int id, int display, String ext) {
        return "s " + id + " " + display + " " + ext;
    }

    /** The helper's file for that request. */
    static String path(int id, String ext) {
        return DIR + PREFIX + id + "." + ext;
    }

    static final class Answer {
        int id;
        /** The picture is in the helper's file. */
        boolean ok;
        /** Nothing was written: the app on that display does not allow screenshots. */
        boolean blocked;
        int w;
        int h;
        long bytes;
        /** How much of the picture is plain black, in percent, and whether Android said that something on it does not allow screenshots. */
        int black;
        boolean secure;
        /** Which way took it ("window" or "mirror"). */
        String how = "";
        String why = "";
    }

    static String okLine(int id, int w, int h, long bytes, int black, boolean secure, String how) {
        return "SHOT " + id + " OK " + w + " " + h + " " + bytes + " " + black + " " + (secure ? 1 : 0) + " " + how;
    }

    static String blockedLine(int id) {
        return "SHOT " + id + " BLOCKED";
    }

    static String errLine(int id, String why) {
        String w = String.valueOf(why).replaceAll("[\\r\\n]+", " ").trim();
        return "SHOT " + id + " ERR " + (w.length() > 300 ? w.substring(0, 300) : w);
    }

    /** One of the three lines above; null for anything else (a damaged line is never half read). */
    static Answer parse(String line) {
        if (line == null || !line.startsWith("SHOT ")) {
            return null;
        }
        String[] p = line.split(" ", 4);
        if (p.length < 3) {
            return null;
        }
        try {
            Answer a = new Answer();
            a.id = Integer.parseInt(p[1]);
            if (p[2].equals("BLOCKED") && p.length == 3) {
                a.blocked = true;
                return a;
            }
            if (p[2].equals("ERR")) {
                a.why = p.length > 3 && !p[3].isEmpty() ? p[3] : "no reason given";
                return a;
            }
            if (!p[2].equals("OK") || p.length < 4) {
                return null;
            }
            String[] q = p[3].split(" ");
            if (q.length != 6) {
                return null;
            }
            a.w = Integer.parseInt(q[0]);
            a.h = Integer.parseInt(q[1]);
            a.bytes = Long.parseLong(q[2]);
            a.black = Integer.parseInt(q[3]);
            a.secure = q[4].equals("1");
            a.how = q[5];
            if (a.w <= 0 || a.h <= 0 || a.bytes <= 0) {
                return null;
            }
            a.ok = true;
            return a;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ------------------------------------------------------------ apps that do not allow screenshots

    /** The share of plain black from which a picture with a protected app on it is nothing but that app's black hole. */
    static final int BLOCKED_BLACK = 50;
    /** A picture taken a way that cannot tell about protected apps: from here it gets a word of doubt, and from the second it shows nothing. */
    static final int DOUBT_BLACK = 85;
    static final int EMPTY_BLACK = 96;

    /**
     * Android draws an app that does not allow screenshots (a bank, a private browser tab) as black. When that is most of the picture there is
     * nothing to save, as on the phone itself; a small protected piece (a keyboard, a pop-up) does not cost the rest of the picture.
     * knows: the way it was taken tells about protected apps ("secure"). The other ways only show the black.
     */
    static boolean blocked(boolean knows, boolean secure, int blackPercent) {
        return secure ? blackPercent >= BLOCKED_BLACK : !knows && blackPercent >= EMPTY_BLACK;
    }

    /** What is added to "saved" about the picture ("" = nothing). */
    static String note(boolean knows, boolean secure, int blackPercent) {
        if (secure) {
            return " The black part is an app that doesn't allow screenshots.";
        }
        return !knows && blackPercent >= DOUBT_BLACK ? " It is mostly black: the app may not allow screenshots." : "";
    }

    static final String BLOCKED_TEXT = "this app doesn't allow screenshots, so nothing was saved.";

    /** How much of these pixels (0xAARRGGBB) is plain black, in percent. */
    static int blackPercent(int[] px) {
        if (px == null || px.length == 0) {
            return 0;
        }
        int n = 0;
        for (int p : px) {
            if (((p >> 16) & 0xff) <= 2 && ((p >> 8) & 0xff) <= 2 && (p & 0xff) <= 2) {
                n++;
            }
        }
        return (int) (n * 100L / px.length);
    }

    // ------------------------------------------------------------ the tablet's words

    /** What the tablet shows after the phone's answer. An older phone app does not know the request at all. */
    static String tabletText(boolean ok, String text) {
        if (ok) {
            return text;
        }
        if (text != null && text.contains("unknown request")) {
            return "The phone's LinkMeter is older and can't take screenshots yet. Update it on the phone first.";
        }
        return "No screenshot: " + text;
    }
}
