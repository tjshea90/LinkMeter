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

        // TikLive's answers
        yes(TikLiveWakeRules.said("started").ok, "started is fine");
        yes(TikLiveWakeRules.said("running").ok, "running is fine");
        for (String bad : new String[]{"off", "not-phone", "not-allowed", "not-allowed:background", "none", null, "", "garbage"}) {
            TikLiveWakeRules.Said s = TikLiveWakeRules.said(bad);
            yes(!s.ok && !s.text.isEmpty(), "not fine, with words: " + bad);
        }
        yes(TikLiveWakeRules.said("off").text.contains("switched off"), "off says switched off");
        yes(TikLiveWakeRules.said("not-allowed:background").text.contains("background"), "not allowed says background");
        yes(TikLiveWakeRules.said(TikLiveWakeRules.NO_ANSWER).text.contains("update TikLive"), "no answer says update TikLive");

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
