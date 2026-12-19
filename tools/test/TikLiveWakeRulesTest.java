package com.tj.linkmeter;

/**
 * Tests {@link TikLiveWakeRules} and the TikLive half of {@link LauncherIdentity} (round 54, docs/TIKLIVE_WAKE.md: TikLive on the tablet
 * asks LinkMeter to bring its phone helper back). Not part of the app.
 */
public final class TikLiveWakeRulesTest {
    static int checks;
    static int fails;

    static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] a) {
        // the hotspot is switched on only when the phone was reached over Bluetooth AND says its hotspot is off
        yes(TikLiveWakeRules.needHotspotOn("bt", Boolean.FALSE), "Bluetooth + hotspot off: switch it on");
        yes(!TikLiveWakeRules.needHotspotOn("bt", Boolean.TRUE), "Bluetooth + hotspot on: leave it (the tablet just is not on it yet)");
        yes(!TikLiveWakeRules.needHotspotOn("bt", null), "Bluetooth + status silent: nothing switched");
        yes(!TikLiveWakeRules.needHotspotOn("wifi", Boolean.FALSE), "reached over the hotspot: never switched");
        yes(!TikLiveWakeRules.needHotspotOn("", Boolean.FALSE), "not reached: nothing switched");
        yes(!TikLiveWakeRules.needHotspotOn(null, Boolean.FALSE), "no route: nothing switched");

        // hotspotStep (review R5, R11): airplane mode is ended only when it is LinkMeter's own
        int L = TikLiveWakeRules.HOTSPOT_LEAVE, ON = TikLiveWakeRules.HOTSPOT_ON, U = TikLiveWakeRules.HOTSPOT_USER_AIRPLANE;
        yes(TikLiveWakeRules.hotspotStep("bt", Boolean.FALSE, false, Boolean.FALSE) == ON, "back from airplane mode, hotspot off: on");
        yes(TikLiveWakeRules.hotspotStep("bt", Boolean.FALSE, false, null) == ON, "old phone, no airplane: on");
        yes(TikLiveWakeRules.hotspotStep("bt", Boolean.FALSE, true, Boolean.TRUE) == ON, "LinkMeter's own airplane (deep sleep): on");
        yes(TikLiveWakeRules.hotspotStep("bt", Boolean.FALSE, true, Boolean.FALSE) == U, "the user's own airplane: left, said");
        yes(TikLiveWakeRules.hotspotStep("bt", Boolean.FALSE, true, null) == U, "old phone in airplane mode: treated as the user's");
        yes(TikLiveWakeRules.hotspotStep("bt", null, true, Boolean.TRUE) == ON, "status silent but LinkMeter's airplane: on (R11)");
        yes(TikLiveWakeRules.hotspotStep("bt", null, true, Boolean.FALSE) == U, "status silent, the user's airplane: left");
        yes(TikLiveWakeRules.hotspotStep("bt", null, false, Boolean.FALSE) == L, "status silent, no airplane: nothing");
        yes(TikLiveWakeRules.hotspotStep("bt", Boolean.TRUE, false, Boolean.FALSE) == L, "hotspot on: nothing");
        yes(TikLiveWakeRules.hotspotStep("wifi", Boolean.FALSE, true, Boolean.TRUE) == L, "over the hotspot: nothing");
        yes(TikLiveWakeRules.hotspotStep("", Boolean.FALSE, true, Boolean.TRUE) == L, "not reached: nothing");
        yes(TikLiveWakeRules.hotspotStep(null, Boolean.FALSE, false, Boolean.TRUE) == L, "no route: nothing");
        yes(TikLiveWakeRules.unknownAction("unknown action: tiklive_wake"), "an older phone app is recognised");
        yes(!TikLiveWakeRules.unknownAction("TikLive's helper was started on the phone.") && !TikLiveWakeRules.unknownAction(null), "a real answer is not");

        // TikLive's answers
        yes(TikLiveWakeRules.said("started").ok, "started is fine");
        yes(TikLiveWakeRules.said("running").ok, "running is fine");
        for (String bad : new String[]{"off", "not-phone", "not-allowed", "not-allowed:background", "none", "timeout", null, "", "garbage"}) {
            TikLiveWakeRules.Said s = TikLiveWakeRules.said(bad);
            yes(!s.ok && !s.text.isEmpty(), "not fine, with words: " + bad);
        }
        yes(TikLiveWakeRules.said("off").text.contains("switched off"), "off says switched off");
        yes(TikLiveWakeRules.said("not-allowed:background").text.contains("background"), "not allowed says background");
        yes(TikLiveWakeRules.said(TikLiveWakeRules.NO_ANSWER).text.contains("update TikLive"), "no answer says update TikLive");
        yes(!TikLiveWakeRules.said(TikLiveWakeRules.TIMEOUT).ok, "a timeout is not fine");
        yes(!TikLiveWakeRules.said(TikLiveWakeRules.TIMEOUT).text.contains("update"), "a timeout does not tell the user to update (R6)");

        // who may ask: com.tj.tiklive with TikLive's pinned certificate, nobody else
        String pin = TikLiveWakeRules.PINNED[0];
        LauncherIdentity.Certs good = p -> new String[]{pin.replace(":", "").toLowerCase()};
        LauncherIdentity.Certs other = p -> new String[]{"00".repeat(32)};
        String[] tik = {TikLiveWakeRules.PACKAGE};
        yes(LauncherIdentity.accepts(TikLiveWakeRules.PACKAGE, TikLiveWakeRules.PINNED, tik, good, false), "TikLive with its key");
        yes(!LauncherIdentity.accepts(TikLiveWakeRules.PACKAGE, TikLiveWakeRules.PINNED, tik, other, false), "TikLive's name with another key");
        yes(!LauncherIdentity.accepts(TikLiveWakeRules.PACKAGE, TikLiveWakeRules.PINNED, new String[]{"com.evil"}, good, false), "another package");
        yes(!LauncherIdentity.accepts(TikLiveWakeRules.PACKAGE, TikLiveWakeRules.PINNED, null, good, false), "unknown uid");
        yes(!LauncherIdentity.accepts(TikLiveWakeRules.PACKAGE, TikLiveWakeRules.PINNED, tik, p -> null, false), "certificates unreadable");
        yes(LauncherIdentity.accepts(TikLiveWakeRules.PACKAGE, TikLiveWakeRules.PINNED, tik, other, true), "debug build: the name alone");
        // the TikLive pin never opens the Launcher's door, and the Launcher's never opens TikLive's
        yes(!LauncherIdentity.accepts(tik, good, false), "TikLive cannot use the Launcher's door");
        LauncherIdentity.Certs launcherKey = p -> new String[]{LauncherIdentity.PINNED[0]};
        yes(!LauncherIdentity.accepts(TikLiveWakeRules.PACKAGE, TikLiveWakeRules.PINNED, new String[]{LauncherIdentity.PACKAGE}, launcherKey, false),
                "the Launcher cannot use TikLive's door");
        yes(LauncherIdentity.accepts(new String[]{LauncherIdentity.PACKAGE}, launcherKey, false), "the Launcher's own door still works");
        // the pin is a real SHA-256
        yes(LauncherIdentity.normalize(pin).length() == 64, "the pin is 64 hex digits");

        System.out.println("TikLiveWakeRulesTest: " + checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }
}
