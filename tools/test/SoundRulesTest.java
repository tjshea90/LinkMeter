package com.tj.linkmeter;

/** Tests SoundRules (silence is not sent, late sound is dropped). Not part of the app. */
public final class SoundRulesTest {
    private static int checks;
    private static int fails;

    private SoundRulesTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] a) {
        byte[] zero = new byte[4096];
        yes(SoundRules.isSilent(zero, zero.length), "all zero is silent");
        byte[] low = new byte[4096];
        low[100] = 2; // sample value 2: still silence (dither)
        yes(SoundRules.isSilent(low, low.length), "a sample of 2 is still silent");
        low[100] = 3;
        yes(!SoundRules.isSilent(low, low.length), "a sample of 3 is sound");
        byte[] neg = new byte[4096];
        neg[11] = (byte) 0xff; // sample 0xff00 = -256
        yes(!SoundRules.isSilent(neg, neg.length), "a negative sample is sound");
        yes(SoundRules.isSilent(neg, 8), "only the bytes asked about are looked at");

        yes(SoundRules.send(0) && SoundRules.send(12), "sound and the first 12 silent blocks are sent");
        yes(!SoundRules.send(13), "after that silence is not sent");
        // battery audit 2026-12-21 (LM-P3): the encoder is asked for its output while sound goes in and for a tail after it, then not
        yes(SoundRules.drain(0) && SoundRules.drain(SoundRules.SILENT_BLOCKS_SENT), "output is collected while sound goes in");
        yes(SoundRules.drain(SoundRules.SILENT_BLOCKS_SENT + SoundRules.DRAIN_TAIL_BLOCKS), "and through the tail after the last block sent");
        yes(!SoundRules.drain(SoundRules.SILENT_BLOCKS_SENT + SoundRules.DRAIN_TAIL_BLOCKS + 1), "then not in a long silence");
        yes(SoundRules.DRAIN_TAIL_BLOCKS * 1024 * 1000 / 48000 >= 400, "the tail is at least 0.4 s, far more than an AAC encoder holds back");

        yes(SoundRules.queuedMs(48000, 0, 48000) == 1000, "48000 frames at 48 kHz are a second");
        yes(SoundRules.queuedMs(48000, 48000, 48000) == 0, "all played is nothing queued");
        yes(SoundRules.queuedMs(100, 200, 48000) == 0, "never negative");
        yes(!SoundRules.drop(48000 * 250 / 1000, 0, 48000, 250), "exactly the limit is kept");
        yes(SoundRules.drop(48000 * 251 / 1000, 0, 48000, 250), "past the limit is dropped");
        // the track's head position is an int that wraps: the caller masks it to 32 bits, so a long never goes backwards
        yes(SoundRules.queuedMs(5_000_000_000L, 4_999_952_000L, 48000) == 1000, "large counts still work");

        System.out.println("SoundRules: " + checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
