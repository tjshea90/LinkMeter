package com.tj.linkmeter;

/**
 * The phone's sound for an app on the tablet, the two decisions that are plain arithmetic (so they can be tested on a computer):
 * the phone sends nothing while it plays nothing, and the tablet drops sound that would play late instead of letting the delay grow.
 */
final class SoundRules {
    private SoundRules() {}

    /** Blocks of silence (1024 samples each, about 21 ms) that still go through, so a sound ends cleanly; after that nothing is sent. */
    static final int SILENT_BLOCKS_SENT = 12;

    /** True when every 16-bit little-endian sample in the first n bytes is (nearly) zero. */
    static boolean isSilent(byte[] pcm, int n) {
        for (int i = 0; i + 1 < n; i += 2) {
            int s = (short) ((pcm[i] & 0xff) | (pcm[i + 1] << 8));
            if (s > 2 || s < -2) {
                return false;
            }
        }
        return true;
    }

    /** True when this block should be sent: sound, or one of the first few blocks of silence after it. */
    static boolean send(int silentBlocksInARow) {
        return silentBlocksInARow <= SILENT_BLOCKS_SENT;
    }

    /** Milliseconds of sound written to the track but not played yet. */
    static long queuedMs(long framesWritten, long framesPlayed, int rate) {
        return Math.max(0, framesWritten - framesPlayed) * 1000 / rate;
    }

    /** True when the next block must not be written: more than maxMs is already waiting, so it would play late. */
    static boolean drop(long framesWritten, long framesPlayed, int rate, int maxMs) {
        return queuedMs(framesWritten, framesPlayed, rate) > maxMs;
    }
}
