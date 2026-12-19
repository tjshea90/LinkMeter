package com.tj.linkmeter;

/**
 * Tests {@link CellRead} (round 55: the status's signal line no longer starts a "dumpsys telephony.registry" shell when Android already
 * answered, nor in airplane mode). Not part of the app.
 */
public final class CellReadTest {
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

    /**
     * The rule before round 55, as Status.cell had it: the dump was asked whenever no reading was taken ("got" false), that is, unless
     * Android answered AND either a cell had a power reading or Android's level was above 0. Airplane mode did not matter.
     */
    static boolean oldAsk(boolean permitted, boolean answered, boolean cellWithPower, int level) {
        boolean got = permitted && answered && (cellWithPower || level > 0);
        return !got;
    }

    /** The new decision exactly as Status.cell makes it: the dump only when Android gave no answer (a reading is an answer, so is "none"). */
    static boolean newAsk(boolean permitted, boolean answered, boolean airplane) {
        boolean androidAnswered = permitted && answered;
        return !androidAnswered && CellRead.askDump(permitted, false, airplane);
    }

    public static void main(String[] a) {
        // ---- askDump, every combination
        for (int m = 0; m < 8; m++) {
            boolean permitted = (m & 1) != 0;
            boolean answered = (m & 2) != 0;
            boolean airplane = (m & 4) != 0;
            boolean want = !airplane && (!permitted || !answered);
            yes(CellRead.askDump(permitted, answered, airplane) == want,
                    "askDump permitted=" + permitted + " answered=" + answered + " airplane=" + airplane);
        }
        yes(!CellRead.askDump(true, true, false), "a phone in service that answered never starts the shell");
        yes(CellRead.askDump(false, false, false), "no phone permission: the dump is the only source, as before");
        yes(CellRead.askDump(true, false, false), "Android gave no record at all: the dump may know more, as before");
        yes(!CellRead.askDump(false, false, true), "airplane mode: never, not even without the permission");
        yes(!CellRead.askDump(true, false, true), "airplane mode: never, also when Android gave nothing");

        // ---- levelWithoutCell
        yes(CellRead.levelWithoutCell(false, 0) == -1, "no answer: not known");
        yes(CellRead.levelWithoutCell(false, 3) == -1, "no answer: not known, whatever the number");
        for (int lvl = 0; lvl <= 4; lvl++) {
            yes(CellRead.levelWithoutCell(true, lvl) == lvl, "Android's own level " + lvl + " is kept");
        }
        yes(CellRead.levelWithoutCell(true, 0) == 0, "airplane mode / no service: 0, the tablet's \"None\" (the dump said level=0 too)");
        for (int bad : new int[] {-1, -2, 5, 99, Integer.MAX_VALUE, Integer.MIN_VALUE}) {
            yes(CellRead.levelWithoutCell(true, bad) == -1, "a level outside 0..4 (" + bad + ") is never shown as a level");
        }

        // ---- nothing that used to be read without the shell now needs it (in service: a cell with power, or a level above 0)
        for (int lvl = 0; lvl <= 4; lvl++) {
            for (int m = 0; m < 2; m++) {
                boolean power = m == 1;
                if (!oldAsk(true, true, power, lvl)) {
                    yes(!newAsk(true, true, false), "in service (power " + power + ", level " + lvl + "): still no shell");
                }
            }
        }
        // ---- the cases the dump was made for are unchanged outside airplane mode
        yes(newAsk(false, false, false) == oldAsk(false, false, false, 0), "no permission: the dump as before");
        yes(newAsk(true, false, false) == oldAsk(true, false, false, 0), "no answer from Android: the dump as before");
        // ---- the cases that change: Android answered "no signal"
        yes(oldAsk(true, true, false, 0) && !newAsk(true, true, false), "no service: Android's \"none\" is the answer, no shell");
        yes(oldAsk(true, true, false, 0) && !newAsk(true, true, true), "airplane mode: no shell");

        // ---- a deep sleep (airplane mode, hotspot off): the tablet looks over Bluetooth at PollPace's pace (every 15 s for the first
        // minute, then every minute, stopping after five), and Status kept the dump for 15 s. Count the shells of one visit.
        // The next look is asked the pace's wait AFTER the previous answer came, and an answer that ran the shell took a moment (300 ms
        // here), so two looks are always a little more than 15 s apart: Status's "older than 15 s" (strictly) let the shell run each time.
        long[] waits = {15_000, 15_000, 15_000, 15_000, 60_000, 60_000, 60_000, 60_000};
        int oldShells = 0;
        int newShells = 0;
        int looks = 0;
        long oldAt = Long.MIN_VALUE / 2;
        long newAt = Long.MIN_VALUE / 2;
        long t = 0;
        for (int i = 0; i <= waits.length; i++) {
            looks++;
            // Android answers in airplane mode with an empty record: no cell with power, level 0
            boolean oldShell = oldAsk(true, true, false, 0) && t - oldAt > 15_000L;
            if (oldShell) {
                oldShells++;
                oldAt = t;
            }
            if (newAsk(true, true, true) && t - newAt > 15_000L) {
                newShells++;
                newAt = t;
            }
            if (i < waits.length) {
                t += (oldShell ? 300 : 0) + waits[i];
            }
        }
        yes(looks == 9, "one visit is nine looks (" + looks + ")");
        yes(oldShells == looks, "before: a shell at every look of a deep-sleep visit (" + oldShells + " of " + looks + ")");
        yes(newShells == 0, "now: none (" + newShells + ")");

        // ---- no service with the tablet's Home tab open over the hotspot: a look every 5 s for 10 minutes
        oldShells = 0;
        newShells = 0;
        oldAt = Long.MIN_VALUE / 2;
        newAt = Long.MIN_VALUE / 2;
        for (long u = 0; u < 10 * 60_000L; u += 5_000L) {
            if (oldAsk(true, true, false, 0) && u - oldAt > 15_000L) {
                oldShells++;
                oldAt = u;
            }
            if (newAsk(true, true, false) && u - newAt > 15_000L) {
                newShells++;
                newAt = u;
            }
        }
        yes(oldShells == 30, "before: no service = a shell every 20 s of looks (" + oldShells + " in 10 minutes)");
        yes(newShells == 0, "now: none (" + newShells + ")");

        System.out.println("CellReadTest: " + (checks - fails) + "/" + checks + " checks passed");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
