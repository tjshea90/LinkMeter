package com.tj.linkmeter;

/** Round 40: DisplayTop reads where an app came up after a switch. Run by tools/test.sh. */
public class DisplayTopTest {
    static int failed;
    static int checks;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] a) {
        String android14 = "Display #0 (activities from top to bottom):\n"
                + "    topResumedActivity=ActivityRecord{1a2b u0 com.android.chrome/com.google.android.apps.chrome.Main t31}\n"
                + "  ResumedActivity: ActivityRecord{1a2b u0 com.android.chrome/com.google.android.apps.chrome.Main t31}\n"
                + "Display #7 (activities from top to bottom):\n"
                + "  ResumedActivity: ActivityRecord{9f9f u0 com.whatsapp/.HomeActivity t40}\n";
        check(DisplayTop.where(android14, "com.whatsapp", 7) == DisplayTop.HERE, "app on its own display: here");
        check(DisplayTop.where(android14, "com.android.chrome", 7) == DisplayTop.ELSEWHERE, "app came up on the phone's own screen: elsewhere");
        check(DisplayTop.otherDisplay(android14, "com.android.chrome", 7) == 0, "elsewhere is display 0");
        check(DisplayTop.where(android14, "com.spotify.music", 7) == DisplayTop.NOT_THERE, "app not started, the old one still shows: not there");
        check(DisplayTop.where("", "com.whatsapp", 7) == DisplayTop.UNKNOWN, "no output: unknown (the switch counts as done)");
        check(DisplayTop.where("something else entirely\n", "com.whatsapp", 7) == DisplayTop.UNKNOWN, "unknown shape: unknown");
        check(DisplayTop.where(null, "com.whatsapp", 7) == DisplayTop.UNKNOWN, "null: unknown");
        String bothDisplays = "Display #0 (activities from top to bottom):\n"
                + "  ResumedActivity: ActivityRecord{1 u0 com.whatsapp/.HomeActivity t1}\n"
                + "Display #7 (activities from top to bottom):\n"
                + "  ResumedActivity: ActivityRecord{2 u0 com.whatsapp/.Chat t2}\n";
        check(DisplayTop.where(bothDisplays, "com.whatsapp", 7) == DisplayTop.HERE, "on both: here wins");
        String nullResumed = "Display #0 (activities from top to bottom):\n  mResumedActivity: null\nDisplay #7 (activities from top to bottom):\n";
        check(DisplayTop.where(nullResumed, "com.whatsapp", 7) == DisplayTop.UNKNOWN, "nothing resumed on the display yet: unknown");
        check(DisplayTop.resumed(android14).get(7).size() == 1, "one app resumed on display 7");
        String globalLast = "Display #0 (activities from top to bottom):\n"
                + "  ResumedActivity: ActivityRecord{1 u0 com.android.chrome/.Main t1}\n"
                + "Display #7 (activities from top to bottom):\n"
                + "  ResumedActivity: ActivityRecord{2 u0 com.whatsapp/.Home t2}\n"
                + "  topResumedActivity=ActivityRecord{1 u0 com.android.chrome/.Main t1}\n";
        check(DisplayTop.where(globalLast, "com.android.chrome", 7) == DisplayTop.ELSEWHERE, "global top line after display 7 is not display 7's (R5)");
        System.out.println("DisplayTopTest: " + checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
