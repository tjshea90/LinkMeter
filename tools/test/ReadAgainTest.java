package com.tj.linkmeter;

/**
 * Tests {@link ReadAgain} (round 55: the install log is read from storage at most once a minute instead of at every status, and at once
 * after an install came back). Not part of the app.
 */
public final class ReadAgainTest {
    static int checks;
    static int fails;

    static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            if (fails <= 40) {
                System.out.println("FAIL " + what);
            }
        }
    }

    /** Updater's use, step by step: the copy and when it was read; forget() is what an install that came back does. */
    static final class Kept {
        long at = ReadAgain.NEVER;
        int reads;
        String file = "";
        String shown = "";

        String look(long now) {
            if (ReadAgain.due(now, at, ReadAgain.INSTALL_LOG_MS)) {
                shown = file;
                at = now;
                reads++;
            }
            return shown;
        }

        void forget() {
            at = ReadAgain.NEVER;
        }
    }

    public static void main(String[] a) {
        long m = ReadAgain.INSTALL_LOG_MS;
        yes(ReadAgain.due(0, ReadAgain.NEVER, m), "never read: read now");
        yes(ReadAgain.due(Long.MAX_VALUE, ReadAgain.NEVER, m), "never read: read now, whatever the clock");
        yes(!ReadAgain.due(1000, 1000, m), "just read: kept");
        yes(!ReadAgain.due(1000 + m - 1, 1000, m), "a moment before the minute: kept");
        yes(ReadAgain.due(1000 + m, 1000, m), "a minute old: read again");
        yes(ReadAgain.due(1000 + 10 * m, 1000, m), "older: read again");
        yes(ReadAgain.due(999, 1000, m), "a copy from the future: read again (when in doubt, read)");
        yes(ReadAgain.due(5, 5, 0), "a pace of 0: always read");
        yes(m == 60_000L, "the install log's pace is a minute");

        // an hour of the tablet's Home tab: a status every 5 s (720 of them)
        Kept k = new Kept();
        k.file = "Success";
        long t0 = 123_456_789L;
        for (long t = t0; t < t0 + 3_600_000L; t += 5_000L) {
            yes("Success".equals(k.look(t)), "the log is shown at every status");
        }
        yes(k.reads == 60, "an hour of statuses reads the log 60 times, not 720 (" + k.reads + ")");

        // an update from the tablet that FAILED: the app keeps running, the install's command comes back, the next status must show it
        Kept f = new Kept();
        f.file = "";
        long t = 1_000_000L;
        yes(f.look(t).isEmpty(), "no install yet: nothing to say");
        f.forget(); // the install thread, before the command: the log is about to be written
        f.file = "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]";
        f.forget(); // the command came back
        yes(f.look(t + 5_000L).startsWith("Failure"), "a failed update is shown at the very next status, not a minute later");
        yes(f.look(t + 10_000L).startsWith("Failure"), "and kept");
        // without the forget the old copy would have been shown for up to a minute: the forget is what makes it at once
        Kept g = new Kept();
        g.look(t);
        g.file = "Failure";
        yes(g.look(t + 5_000L).isEmpty(), "(control) without a forget the copy is a minute old at most");
        yes(g.look(t + m).equals("Failure"), "(control) and read again after the minute: never wrong for longer");

        System.out.println("ReadAgainTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
