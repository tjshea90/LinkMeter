package com.tj.linkmeter;

/** Tests ExitWords: the reason Android gives for an app process that ended, in words. Not part of the app. */
public final class ExitWordsTest {
    private static int checks;
    private static int fails;

    private ExitWordsTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            if (fails <= 12) {
                System.out.println("FAIL " + what);
            }
        }
    }

    public static void main(String[] a) {
        // the numbers are Android's: pin the ones that matter
        yes(ExitWords.MEMORY_LIMITER == 17, "REASON_MEMORY_LIMITER is 17");
        yes(ExitWords.OTHER == 13, "REASON_OTHER is 13");
        // Android 17 QPR2 and later: the reason itself
        yes(ExitWords.of(17, null).contains("memory limit"), "17 is the memory limit");
        yes(ExitWords.of(17, "").contains("Android 17"), "17 says Android 17");
        // Android 17.0 and 17.1: REASON_OTHER with the limiter named in the description
        yes(ExitWords.of(13, "MemoryLimiter:AnonSwap pid=123").contains("memory limit"), "13 with the limiter in the description is the memory limit");
        yes(ExitWords.of(13, "something else").equals("ended (reason 13)"), "13 without it stays unknown");
        yes(ExitWords.of(13, null).equals("ended (reason 13)"), "13 with no description stays unknown");
        yes(!ExitWords.of(3, "MemoryLimiter").contains("Android 17"), "a plain low-memory kill is not called the limiter");
        // every known reason has its own words, and none is empty
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int r = 0; r <= 17; r++) {
            String w = ExitWords.of(r, null);
            yes(w != null && !w.isEmpty(), "reason " + r + " has words");
            if (r != 0 && r != 13) {
                yes(!w.startsWith("ended (reason"), "reason " + r + " is known: " + w);
                yes(seen.add(w), "reason " + r + " has words of its own: " + w);
            }
        }
        yes(ExitWords.of(0, null).equals("ended (reason 0)"), "unknown stays unknown");
        yes(ExitWords.of(99, null).equals("ended (reason 99)"), "a future number is shown, not hidden");
        yes(ExitWords.of(-1, null).equals("ended (reason -1)"), "a nonsense number is shown too");
        // the words the app showed before are the same
        yes(ExitWords.of(4, null).equals("crashed (an error in the app)"), "crash words kept");
        yes(ExitWords.of(5, null).equals("crashed (native)"), "native crash words kept");
        yes(ExitWords.of(6, null).equals("did not answer (ANR)"), "ANR words kept");
        yes(ExitWords.of(3, null).equals("killed for memory"), "low memory words kept");
        yes(ExitWords.of(10, null).equals("stopped by the user"), "user words kept");
        yes(ExitWords.of(11, null).equals("force-stopped by the user"), "force-stop words kept");
        yes(ExitWords.of(9, null).equals("killed for using too much"), "excessive use words kept");
        yes(ExitWords.of(14, null).equals("frozen by Android"), "frozen words kept");
        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
