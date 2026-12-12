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
        // round 41: the app from before is known
        String handed = "Display #0 (activities from top to bottom):\n"
                + "  ResumedActivity: ActivityRecord{1 u0 com.android.chrome/.Main t1}\n"
                + "Display #7 (activities from top to bottom):\n"
                + "  ResumedActivity: ActivityRecord{2 u0 com.google.android.gms/.SignInHub t9}\n";
        check(DisplayTop.where(handed, "com.example.bank", 7, "com.whatsapp") == DisplayTop.HANDED_OFF,
                "the display shows neither the new app nor the old one (a sign-in screen it opened): handed off");
        check(DisplayTop.where(handed, "com.example.bank", 7, "com.google.android.gms") == DisplayTop.NOT_THERE,
                "the display still shows the app from before: not there");
        check(DisplayTop.where(handed, "com.example.bank", 7, null) == DisplayTop.NOT_THERE, "before not known: not there, as in round 40");
        check(DisplayTop.where(handed, "com.example.bank", 7, "") == DisplayTop.NOT_THERE, "before empty: not there");
        check(DisplayTop.where(handed, "com.android.chrome", 7, "com.whatsapp") == DisplayTop.ELSEWHERE, "elsewhere still wins over handed off");
        check(DisplayTop.where(android14, "com.whatsapp", 7, "com.spotify.music") == DisplayTop.HERE, "here still wins");
        check(DisplayTop.brief(android14).equals("0: com.android.chrome; 7: com.whatsapp"), "brief: one line per display, in order");
        check(DisplayTop.brief("").equals("none") && DisplayTop.brief(null).equals("none"), "brief of nothing: none");
        // when to look again and when to answer
        check(DisplayTop.decide(DisplayTop.UNKNOWN, false, 0) == DisplayTop.ASSUMED, "a shape this phone does not give: taken as done at once");
        check(DisplayTop.decide(DisplayTop.HERE, true, 0) == DisplayTop.CONFIRMED, "here: confirmed");
        check(DisplayTop.decide(DisplayTop.HANDED_OFF, true, 50) == DisplayTop.CONFIRMED, "handed off: confirmed");
        check(DisplayTop.decide(DisplayTop.ELSEWHERE, true, 300) == DisplayTop.AGAIN, "elsewhere early: look again (a task being moved)");
        check(DisplayTop.decide(DisplayTop.ELSEWHERE, true, 1000) == DisplayTop.FAIL_ELSEWHERE, "elsewhere after 1 s: fails");
        check(DisplayTop.decide(DisplayTop.NOT_THERE, true, 2500) == DisplayTop.AGAIN, "old app still shown at 2.5 s: a slow cold start, look again");
        check(DisplayTop.decide(DisplayTop.NOT_THERE, true, 4000) == DisplayTop.FAIL_NOT_THERE, "old app still shown at 4 s: fails");
        check(DisplayTop.decide(DisplayTop.UNKNOWN, true, 1500) == DisplayTop.AGAIN, "nothing resumed yet at 1.5 s: look again");
        check(DisplayTop.decide(DisplayTop.UNKNOWN, true, 2000) == DisplayTop.ASSUMED, "nothing resumed at 2 s: taken as done");
        long total = 0;
        int looks = 0;
        while (total < DisplayTop.NOT_THERE_LIMIT_MS) {
            total += DisplayTop.delayBefore(looks++);
        }
        check(DisplayTop.delayBefore(0) == 100 && looks <= 12, "the waits alone reach the 4 s limit in at most 12 looks (fewer with each dump's own time) (" + looks + ")");
        check(DisplayTop.delayBefore(99) == DisplayTop.delayBefore(8), "the wait stops growing");
        System.out.println("DisplayTopTest: " + checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
