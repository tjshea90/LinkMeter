package com.tj.linkmeter;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Phone only: the lock-screen PIN the user chose to keep on the phone, so a Wake (the button, a tap on the picture, "Run app")
 * unlocks the phone by itself. The user accepted this for the phone they use here (2026-12-09). Kept in the app's private
 * storage. After two wrong tries in a row it is NOT typed again until the PIN is saved again: Android locks the phone out for
 * a while after a few wrong PINs, and that would be worse than typing it by hand.
 */
final class PhonePin {
    private PhonePin() {}

    private static final int MAX_FAILS = 2;
    /**
     * Round 46: a new name for the count, so the tries counted before (most of them a dark screen or a slow lock screen, not a wrong
     * PIN: see UnlockTry) are forgotten once and a PIN that was switched off by them is typed again.
     */
    private static final String FAILS = "fails2";
    /** Pre-release R3 (round 46): tries typed on a lit lock screen that stayed locked, wrong or not sure (UnlockTry); at most this many in a row. */
    private static final String DOUBTS = "doubts";
    private static final int MAX_DOUBTS = 3;

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("phonepin", Context.MODE_PRIVATE);
    }

    static boolean valid(String pin) {
        return pin != null && pin.matches("[0-9]{4,16}");
    }

    /** The saved PIN, or "" when none is saved. */
    static String get(Context c) {
        return sp(c).getString("pin", "");
    }

    /** Saves a PIN (4 to 16 digits) or clears it (empty text). A new PIN gives the wrong-tries count a fresh start. */
    static void set(Context c, String pin) {
        sp(c).edit().putString("pin", pin == null ? "" : pin).putInt(FAILS, 0).putInt(DOUBTS, 0).commit(); // on the disk before "saved" is answered (round 75, F34)
    }

    /** True when the PIN may be typed now: one is saved and the last tries did not fail. */
    static boolean mayType(Context c) {
        SharedPreferences s = sp(c);
        return valid(s.getString("pin", "")) && s.getInt(FAILS, 0) < MAX_FAILS && s.getInt(DOUBTS, 0) < MAX_DOUBTS;
    }

    /** True when a wrong or unsure try is on either count (pre-release N1: cleared when the phone is found unlocked). */
    static boolean hasCounts(Context c) {
        SharedPreferences s = sp(c);
        return s.getInt(FAILS, 0) > 0 || s.getInt(DOUBTS, 0) > 0;
    }

    /** Writes down, on the disk at once (round 75, F34: a lost count could lead to one wrong try too many), what one try told (UnlockTry): unlocked clears both counts, a wrong PIN adds to both, a doubt to the second only. */
    static void typed(Context c, int verdict) {
        SharedPreferences s = sp(c);
        if (verdict == UnlockTry.UNLOCKED) {
            s.edit().putInt(FAILS, 0).putInt(DOUBTS, 0).commit();
        } else if (verdict == UnlockTry.WRONG) {
            s.edit().putInt(FAILS, s.getInt(FAILS, 0) + 1).putInt(DOUBTS, s.getInt(DOUBTS, 0) + 1).commit();
        } else if (verdict == UnlockTry.DOUBT) {
            s.edit().putInt(DOUBTS, s.getInt(DOUBTS, 0) + 1).commit();
        }
    }

    /** For the status the tablet shows: "none", "saved" or "saved, but it did not work (save it again)". */
    static String state(Context c) {
        SharedPreferences s = sp(c);
        if (!valid(s.getString("pin", ""))) {
            return "none";
        }
        return s.getInt(FAILS, 0) >= MAX_FAILS || s.getInt(DOUBTS, 0) >= MAX_DOUBTS ? "failed" : "saved";
    }
}
