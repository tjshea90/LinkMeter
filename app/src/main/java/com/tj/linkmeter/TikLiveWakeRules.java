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

    /** {@link Reach#BLUETOOTH}, spelled here so these rules need no other class. */
    static final String VIA_BT = "bt";

    /**
     * Should the job switch the phone's hotspot on before it wakes TikLive? Only when the phone was reached over Bluetooth (so the
     * tablet is not on the hotspot) AND the phone's own status says the hotspot is off. A hotspot that is on (the tablet is just not
     * on it yet) is left alone, and nothing is switched when the phone was reached over the hotspot itself.
     *
     * @param via      the route that carried the phone's status ("wifi", "bt", "" for none)
     * @param hotspot  the phone's status flag "hs" (null: the status did not say)
     */
    static boolean needHotspotOn(String via, Boolean hotspot) {
        return VIA_BT.equals(via) && Boolean.FALSE.equals(hotspot);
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
        return new Said(false, "TikLive on the phone did not answer: update TikLive on the phone (an older TikLive cannot be woken this way).");
    }
}
