package com.tj.linkmeter;

/**
 * No Android in here (tested in tools/test/TikLiveWakeRulesTest.java). Round 54, docs/TIKLIVE_WAKE.md: the user's TikLive app
 * (com.tj.tiklive, its own repo) asks LinkMeter on the tablet to bring TikLive's phone helper back when TikLive opens on the tablet
 * and cannot reach it. These are the decisions of that job, kept apart from the Android glue.
 */
final class TikLiveWakeRules {
    private TikLiveWakeRules() {}

    /** TikLive's package and its door on the phone (TikLive's WakeReceiver). */
    static final String PACKAGE = "com.tj.tiklive";
    static final String ACTION = "com.tj.tiklive.action.WAKE_HELPER";
    static final String RECEIVER = "com.tj.tiklive.WakeReceiver";

    /** TikLive's release certificate (SHA-256), from its repo's app/tiklive.keystore (keytool -list -v). */
    static final String[] PINNED = {
        "B6:C1:E8:4F:E9:19:9E:AD:27:F0:18:DD:11:FB:7A:2F:93:B2:79:EF:13:CC:54:D8:16:5D:34:CD:2E:0B:0B:02",
    };

    /** The result data TikLive's receiver sets when nobody answered (TikLive too old to have the receiver, or not installed). */
    static final String NO_ANSWER = "none";

    /** Set by the phone when TikLive's receiver did not answer within the wait (slow, not missing: round 54 review R6). */
    static final String TIMEOUT = "timeout";

    /** {@link Reach#BLUETOOTH}, spelled here so these rules need no other class. */
    static final String VIA_BT = "bt";

    /** What the job does about the phone's hotspot (see {@link #hotspotStep}). */
    static final int HOTSPOT_LEAVE = 0, HOTSPOT_ON = 1, HOTSPOT_USER_AIRPLANE = 2;

    /**
     * Should the job switch the phone's hotspot on after TikLive's helper is started? Only when the phone was reached over Bluetooth (so the
     * tablet is not on the hotspot) and the hotspot is off: the phone says so, or it does not say but is in airplane mode (no hotspot then).
     * A hotspot that is on (the tablet is just not on it yet) is left alone, and nothing is switched when the phone was reached over the
     * hotspot itself. Airplane mode is ended (the Home tab's "Hotspot on" does that first) ONLY when LinkMeter itself put the phone in
     * airplane mode (its deep sleep, the pocket return, the timed airplane): airplane mode the user chose himself is never ended without a
     * press, the job says so instead (round 54 review R5, R11).
     *
     * @param via             the route that carried the phone's status ("wifi", "bt", "" for none)
     * @param hotspot         the phone's status flag "hs" (null: the status did not say)
     * @param airplane        the phone's status flag "air"
     * @param airplaneByUs    the phone's status flag "airlm" (null: an older phone app that does not say: treated as the user's own)
     */
    static int hotspotStep(String via, Boolean hotspot, boolean airplane, Boolean airplaneByUs) {
        if (!VIA_BT.equals(via)) {
            return HOTSPOT_LEAVE;
        }
        boolean off = Boolean.FALSE.equals(hotspot) || (hotspot == null && airplane);
        if (!off) {
            return HOTSPOT_LEAVE;
        }
        if (airplane && !Boolean.TRUE.equals(airplaneByUs)) {
            return HOTSPOT_USER_AIRPLANE;
        }
        return HOTSPOT_ON;
    }

    /** The old two-flag form, kept for its tests: true when {@link #hotspotStep} would switch the hotspot on with airplane mode off. */
    static boolean needHotspotOn(String via, Boolean hotspot) {
        return hotspotStep(via, hotspot, false, Boolean.FALSE) == HOTSPOT_ON;
    }

    /** The phone's answer to "tiklive_wake" means it is too old to know the action: nothing else is asked of it. */
    static boolean unknownAction(String said) {
        return said != null && said.contains("unknown action");
    }

    /** TikLive's answer to the wake broadcast, as a sentence for the tablet, and whether it means the helper is (or will be) running. */
    static final class Said {
        final boolean ok;
        final String text;

        Said(boolean ok, String text) {
            this.ok = ok;
            this.text = text;
        }
    }

    static Said said(String result) {
        String r = result == null ? NO_ANSWER : result;
        if (r.equals("started")) {
            return new Said(true, "TikLive's helper was started on the phone.");
        }
        if (r.equals("running")) {
            return new Said(true, "TikLive's helper is running on the phone.");
        }
        if (r.equals("off")) {
            return new Said(false, "TikLive's helper is switched off on the phone. Turn it on in TikLive on the phone.");
        }
        if (r.equals("not-phone")) {
            return new Said(false, "TikLive on the phone is set up as the tablet. Set it up as the phone helper.");
        }
        if (r.startsWith("not-allowed")) {
            return new Said(false, "Android did not let TikLive start in the background. On the phone open TikLive and press "
                    + "\"Allow background\" (TikLive has left a note there).");
        }
        if (r.equals(TIMEOUT)) {
            return new Said(false, "TikLive on the phone did not answer in time (it may still be starting). Open TikLive on the tablet again in a moment.");
        }
        return new Said(false, "TikLive on the phone did not answer: update TikLive on the phone (an older TikLive cannot be woken this way).");
    }
}
