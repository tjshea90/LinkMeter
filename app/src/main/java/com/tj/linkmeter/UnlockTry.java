package com.tj.linkmeter;

/**
 * Round 46 (Tj: Run app said "no first picture in 12 seconds" again and again after the phone had slept, and the Screen tab showed the
 * phone for a couple of seconds and then went dark). Phone side, pure: what one typing of the saved PIN tells about the PIN.
 *
 * <p>PhonePin stops typing the PIN for good after two failed tries, so a wrong PIN can never lock the phone out. But a try failed for
 * reasons that are not the PIN at all: the phone, deep asleep, took longer than half a second to wake, so the swipe and the digits went
 * to a dark screen; or the lock screen took longer than 1.8 s to go after a right PIN. Run app starts three times before "Tap here", so
 * two such tries came within seconds, the PIN was never typed again, and every later Run app met a locked phone: the app could not draw
 * on its display (no first picture) and a Wake showed only the lock screen, which the phone switches off again after a few seconds.
 *
 * <p>Now only a try that surely reached the PIN pad counts: the screen was on before the digits went in and still on after, and the lock
 * screen stayed for the whole wait. Anything else is "unsure" and changes nothing.
 */
final class UnlockTry {
    private UnlockTry() {}

    static final int UNLOCKED = 0;
    /** The digits went to a lit lock screen and it stayed locked: the PIN is most likely wrong (counted). */
    static final int WRONG = 1;
    /** Nothing is known about the PIN (the screen was dark, went dark, or the phone never woke): not counted. */
    static final int UNSURE = 2;

    /** How long the lock screen may take to go after the PIN (Samsung's unlock animation takes over a second). */
    static final long GONE_WAIT_MS = 4000;
    /** How long the phone may take to switch its screen on after the wake key, from deep sleep. */
    static final long WAKE_WAIT_MS = 3000;

    static int judge(boolean awakeBeforeTyping, boolean awakeAfter, boolean lockedAfter) {
        if (!lockedAfter) {
            return UNLOCKED;
        }
        return awakeBeforeTyping && awakeAfter ? WRONG : UNSURE;
    }
}
