package com.tj.linkmeter;

/** When {@link SpeedUp} asks Android to compile this app. Pure rules, no Android here (test: SpeedRulesTest). */
final class SpeedRules {
    /** Android 9 to 11: an app may have itself compiled, and the profile in the APK has the format they read. (Android 16 and 17 compile from the APK while they install.) */
    static final int MIN_SDK = 28;
    static final int MAX_SDK = 30;
    static final int TRIES = 3;

    private SpeedRules() {}

    /** Android always keeps a small file for the machine code, a few percent of the app's own code when nothing is compiled; compiled it is about as big as that code, or bigger. */
    static boolean compiled(long machineCode, long appCode) {
        return appCode > 0 && machineCode > appCode / 4;
    }

    /**
     * Once per install: {@code installed} is Android's time of this install, {@code done} the install this app knows to be compiled, {@code tried} and
     * {@code tries} the install it was tried for and how often.
     */
    static boolean due(int sdk, boolean debuggable, long installed, long done, long tried, int tries) {
        if (sdk < MIN_SDK || sdk > MAX_SDK || debuggable || installed <= 0) {
            return false;
        }
        return done != installed && !(tried == installed && tries >= TRIES);
    }
}
