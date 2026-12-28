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
        // Round 74: word for word what a (simulated) Android 17 phone prints right after the tablet switched to an app that opened fine: the
        // tablet's display first, the phone's own screen last, then the line about the whole phone. It was read as "on the phone's own screen".
        String switched = "Display #4 (activities from top to bottom):\n"
                + "    topResumedActivity=ActivityRecord{186108371 u0 com.whatsapp/.HomeActivity t12}\n"
                + "Display #0 (activities from top to bottom):\n"
                + "      topResumedActivity=ActivityRecord{137832287 u0 com.google.android.apps.nexuslauncher/.NexusLauncherActivity t3}\n"
                + "  ResumedActivity: ActivityRecord{186108371 u0 com.whatsapp/.HomeActivity t12}\n";
        check(DisplayTop.where(switched, "com.whatsapp", 4) == DisplayTop.HERE, "Android 17, the app on the tablet's display: here (the false 'already open' error)");
        check(DisplayTop.where(switched, "com.whatsapp", 4, "com.android.chrome") == DisplayTop.HERE, "the same, with the app from before known");
        check(DisplayTop.brief(switched).equals("0: com.google.android.apps.nexuslauncher; 4: com.whatsapp"), "each display has its own app: " + DisplayTop.brief(switched));
        check(DisplayTop.otherDisplay(switched, "com.whatsapp", 4) == -1, "and it is on no other display");
        // the same phone while the new app is still starting: nothing resumed on the tablet's display, the last line names the phone's launcher
        String starting = "Display #4 (activities from top to bottom):\n"
                + "Display #0 (activities from top to bottom):\n"
                + "      topResumedActivity=ActivityRecord{137832287 u0 com.google.android.apps.nexuslauncher/.NexusLauncherActivity t3}\n"
                + "  ResumedActivity: ActivityRecord{137832287 u0 com.google.android.apps.nexuslauncher/.NexusLauncherActivity t3}\n";
        check(DisplayTop.where(starting, "com.whatsapp", 4, "com.android.chrome") == DisplayTop.UNKNOWN, "still starting: not known yet, no error");
        // the Galaxy A15's own words (its report of 2026-12-12, Android 17), nothing shown on the tablet
        String a15 = "Display #0 (activities from top to bottom):\n"
                + "    topResumedActivity=ActivityRecord{18478549 u0 com.google.android.googlequicksearchbox/com.google.android.apps.search.assistant.surfaces.voice.robin.main.MainActivity t187}\n"
                + "  ResumedActivity: ActivityRecord{18478549 u0 com.google.android.googlequicksearchbox/com.google.android.apps.search.assistant.surfaces.voice.robin.main.MainActivity t187}\n";
        check(DisplayTop.brief(a15).equals("0: com.google.android.googlequicksearchbox"), "the A15's report: " + DisplayTop.brief(a15));
        // Android 10 and 11: another name per stack, and Android 10's line per display with one space
        String android10 = "Display #7 (activities from top to bottom):\n"
                + "    mResumedActivity: ActivityRecord{9f9f u0 com.whatsapp/.HomeActivity t40}\n"
                + " ResumedActivity:ActivityRecord{9f9f u0 com.whatsapp/.HomeActivity t40}\n"
                + "Display #0 (activities from top to bottom):\n"
                + "    mResumedActivity: ActivityRecord{1a2b u0 com.android.chrome/.Main t31}\n"
                + " ResumedActivity:ActivityRecord{1a2b u0 com.android.chrome/.Main t31}\n"
                + "  ResumedActivity: ActivityRecord{9f9f u0 com.whatsapp/.HomeActivity t40}\n";
        check(DisplayTop.brief(android10).equals("0: com.android.chrome; 7: com.whatsapp"), "Android 10: " + DisplayTop.brief(android10));
        String two = "Display #0 (activities from top to bottom):\n"
                + "    topResumedActivity=ActivityRecord{1a2b u0 com.android.chrome/com.google.android.apps.chrome.Main t31}\n"
                + "Display #7 (activities from top to bottom):\n"
                + "    topResumedActivity=ActivityRecord{9f9f u0 com.whatsapp/.HomeActivity t40}\n"
                + "  ResumedActivity: ActivityRecord{1a2b u0 com.android.chrome/com.google.android.apps.chrome.Main t31}\n";
        check(DisplayTop.where(two, "com.whatsapp", 7) == DisplayTop.HERE, "app on its own display: here");
        check(DisplayTop.where(two, "com.android.chrome", 7) == DisplayTop.ELSEWHERE, "app came up on the phone's own screen: elsewhere (the last line is not display 7's)");
        check(DisplayTop.otherDisplay(two, "com.android.chrome", 7) == 0, "elsewhere is display 0");
        check(DisplayTop.where(two, "com.spotify.music", 7) == DisplayTop.NOT_THERE, "app not started, the old one still shows: not there");
        check(DisplayTop.where("", "com.whatsapp", 7) == DisplayTop.UNKNOWN, "no output: unknown (the switch counts as done)");
        check(DisplayTop.where("something else entirely\n", "com.whatsapp", 7) == DisplayTop.UNKNOWN, "unknown shape: unknown");
        check(DisplayTop.where(null, "com.whatsapp", 7) == DisplayTop.UNKNOWN, "null: unknown");
        String onlyLast = "Display #7 (activities from top to bottom):\nDisplay #0 (activities from top to bottom):\n"
                + "  ResumedActivity: ActivityRecord{1 u0 com.whatsapp/.HomeActivity t1}\n";
        check(DisplayTop.resumed(onlyLast).isEmpty(), "a phone that prints only the last line says nothing per display");
        String bothDisplays = "Display #0 (activities from top to bottom):\n"
                + "    topResumedActivity=ActivityRecord{1 u0 com.whatsapp/.HomeActivity t1}\n"
                + "Display #7 (activities from top to bottom):\n"
                + "    topResumedActivity=ActivityRecord{2 u0 com.whatsapp/.Chat t2}\n";
        check(DisplayTop.where(bothDisplays, "com.whatsapp", 7) == DisplayTop.HERE, "on both: here wins");
        String nullResumed = "Display #0 (activities from top to bottom):\n    mResumedActivity: null\nDisplay #7 (activities from top to bottom):\n";
        check(DisplayTop.where(nullResumed, "com.whatsapp", 7) == DisplayTop.UNKNOWN, "nothing resumed on the display yet: unknown");
        check(DisplayTop.resumed(two).get(7).size() == 1, "one app resumed on display 7");
        // round 41: the app from before is known
        String handed = "Display #7 (activities from top to bottom):\n"
                + "    topResumedActivity=ActivityRecord{2 u0 com.google.android.gms/.SignInHub t9}\n"
                + "Display #0 (activities from top to bottom):\n"
                + "    topResumedActivity=ActivityRecord{1 u0 com.android.chrome/.Main t1}\n"
                + "  ResumedActivity: ActivityRecord{2 u0 com.google.android.gms/.SignInHub t9}\n";
        check(DisplayTop.where(handed, "com.example.bank", 7, "com.whatsapp") == DisplayTop.HANDED_OFF,
                "the display shows neither the new app nor the old one (a sign-in screen it opened): handed off");
        check(DisplayTop.where(handed, "com.example.bank", 7, "com.google.android.gms") == DisplayTop.NOT_THERE,
                "the display still shows the app from before: not there");
        check(DisplayTop.where(handed, "com.example.bank", 7, null) == DisplayTop.NOT_THERE, "before not known: not there, as in round 40");
        check(DisplayTop.where(handed, "com.example.bank", 7, "") == DisplayTop.NOT_THERE, "before empty: not there");
        check(DisplayTop.where(handed, "com.android.chrome", 7, "com.whatsapp") == DisplayTop.ELSEWHERE, "elsewhere still wins over handed off");
        check(DisplayTop.where(two, "com.whatsapp", 7, "com.spotify.music") == DisplayTop.HERE, "here still wins");
        check(DisplayTop.brief("").equals("none") && DisplayTop.brief(null).equals("none"), "brief of nothing: none");
        // round 74: whose app is in front (/screen/top): the task's own app, also with another app's screen on top of it
        String tasks = "Display #4 (activities from top to bottom):\n"
                + "        * Hist  #1: ActivityRecord{2 u0 com.android.chrome/org.chromium.CustomTab t14}\n"
                + "        * Hist  #0: ActivityRecord{3 u0 com.example.bank/.Main t14}\n"
                + "        * Hist  #0: ActivityRecord{4 u0 com.whatsapp/.HomeActivity t12}\n"
                + "    topResumedActivity=ActivityRecord{2 u0 com.android.chrome/org.chromium.CustomTab t14}\n"
                + "Display #0 (activities from top to bottom):\n"
                + "        * Hist  #0: ActivityRecord{9 u0 com.google.android.apps.nexuslauncher/.NexusLauncherActivity t3}\n"
                + "      topResumedActivity=ActivityRecord{9 u0 com.google.android.apps.nexuslauncher/.NexusLauncherActivity t3}\n"
                + "  ResumedActivity: ActivityRecord{2 u0 com.android.chrome/org.chromium.CustomTab t14}\n";
        check(DisplayTop.owner(tasks, 4).equals("com.example.bank"), "a sign-in page of the browser inside the bank app: the bank app: " + DisplayTop.owner(tasks, 4));
        check(DisplayTop.owner(tasks, 0).equals("com.google.android.apps.nexuslauncher"), "the phone's own screen has its own");
        check(DisplayTop.owner(tasks, 7).isEmpty(), "a display that is not there: nothing");
        check(DisplayTop.owner(switched, 4).equals("com.whatsapp"), "no list of screens: the resumed app itself");
        check(DisplayTop.owner(starting, 4).isEmpty(), "nothing resumed yet: nothing");
        check(DisplayTop.owner(null, 4).isEmpty() && DisplayTop.owner("nonsense", 4).isEmpty(), "no output: nothing");
        String signIn = "Display #4 (activities from top to bottom):\n"
                + "    topResumedActivity=ActivityRecord{29019044 u0 com.android.chrome/.CustomTab t12}\n"
                + "    * Hist  #1: ActivityRecord{29019044 u0 com.android.chrome/.CustomTab t12}\n"
                + "    * Hist  #0: ActivityRecord{186108371 u0 com.example.bank/.Main t12}\n"
                + "    * Hist  #0: ActivityRecord{210633734 u0 com.android.chrome/.Main t11}\n"
                + "Display #0 (activities from top to bottom):\n";
        check(DisplayTop.where(signIn, "com.example.bank", 4, "com.android.chrome") == DisplayTop.HANDED_OFF,
                "from the browser to an app that opens a browser page at once: it is there, no error");
        check(DisplayTop.where(signIn.replace("com.example.bank/.Main t12", "com.example.bank/.Main t13"), "com.example.bank", 4, "com.android.chrome") == DisplayTop.NOT_THERE,
                "the browser still in front and the app only behind it: not there");
        // is nothing open there any more ("had closed on the phone" is said only then)
        check(!DisplayTop.empty(tasks, 4) && !DisplayTop.empty(tasks, 0), "screens listed under a display: not empty");
        check(DisplayTop.empty("Display #4 (activities from top to bottom):\n" + tasks.substring(tasks.indexOf("Display #0")), 4), "a display with nothing under it: empty");
        check(!DisplayTop.empty("", 4) && !DisplayTop.empty(null, 4) && !DisplayTop.empty(tasks, 7), "not read, or a display it does not name: cannot tell, so not empty");
        // when to look again and when to answer
        check(DisplayTop.decide(DisplayTop.UNKNOWN, false, 0) == DisplayTop.ASSUMED, "a shape this phone does not give: taken as done at once");
        check(DisplayTop.decide(DisplayTop.HERE, true, 0) == DisplayTop.CONFIRMED, "here: confirmed");
        check(DisplayTop.decide(DisplayTop.HANDED_OFF, true, 50) == DisplayTop.CONFIRMED, "handed off: confirmed");
        check(DisplayTop.decide(DisplayTop.ELSEWHERE, true, 300) == DisplayTop.AGAIN, "elsewhere early: look again (a task being moved)");
        check(DisplayTop.decide(DisplayTop.ELSEWHERE, true, 2900) == DisplayTop.AGAIN, "elsewhere at 2.9 s: a slow phone may still be moving it");
        check(DisplayTop.decide(DisplayTop.ELSEWHERE, true, 3000) == DisplayTop.FAIL_ELSEWHERE, "elsewhere after 3 s: a true failure, said");
        check(DisplayTop.decide(DisplayTop.NOT_THERE, true, 4500) == DisplayTop.AGAIN, "old app still shown at 4.5 s: a slow cold start, look again");
        check(DisplayTop.decide(DisplayTop.NOT_THERE, true, 6000) == DisplayTop.FAIL_NOT_THERE, "old app still shown at 6 s: a true failure, said");
        check(DisplayTop.decide(DisplayTop.UNKNOWN, true, 1500) == DisplayTop.AGAIN, "nothing resumed yet at 1.5 s: look again");
        check(DisplayTop.decide(DisplayTop.UNKNOWN, true, 2000) == DisplayTop.ASSUMED, "nothing resumed at 2 s: taken as done");
        long total = 0;
        int looks = 0;
        while (total < DisplayTop.NOT_THERE_LIMIT_MS) {
            total += DisplayTop.delayBefore(looks++);
        }
        check(DisplayTop.delayBefore(0) == 100 && looks <= 14, "the waits alone reach the 6 s limit in at most 14 looks (fewer with each dump's own time) (" + looks + ")");
        check(DisplayTop.delayBefore(99) == DisplayTop.delayBefore(8), "the wait stops growing");
        System.out.println("DisplayTopTest: " + checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
