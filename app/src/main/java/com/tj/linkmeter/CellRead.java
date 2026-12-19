package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/CellReadTest.java). Phone, round 55 (Tj: "review the entire apps for speed and battery
 * efficiency improvements"): where the status's cell signal line comes from.
 *
 * The status ({@link Status#json}, asked every 5 s while the tablet's Home tab is open, and over Bluetooth while the hotspot is off) used
 * to ask the system's own dump ("dumpsys telephony.registry" through Shizuku: a new shell process, a dump of the whole registry and a
 * grep, the most expensive thing a status can do) whenever Android gave no signal reading, at most every 15 s. Android gives no reading
 * in airplane mode (also LinkMeter's own deep sleep), without service and without a SIM; and in all of those the dump only says the same
 * again, because Android's answer and the dump are the same record (the phone's telephony registry). So the deep sleep, the one state
 * meant to save the most, ran a shell at nearly every look of the tablet over Bluetooth, and every one of those answers waited for it.
 *
 * Now the dump is asked only when it can tell something Android did not: LinkMeter may not ask Android (no phone permission, or Android
 * refused the question) or Android gave no answer at all. Never in airplane mode: the radio is off, there is nothing to read.
 */
final class CellRead {
    private CellRead() {}

    /** The highest signal level Android uses (SignalStrength / CellSignalStrength: 0 none or unknown, 4 great). */
    static final int TOP_LEVEL = 4;

    /**
     * Whether the status may ask the system's dump for the signal.
     *
     * @param permitted LinkMeter holds the phone permission and Android did not refuse the question
     * @param androidAnswered Android gave a signal record (with or without a reading in it)
     * @param airplane airplane mode is on
     */
    static boolean askDump(boolean permitted, boolean androidAnswered, boolean airplane) {
        if (airplane) {
            return false; // the radio is off: nothing to read, and a phone that is meant to rest must not start a shell at every look
        }
        return !permitted || !androidAnswered;
    }

    /**
     * The level to report when Android answered but no single cell carried a power reading (airplane mode, no service, a weak cell that
     * only says its level): Android's own overall level, so the tablet says "None" (0) as it did when the dump said it. -1 (not known:
     * the tablet shows "--") when Android did not answer, or answered with a number outside 0..4 (never shown as a level it is not).
     */
    static int levelWithoutCell(boolean androidAnswered, int androidLevel) {
        if (!androidAnswered || androidLevel < 0 || androidLevel > TOP_LEVEL) {
            return -1;
        }
        return androidLevel;
    }
}
