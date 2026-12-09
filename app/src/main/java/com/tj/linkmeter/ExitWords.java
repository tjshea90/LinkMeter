package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/ExitWordsTest.java). Android's own record of why an app process ended
 * (ApplicationExitInfo), in the plain words the status shows ({@link CrashNote}). The numbers are the constants of
 * ApplicationExitInfo, written out because this app is built against an older SDK than the phone runs:
 *  - REASON_MEMORY_LIMITER (17) exists since Android 17 QPR2 (API 37.2). On Android 17.0 and 17.1 the same kill is reported as
 *    REASON_OTHER (13) with "MemoryLimiter:AnonSwap" in the description; both are the same event: Android 17 ends an app whose
 *    memory use is far beyond what other apps of the phone's size use.
 */
final class ExitWords {
    private ExitWords() {}

    static final int OTHER = 13;
    static final int MEMORY_LIMITER = 17;

    /** The words for one exit. description may be null. Never empty. */
    static String of(int reason, String description) {
        String d = description == null ? "" : description;
        if (reason == MEMORY_LIMITER || (reason == OTHER && d.contains("MemoryLimiter"))) {
            return "stopped by Android 17's memory limit (it used more memory than Android allows an app on this phone)";
        }
        switch (reason) {
            case 1:
                return "exited by itself";
            case 2:
                return "killed by a signal";
            case 3:
                return "killed for memory";
            case 4:
                return "crashed (an error in the app)";
            case 5:
                return "crashed (native)";
            case 6:
                return "did not answer (ANR)";
            case 7:
                return "failed to start";
            case 8:
                return "ended by a permission change";
            case 9:
                return "killed for using too much";
            case 10:
                return "stopped by the user";
            case 11:
                return "force-stopped by the user";
            case 12:
                return "ended because something it needs died";
            case 14:
                return "frozen by Android";
            case 15:
                return "stopped because the app's package was changed (disabled, cleared or moved)";
            case 16:
                return "stopped because the app was updated";
            default:
                return "ended (reason " + reason + ")";
        }
    }
}
