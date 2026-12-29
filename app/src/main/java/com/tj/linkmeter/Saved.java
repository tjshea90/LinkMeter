package com.tj.linkmeter;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Remembers how the phone was before LinkMeter first changed something, so "Restore everything"
 * can put it back exactly. Cleared again once the restore has worked.
 *
 * Round 75 (F34): the remember... notes are written with commit(): the note is on the disk BEFORE the change it guards is made, also when the app
 * is killed right after. (A lost clear... only means one more restore, so those keep apply().) None of them is called on the screen's thread.
 */
final class Saved {
    private Saved() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("restore", Context.MODE_PRIVATE);
    }

    /**
     * Stores the allowed network types as they were before the first change. The caller decides what to store (TypesFlag.beforeWrite
     * keeps the first mask ever stored) and calls this only just before a REAL write.
     */
    static void rememberTypes(Context c, long mask) {
        sp(c).edit().putLong("nt", mask).commit();
    }

    static long types(Context c) {
        return sp(c).getLong("nt", -1);
    }

    static void clearTypes(Context c) {
        sp(c).edit().remove("nt").apply();
    }

    /**
     * LEFT BY A VERSION UP TO v0.2.102 (this version never sets it, so nothing here writes it any more): that version switched
     * the 5G leg (NR dual connectivity) off. Restore everything, the safety net and the clean-up at service start switch the leg
     * back on and forget this note (NrLeg.mayForget).
     */
    static boolean nrLegChanged(Context c) {
        return sp(c).getBoolean("nrleg", false);
    }

    static void clearNrLeg(Context c) {
        sp(c).edit().remove("nrleg").apply();
    }

    // ---- the other things the safety net must be able to undo, even after the app was killed or the phone restarted

    /**
     * LEFT BY A VERSION UP TO v0.2.102 (this version has no band locks and never sets it): a band lock is (or may be) on. Cleared
     * when "bands-clear" has been answered OK.
     */
    static boolean lockOn(Context c) {
        return sp(c).getBoolean("lock", false);
    }

    static void clearLock(Context c) {
        sp(c).edit().remove("lock").apply();
    }

    /**
     * A deliberate short radio-off (the radio restart, the airplane-mode blip behind "Hotspot off") started at this wall-clock time.
     * Written BEFORE the radio goes off and cleared once it is confirmed back on: if the app dies in between, the next start finds
     * it and switches the radio back on. 0 = none.
     */
    static void rememberBlip(Context c, long at) {
        sp(c).edit().putLong("blip", at).commit();
    }

    static long blip(Context c) {
        return sp(c).getLong("blip", 0);
    }

    static void clearBlip(Context c) {
        sp(c).edit().remove("blip").apply();
    }

    /** Airplane mode was turned on from the tablet and ends by itself at this wall-clock time (the tablet cannot end it: the link is down). 0 = none. */
    static void rememberAirplaneUntil(Context c, long at) {
        sp(c).edit().putLong("airUntil", at).commit();
    }

    static long airplaneUntil(Context c) {
        return sp(c).getLong("airUntil", 0);
    }

    static void clearAirplaneUntil(Context c) {
        sp(c).edit().remove("airUntil").apply();
    }

    /**
     * Round 54 (review R5): LinkMeter itself put the phone in airplane mode (its deep sleep). The TikLive wake job may end such an airplane
     * mode by itself (as the Home tab's "Hotspot on" does); an airplane mode the user chose is never ended without a press. Cleared when
     * airplane mode is seen off (Status, DeepSleep.wake).
     */
    static void setAirplaneByUs(Context c, boolean on) {
        if (on) {
            sp(c).edit().putBoolean("airByUs", true).commit();
        } else if (sp(c).contains("airByUs")) {
            sp(c).edit().remove("airByUs").apply();
        }
    }

    static boolean airplaneByUs(Context c) {
        return sp(c).getBoolean("airByUs", false);
    }

    /** How long after opening a phone screen (Phone info) the safety net keeps watching. */
    static final long MENU_WATCH_MS = 2L * 60 * 60 * 1000;

    /** A phone screen (Phone info, or one named screen) was opened at this wall-clock time: what is done inside it is not seen by LinkMeter. */
    static void rememberMenuAt(Context c, long at) {
        sp(c).edit().putLong("menuAt", at).apply();
    }

    static void clearMenu(Context c) {
        sp(c).edit().remove("menuAt").apply();
    }

    static boolean menuRecent(Context c) {
        long at = sp(c).getLong("menuAt", 0);
        long now = System.currentTimeMillis();
        return at > 0 && now >= at && now - at < MENU_WATCH_MS;
    }

    /** Is anything LinkMeter changed still in place that could stop mobile data? Then the safety net keeps watching. */
    static boolean pendingRadio(Context c) {
        return types(c) > 0 || nrLegChanged(c) || lockOn(c) || blip(c) > 0 || airplaneUntil(c) > 0 || menuRecent(c);
    }

    /** The hotspot band before the first change: 1 = 2.4 GHz, 2 = 5 GHz, 3 = either. */
    static void rememberHotspotBand(Context c, int band) {
        SharedPreferences p = sp(c);
        if (!p.contains("hb") && band > 0) {
            p.edit().putInt("hb", band).commit();
        }
    }

    static int hotspotBand(Context c) {
        return sp(c).getInt("hb", -1);
    }

    static void clearHotspotBand(Context c) {
        sp(c).edit().remove("hb").apply();
    }
}
