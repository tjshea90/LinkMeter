package com.tj.linkmeter;

import static com.tj.linkmeter.PreviewTest.findText;
import static com.tj.linkmeter.PreviewTest.press;
import static com.tj.linkmeter.PreviewTest.settle;
import static com.tj.linkmeter.PreviewTest.shot;
import static com.tj.linkmeter.PreviewTest.tablet;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import com.tj.linkmeter.PreviewTest.Pretend;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/**
 * Fast Wi-Fi's card on the tablet's Home tab (docs/FAST_WIFI.md), against the REAL Home tab and a pretend phone: each state the card
 * can be in, what its button sends, and that "Hotspot" switches Fast Wi-Fi off. The VPN service itself cannot run here (Robolectric
 * has no VPN): its state is set as the service would set it. Pictures go to tools/uipreview/out/fast-*.png.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 29, qualifiers = "w565dp-h916dp-port-170dpi", shadows = FastPreviewTest.ShadowVpn.class)
public class FastPreviewTest {
    /**
     * Robolectric has no VPN: Android's answer to VpnService.prepare is pretended. allowed: LinkMeter may set up its VPN without a
     * question (prepare gives null); not allowed: Android would ask the user (prepare gives its question).
     */
    @org.robolectric.annotation.Implements(android.net.VpnService.class)
    public static class ShadowVpn extends org.robolectric.shadows.ShadowService {
        static volatile boolean allowed;
        /** How often LinkMeter asked Android (every real prepare() call takes the VPN slot from another VPN app, so a paused LinkMeter must not ask). */
        static volatile int prepares;

        @org.robolectric.annotation.Implementation
        public static android.content.Intent prepare(android.content.Context c) {
            prepares++;
            return allowed ? null : new android.content.Intent("pretend.vpn.question");
        }
    }

    @After
    public void tearDown() {
        FastVpn.state = FastVpn.State.OFF;
        FastVpn.detail = "";
        Cfg.setFastWanted(RuntimeEnvironment.getApplication(), false);
        Cfg.setFastLink(RuntimeEnvironment.getApplication(), FastRules.LINK_HOTSPOT);
        Cfg.setFastLog(RuntimeEnvironment.getApplication(), "");
        ShadowVpn.allowed = false;
        ShadowVpn.prepares = 0;
        FastVpn.startedAt = 0;
        openGate();
    }

    // ------------------------------------------------------------------------------------------------ the gate (paused while locked / in the custom launcher)

    /** The tablet as it is in an unlocked Quickstep session: screen on, no lock screen, and the launcher says nothing (or "quickstep"). */
    static void openGate() {
        android.app.Application app = RuntimeEnvironment.getApplication();
        org.robolectric.Shadows.shadowOf((android.os.PowerManager) app.getSystemService(android.content.Context.POWER_SERVICE)).turnScreenOn(true);
        org.robolectric.Shadows.shadowOf((android.app.KeyguardManager) app.getSystemService(android.content.Context.KEYGUARD_SERVICE)).setKeyguardLocked(false);
        android.provider.Settings.Global.putString(app.getContentResolver(), FastRules.WORLD_KEY, null);
    }

    static void lockScreen() {
        org.robolectric.Shadows.shadowOf((android.app.KeyguardManager) RuntimeEnvironment.getApplication()
                .getSystemService(android.content.Context.KEYGUARD_SERVICE)).setKeyguardLocked(true);
    }

    static void screenOff() {
        org.robolectric.Shadows.shadowOf((android.os.PowerManager) RuntimeEnvironment.getApplication()
                .getSystemService(android.content.Context.POWER_SERVICE)).turnScreenOn(false);
    }

    static void launcherSays(String word) {
        android.provider.Settings.Global.putString(RuntimeEnvironment.getApplication().getContentResolver(), FastRules.WORLD_KEY, word);
    }

    /** Waits until the state is {@code want}, at most 8 s. */
    private static void awaitIs(FastVpn.State want) throws InterruptedException {
        long end = System.currentTimeMillis() + 8000;
        while (FastVpn.state != want && System.currentTimeMillis() < end) {
            Thread.sleep(20);
        }
    }

    /** Lets the service thread's clock run (Robolectric's clock is a pretend one). */
    private static void passTime(FastVpn svc, int seconds) throws Exception {
        java.lang.reflect.Field worker = FastVpn.class.getDeclaredField("worker");
        worker.setAccessible(true);
        android.os.Looper looper = ((android.os.HandlerThread) worker.get(svc)).getLooper();
        org.robolectric.Shadows.shadowOf(looper).idleFor(java.time.Duration.ofSeconds(seconds));
    }

    /** Runs what is due NOW on the service thread without moving its pretend clock (a test that moves it by minutes lets the 30-second look heal what the test means to prove an EVENT does). */
    private static void idleNow(FastVpn svc) throws Exception {
        java.lang.reflect.Field worker = FastVpn.class.getDeclaredField("worker");
        worker.setAccessible(true);
        android.os.Looper looper = ((android.os.HandlerThread) worker.get(svc)).getLooper();
        org.robolectric.Shadows.shadowOf(looper).idle();
    }

    /** The pretend phone's status with Fast Wi-Fi's part (null: an older phone app without it). */
    static Pretend phone(boolean hotspot, String fast) {
        Pretend p = new Pretend();
        String s = Pretend.status(hotspot, true);
        if (fast != null) {
            s = s.replace("\"bt\":\"on\"", "\"bt\":\"on\",\"fast\":" + fast);
        }
        p.status = s;
        p.install();
        return p;
    }

    static final String READY = "{\"v\":1,\"port\":8767,\"allowed\":true,\"on\":true,\"conns\":0}";

    static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }

    /** Some visible text on the screen contains these words. */
    static boolean shows(View v, String words) {
        if (v instanceof TextView && v.isShown() && ((TextView) v).getText().toString().contains(words)) {
            return true;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                if (shows(g.getChildAt(i), words)) {
                    return true;
                }
            }
        }
        return false;
    }

    static View root(MainActivity a) {
        return a.getWindow().getDecorView();
    }

    @Test
    public void offShowsTheNormalHotspot() throws Exception {
        phone(true, READY);
        MainActivity a = tablet();
        settle();
        check(shows(root(a), "uses the phone's hotspot as usual"), "Hotspot chosen: the card says the normal hotspot is used");
        check(!shows(root(a), "Update LinkMeter on the phone"), "a phone that can relay is not told to update");
        shot(a, "fast-off");
    }

    @Test
    public void onSaysSo() throws Exception {
        phone(true, READY);
        Cfg.setFastWanted(RuntimeEnvironment.getApplication(), true);
        FastVpn.state = FastVpn.State.ON;
        MainActivity a = tablet();
        settle();
        check(shows(root(a), "Fast Wi-Fi is on"), "on: the card says so");
        shot(a, "fast-on");
    }

    @Test
    public void hotspotOffOffersTheHotspot() throws Exception {
        Pretend p = phone(false, READY);
        Cfg.setFastWanted(RuntimeEnvironment.getApplication(), true);
        FastVpn.state = FastVpn.State.WAITING;
        FastVpn.detail = "The phone does not answer.";
        MainActivity a = tablet();
        settle();
        check(shows(root(a), "the hotspot is off"), "hotspot off: the card says so");
        shot(a, "fast-hotspot-off");
        press(a, "Turn the hotspot on");
        settle();
        check(p.asked("/act?name=hotspot_on"), "its button sends Home's own Hotspot on");
    }

    /** While Home's switch is on its way (its follow-up runs), the card's own "Turn the hotspot on" waits instead of being swallowed. */
    @Test
    public void hotspotButtonWaitsWhileASwitchIsOnItsWay() throws Exception {
        Pretend p = phone(false, READY);
        Cfg.setFastWanted(RuntimeEnvironment.getApplication(), true);
        FastVpn.state = FastVpn.State.WAITING;
        FastVpn.detail = "The phone does not answer.";
        p.actReply = "{\"ok\":true,\"later\":true,\"out\":\"Sent. The phone will do it in a moment.\"}"; // so that a follow-up runs
        MainActivity a = tablet();
        settle();
        check(PreviewTest.findButton(root(a), "Turn the hotspot on").isEnabled(), "idle: the card's button can be pressed");
        press(a, "Turn the hotspot on");
        settle();
        check(p.asked("/act?name=hotspot_on"), "the press went out");
        check(!PreviewTest.findButton(root(a), "Turn the hotspot on").isEnabled(), "while the follow-up runs the card's button waits");
        check(shows(root(a), "A switch is on its way"), "and says why");
    }

    @Test
    public void needsAndroidsOk() throws Exception {
        phone(true, READY);
        Cfg.setFastWanted(RuntimeEnvironment.getApplication(), true);
        FastVpn.state = FastVpn.State.PERMISSION;
        MainActivity a = tablet();
        settle();
        check(shows(root(a), "Android asks once"), "the VPN question is explained");
        check(PreviewTest.findButton(root(a), "Give the OK") != null, "with its button");
        shot(a, "fast-permission");
    }

    @Test
    public void olderPhoneApp() throws Exception {
        phone(true, null);
        Cfg.setFastWanted(RuntimeEnvironment.getApplication(), true);
        FastVpn.state = FastVpn.State.WAITING;
        FastVpn.detail = "LinkMeter on the phone does not offer Fast Wi-Fi yet.";
        MainActivity a = tablet();
        settle();
        check(shows(root(a), "Update LinkMeter on the phone"), "an older phone app: update it");
        shot(a, "fast-old-phone");
    }

    @Test
    public void switchedOffOnThePhone() throws Exception {
        Pretend p = phone(true, "{\"v\":1,\"port\":8767,\"allowed\":false,\"on\":false}"); // the pretend phone answers this action "Done."
        Cfg.setFastWanted(RuntimeEnvironment.getApplication(), true);
        FastVpn.state = FastVpn.State.WAITING;
        MainActivity a = tablet();
        settle();
        check(shows(root(a), "switched off on the phone"), "the phone's switch is off: said");
        shot(a, "fast-not-allowed");
        press(a, "Allow it on the phone");
        settle();
        check(p.asked("/act?name=fast_allow"), "its button asks the phone to allow it");
        check(shows(root(a), "Done."), "the phone's answer is shown");
    }

    @Test
    public void hotspotChoiceSwitchesFastWifiOff() throws Exception {
        phone(true, READY);
        Cfg.setFastWanted(RuntimeEnvironment.getApplication(), true);
        FastVpn.state = FastVpn.State.WAITING;
        MainActivity a = tablet();
        settle();
        press(a, "Hotspot");
        settle();
        check(!Cfg.fastWanted(RuntimeEnvironment.getApplication()), "Hotspot switches Fast Wi-Fi off (it stays off after a restart)");
        check(shows(root(a), "uses the phone's hotspot as usual"), "and the card says so at once");
        check(Cfg.fastLog(RuntimeEnvironment.getApplication()).contains("Switched off by you (Home)"), "the history says the user did it");
    }

    // ------------------------------------------------------------------------------------------------ stays on until the user switches it off

    @Test
    public void androidTookTheVpnAwayTheChoiceStays() throws Exception {
        phone(true, READY);
        Cfg.setFastWanted(RuntimeEnvironment.getApplication(), true);
        FastVpn.state = FastVpn.State.PERMISSION;
        FastVpn.detail = FastRules.revokedWords(false);
        MainActivity a = tablet();
        settle();
        check(shows(root(a), "Android turned Fast Wi-Fi's VPN off"), "the card says what Android did");
        check(shows(root(a), "Your choice is kept"), "and that the choice is kept");
        check(PreviewTest.findButton(root(a), "Give the OK") != null, "with the button that brings it back");
        check(!shows(root(a), "uses the phone's hotspot as usual"), "it does not pretend Hotspot was chosen");
        check(Cfg.fastWanted(RuntimeEnvironment.getApplication()), "the choice is still on");
        shot(a, "fast-revoked");
    }

    /** Waits (the service answers on its own thread) until the state is no longer {@code from}, at most 8 s. */
    private static void awaitState(FastVpn.State from) throws InterruptedException {
        long end = System.currentTimeMillis() + 8000;
        while (FastVpn.state == from && System.currentTimeMillis() < end) {
            Thread.sleep(20);
        }
    }

    /** The REAL service: Android calls onRevoke and no longer lets LinkMeter set up its VPN: the choice stays and the card asks for the OK. */
    @Test
    public void onRevokeAskedForTheOkKeepsTheChoice() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        ShadowVpn.allowed = false;
        Cfg.setFastWanted(app, true);
        FastVpn svc = org.robolectric.Robolectric.buildService(FastVpn.class).create().get();
        svc.onRevoke();
        awaitState(FastVpn.State.OFF);
        boolean wanted = Cfg.fastWanted(app);
        FastVpn.State st = FastVpn.state;
        String detail = FastVpn.detail;
        String log = Cfg.fastLog(app);
        svc.onDestroy();
        check(wanted, "after Android took the VPN away the choice is still on (it used to be cleared)");
        check(st == FastVpn.State.PERMISSION, "Android's OK is gone: the card asks for it, not 'off': " + st);
        check(detail.contains("Your choice is kept"), "and says why: " + detail);
        check(log.contains("needs your OK"), "the history says what Android did: " + log);
    }

    /** The REAL service: Android took the VPN away but still allows it: LinkMeter puts it back by itself, the choice stays. */
    @Test
    public void onRevokeAllowedPutsItBack() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        ShadowVpn.allowed = true;
        Cfg.setFastWanted(app, true);
        FastVpn svc = org.robolectric.Robolectric.buildService(FastVpn.class).create().get();
        svc.onRevoke();
        awaitState(FastVpn.State.OFF);
        boolean wanted = Cfg.fastWanted(app);
        FastVpn.State st = FastVpn.state;
        String detail = FastVpn.detail;
        String log = Cfg.fastLog(app);
        svc.onDestroy();
        check(wanted, "the choice is still on");
        check(st == FastVpn.State.WAITING, "the service is putting it back (waiting), not off and not asking: " + st);
        check(detail.contains("putting it back"), "and says so: " + detail);
        check(log.contains("putting it back"), "the history says what Android did: " + log);
    }

    /** ... and it really looks again a moment later (what it finds then is another matter: here, no Wi-Fi to put the VPN on). */
    @Test
    public void onRevokeAllowedLooksAgainByItself() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        ShadowVpn.allowed = true;
        Cfg.setFastWanted(app, true);
        FastVpn svc = org.robolectric.Robolectric.buildService(FastVpn.class).create().get();
        svc.onStartCommand(new android.content.Intent(app, FastVpn.class).setAction(FastVpn.START), 0, 1); // it runs: wanted
        awaitState(FastVpn.State.OFF);
        svc.onRevoke();
        long end = System.currentTimeMillis() + 5000;
        while (!FastVpn.detail.contains("putting it back") && System.currentTimeMillis() < end) {
            Thread.sleep(20);
        }
        check(FastVpn.detail.contains("putting it back"), "after the revoke it says it is putting the VPN back: " + FastVpn.detail);
        // Robolectric's clock is a pretend one: let the service thread's 2 seconds pass
        java.lang.reflect.Field worker = FastVpn.class.getDeclaredField("worker");
        worker.setAccessible(true);
        android.os.Looper looper = ((android.os.HandlerThread) worker.get(svc)).getLooper();
        org.robolectric.Shadows.shadowOf(looper).idleFor(java.time.Duration.ofSeconds(3));
        end = System.currentTimeMillis() + 5000;
        while (FastVpn.detail.contains("putting it back") && System.currentTimeMillis() < end) {
            Thread.sleep(20);
        }
        String detail = FastVpn.detail;
        svc.onDestroy();
        check(!detail.contains("putting it back"), "it looked again by itself (the words changed): " + detail);
    }

    /** Another VPN app that keeps taking the VPN away is not fought for ever: the fourth revoke in ten minutes asks the user. */
    @Test
    public void fourthRevokeAsks() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        ShadowVpn.allowed = true;
        Cfg.setFastWanted(app, true);
        FastVpn svc = org.robolectric.Robolectric.buildService(FastVpn.class).create().get();
        for (int i = 0; i < FastRules.REVOKE_TRIES + 1; i++) {
            svc.onRevoke();
        }
        long end = System.currentTimeMillis() + 8000;
        while (FastVpn.state != FastVpn.State.PERMISSION && System.currentTimeMillis() < end) {
            Thread.sleep(20);
        }
        boolean wanted = Cfg.fastWanted(app);
        FastVpn.State st = FastVpn.state;
        String detail = FastVpn.detail;
        svc.onDestroy();
        check(wanted, "the choice is still on");
        check(st == FastVpn.State.PERMISSION, "after the fourth revoke the card asks: " + st);
        check(detail.contains("Another VPN app keeps taking"), "and names the other VPN app: " + detail);
    }

    /** The notification's "Turn off" is the user's own switch: it clears the choice, stops the service and says who did it. */
    @Test
    public void notificationTurnOffSwitchesItOff() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        Cfg.setFastWanted(app, true);
        FastVpn svc = org.robolectric.Robolectric.buildService(FastVpn.class).create().get();
        svc.onStartCommand(new android.content.Intent(app, FastVpn.class).setAction(FastVpn.STOP).putExtra("by", "the notification"), 0, 1);
        boolean wanted = Cfg.fastWanted(app);
        String log = Cfg.fastLog(app);
        svc.onDestroy();
        check(!wanted, "'Turn off' in the notification switches the choice off");
        check(log.contains("Switched off by you (the notification)"), "and the history says who: " + log);
    }

    /** "No" to Android's VPN question is the user's answer: it stays off. */
    @Test
    public void answeringNoKeepsItOff() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        phone(true, READY);
        MainActivity a = tablet();
        settle();
        ShadowVpn.allowed = false;
        Cfg.setFastWanted(app, true);
        a.onActivityResult(11, android.app.Activity.RESULT_CANCELED, null); // REQ_VPN
        check(!Cfg.fastWanted(app), "No to Android's question: Fast Wi-Fi stays off");
        check(Cfg.fastLog(app).contains("You answered No"), "and the history says so: " + Cfg.fastLog(app));
    }

    /** A "cancelled" that belongs to an older question while Android allows the VPN anyway does not switch it off: it goes on. */
    @Test
    public void cancelledButAllowedGoesOn() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        phone(true, READY);
        MainActivity a = tablet();
        settle();
        ShadowVpn.allowed = true;
        Cfg.setFastWanted(app, true);
        a.onActivityResult(11, android.app.Activity.RESULT_CANCELED, null); // REQ_VPN
        check(Cfg.fastWanted(app), "Android allows it: the choice stays on");
        android.content.Intent started = org.robolectric.Shadows.shadowOf(app).peekNextStartedService();
        check(started != null && FastVpn.START.equals(started.getAction()), "and the service is started");
    }

    /** The service is gone but the choice is on (the app was stopped) and Android allows the VPN: opening the app starts it again. */
    @Test
    public void wantedButGoneComesBack() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        phone(true, READY);
        ShadowVpn.allowed = true;
        Cfg.setFastWanted(app, true);
        FastVpn.state = FastVpn.State.OFF;
        MainActivity a = tablet();
        settle();
        android.content.Intent started = org.robolectric.Shadows.shadowOf(app).peekNextStartedService();
        check(started != null && FastVpn.START.equals(started.getAction()), "the service was started again, not 'starting' for ever");
        check(Cfg.fastWanted(app), "the choice is still on");
        check(Cfg.fastLog(app).contains("started again"), "the history says so: " + Cfg.fastLog(app));
    }

    /** The same, but Android's OK is gone: the card asks for it instead of saying 'starting' for ever. */
    @Test
    public void wantedButGoneAsksForTheOk() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        phone(true, READY);
        ShadowVpn.allowed = false;
        Cfg.setFastWanted(app, true);
        FastVpn.state = FastVpn.State.OFF;
        MainActivity a = tablet();
        settle();
        check(shows(root(a), "Give the OK"), "the card asks for Android's OK");
        check(!shows(root(a), "Fast Wi-Fi is starting"), "and does not say 'starting' for ever");
        check(Cfg.fastWanted(app), "the choice is still on");
    }

    @Test
    public void settingsSaysWhatChangedItLately() throws Exception {
        phone(true, READY);
        Cfg.setFastLog(RuntimeEnvironment.getApplication(), "15 Nov 14:32 Android took the VPN away (another VPN app, or Android's VPN settings): putting it back.");
        MainActivity a = tablet();
        a.openTab(Tab.SETTINGS);
        settle();
        check(findText(root(a), "What changed it lately") != null, "Settings has the history");
        check(shows(root(a), "15 Nov 14:32 Android took the VPN away"), "with its lines");
        PreviewTest.shot(a, "fast-settings-history");
    }

    // ------------------------------------------------------------------------------------------------ stage 2: the phone's own network

    static final String DIRECT_OFF = "{\"v\":1,\"port\":8767,\"allowed\":true,\"on\":true,\"direct\":false,\"dup\":false,"
            + "\"ssid\":\"DIRECT-LM-LinkMeter\",\"pass\":\"abcdefgh2345mnpq\"}";
    static final String DIRECT_UP = DIRECT_OFF.replace("\"direct\":false,\"dup\":false", "\"direct\":true,\"dup\":true");

    @Test
    public void directLinkSwitchesThePhone() throws Exception {
        Pretend p = phone(true, DIRECT_OFF);
        Cfg.setFastLink(RuntimeEnvironment.getApplication(), FastRules.LINK_DIRECT);
        MainActivity a = tablet();
        settle();
        check(Cfg.fastSsid(RuntimeEnvironment.getApplication()).equals("DIRECT-LM-LinkMeter"), "the tablet keeps the network's name");
        check(Cfg.fastPass(RuntimeEnvironment.getApplication()).equals("abcdefgh2345mnpq"), "and its password");
        press(a, "Fast Wi-Fi");
        settle();
        check(Cfg.fastWanted(RuntimeEnvironment.getApplication()), "Fast Wi-Fi is wanted");
        check(p.asked("/act?name=fast_direct_on"), "the phone is asked to switch its hotspot off and its own network on");
        shot(a, "fast-direct-switching");
    }

    @Test
    public void directNetworkUpTabletJoining() throws Exception {
        phone(false, DIRECT_UP);
        Cfg.setFastLink(RuntimeEnvironment.getApplication(), FastRules.LINK_DIRECT);
        Cfg.setFastWanted(RuntimeEnvironment.getApplication(), true);
        FastVpn.state = FastVpn.State.WAITING;
        MainActivity a = tablet();
        settle();
        check(shows(root(a), "The phone's own Wi-Fi network (DIRECT-LM-LinkMeter) is on"), "the card names the network");
        check(PreviewTest.findButton(root(a), "Wi-Fi settings") != null, "with Wi-Fi settings at hand");
        check(!shows(root(a), "Fast Wi-Fi runs over the phone's hotspot, and the hotspot is off"), "no hotspot complaint over this link");
        shot(a, "fast-direct-joining");
    }

    @Test
    public void hotspotChoiceEndsTheOwnNetwork() throws Exception {
        Pretend p = phone(false, DIRECT_UP);
        Cfg.setFastLink(RuntimeEnvironment.getApplication(), FastRules.LINK_DIRECT);
        Cfg.setFastWanted(RuntimeEnvironment.getApplication(), true);
        FastVpn.state = FastVpn.State.ON;
        MainActivity a = tablet();
        settle();
        press(a, "Hotspot");
        settle();
        check(!Cfg.fastWanted(RuntimeEnvironment.getApplication()), "Fast Wi-Fi is off");
        check(p.asked("/act?name=fast_direct_off"), "the phone is asked to switch its own network off and the hotspot on");
    }

    @Test
    public void joiningBannerOverBluetooth() throws Exception {
        Pretend p = phone(false, DIRECT_UP);
        p.via = "bt";
        PreviewTest.linkProved();
        Cfg.setFastLink(RuntimeEnvironment.getApplication(), FastRules.LINK_DIRECT);
        Cfg.setFastWanted(RuntimeEnvironment.getApplication(), true);
        FastVpn.state = FastVpn.State.WAITING;
        MainActivity a = tablet();
        settle();
        check(shows(root(a), "The tablet is joining Fast Wi-Fi's network"), "over Bluetooth: the banner says the hotspot is off on purpose");
        check(findText(root(a), "The phone's hotspot is off") == null, "and not the old title that calls the hotspot off a problem");
        check(PreviewTest.findButton(root(a), "Turn the hotspot on") == null, "nor its button");
        shot(a, "fast-direct-banner");
    }

    @Test
    public void settingsCard() throws Exception {
        phone(true, READY);
        MainActivity a = tablet();
        a.openTab(Tab.SETTINGS);
        settle();
        check(findText(root(a), "Steer apps to their faster way (recommended)") != null, "the QUIC choice is in Settings");
        check(PreviewTest.findButton(root(a), "Its own Wi-Fi") != null, "and the choice of Fast Wi-Fi's Wi-Fi");
        PreviewTest.shot(a, "fast-settings");
    }

    // ------------------------------------------------------------------------------------------------ paused while locked / in the custom launcher (CE1)

    /**
     * The launcher turned the VPN off at the lock screen (it does that for any VPN app): the REAL service gets onRevoke. It must NOT put the VPN back (that was what
     * made the "Device connected to ..." row stay on the lock screen): the choice stays, the state is PAUSED, nothing asked Android, no try is used up.
     */
    @Test
    public void revokeOnTheLockScreenStaysPaused() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        ShadowVpn.allowed = true;
        Cfg.setFastWanted(app, true);
        lockScreen();
        FastVpn svc = org.robolectric.Robolectric.buildService(FastVpn.class).create().get();
        svc.onStartCommand(new android.content.Intent(app, FastVpn.class).setAction(FastVpn.START), 0, 1);
        awaitIs(FastVpn.State.PAUSED);
        svc.onRevoke();
        passTime(svc, 3);
        Thread.sleep(300);
        boolean wanted = Cfg.fastWanted(app);
        FastVpn.State st = FastVpn.state;
        String detail = FastVpn.detail;
        String log = Cfg.fastLog(app);
        int asked = ShadowVpn.prepares;
        svc.onDestroy();
        check(wanted, "the choice is still on");
        check(st == FastVpn.State.PAUSED, "after the revoke on the lock screen it stays paused (not putting it back, not asking): " + st);
        check(detail.contains("the lock screen is up") && detail.contains("comes back by itself"), "and says why and that it comes back: " + detail);
        check(!detail.contains("putting it back") && !log.contains("putting it back"), "nothing says it is putting the VPN back: " + log);
        check(asked == 0, "it did not ask Android for the VPN slot while paused (prepare calls: " + asked + ")");
    }

    /** A revoke that arrives when the gate is closed is not counted: three locks must not use up the tries kept for another VPN app. */
    @Test
    public void lockRevokesDoNotUseUpTheTries() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        ShadowVpn.allowed = true;
        Cfg.setFastWanted(app, true);
        lockScreen();
        FastVpn svc = org.robolectric.Robolectric.buildService(FastVpn.class).create().get();
        svc.onStartCommand(new android.content.Intent(app, FastVpn.class).setAction(FastVpn.START), 0, 1);
        awaitIs(FastVpn.State.PAUSED);
        for (int i = 0; i < FastRules.REVOKE_TRIES + 3; i++) {
            svc.onRevoke();
        }
        passTime(svc, 1);
        Thread.sleep(300);
        FastVpn.State afterLocks = FastVpn.state;
        openGate();   // unlocked in Quickstep: ONE revoke by another VPN app is answered by putting the VPN back, as before
        svc.onRevoke();
        long end = System.currentTimeMillis() + 5000;
        while (!FastVpn.detail.contains("putting it back") && System.currentTimeMillis() < end) {
            Thread.sleep(20);
        }
        String detail = FastVpn.detail;
        FastVpn.State st = FastVpn.state;
        svc.onDestroy();
        check(afterLocks == FastVpn.State.PAUSED, "six revokes on the lock screen: still just paused: " + afterLocks);
        check(st != FastVpn.State.PERMISSION && detail.contains("putting it back"),
                "the first revoke in Quickstep is still answered by putting the VPN back (the six on the lock screen were not counted): " + st + " / " + detail);
    }

    /** The launcher's word: in the custom launcher (screen on, unlocked) Fast Wi-Fi pauses; the Home card says so and keeps the choice. */
    @Test
    public void customLauncherWordPausesIt() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        ShadowVpn.allowed = true;
        Cfg.setFastWanted(app, true);
        launcherSays("quiet:custom launcher");
        FastVpn svc = org.robolectric.Robolectric.buildService(FastVpn.class).create().get();
        svc.onStartCommand(new android.content.Intent(app, FastVpn.class).setAction(FastVpn.START), 0, 1);
        awaitIs(FastVpn.State.PAUSED);
        FastVpn.State st = FastVpn.state;
        String detail = FastVpn.detail;
        int asked = ShadowVpn.prepares;
        svc.onDestroy();
        check(st == FastVpn.State.PAUSED, "the launcher says custom launcher: paused: " + st);
        check(detail.contains("the custom launcher is in front"), "and says why: " + detail);
        check(asked == 0, "no question to Android while paused: " + asked);
        phone(true, READY);
        Cfg.setFastWanted(app, true);
        FastVpn.state = FastVpn.State.PAUSED;
        FastVpn.detail = FastRules.pausedWords("the custom launcher is in front");
        MainActivity a = tablet();
        settle();
        check(shows(root(a), "Fast Wi-Fi is paused"), "the Home card says it is paused");
        check(shows(root(a), "the custom launcher is in front"), "and why");
        check(shows(root(a), "comes back by itself"), "and that it comes back by itself");
        check(!shows(root(a), "uses the phone's hotspot as usual"), "it does not pretend Hotspot was chosen");
        check(Cfg.fastWanted(app), "the choice is still on");
        shot(a, "fast-paused");
    }

    /** The way back: the launcher's word changes to Quickstep (or the tablet is unlocked): the service looks at once and goes on to put the VPN up. */
    @Test
    public void unlockedInQuickstepItComesBack() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        ShadowVpn.allowed = true;
        Cfg.setFastWanted(app, true);
        lockScreen();
        launcherSays("quiet:lock screen");
        FastVpn svc = org.robolectric.Robolectric.buildService(FastVpn.class).create().get();
        svc.onStartCommand(new android.content.Intent(app, FastVpn.class).setAction(FastVpn.START), 0, 1);
        awaitIs(FastVpn.State.PAUSED);
        check(FastVpn.state == FastVpn.State.PAUSED, "locked: paused");
        // the PIN is typed, the launcher decides Quickstep
        org.robolectric.Shadows.shadowOf((android.app.KeyguardManager) app.getSystemService(android.content.Context.KEYGUARD_SERVICE)).setKeyguardLocked(false);
        launcherSays("quiet:unlock not decided yet");
        app.sendBroadcast(new android.content.Intent(android.content.Intent.ACTION_USER_PRESENT));
        idleNow(svc);
        Thread.sleep(300);
        FastVpn.State undecided = FastVpn.state;
        launcherSays(FastRules.WORLD_QUICKSTEP);
        app.sendBroadcast(new android.content.Intent(android.content.Intent.ACTION_USER_PRESENT));
        long end = System.currentTimeMillis() + 5000;
        while (FastVpn.state == FastVpn.State.PAUSED && System.currentTimeMillis() < end) {
            idleNow(svc);
            Thread.sleep(50);
        }
        FastVpn.State st = FastVpn.state;
        String detail = FastVpn.detail;
        svc.onDestroy();
        check(undecided == FastVpn.State.PAUSED, "a PIN typed but the launcher not decided yet: still paused (it may be the custom launcher): " + undecided);
        check(st != FastVpn.State.PAUSED, "unlocked in Quickstep: it is no longer paused, it went on to put the VPN up: " + st + " / " + detail);
        check(detail.contains("Wi-Fi"), "(here there is no Wi-Fi to put it on, so it says it waits for the phone's Wi-Fi: it really tried): " + detail);
    }

    /** The unlock event ALONE (no word from the launcher): the service wakes at USER_PRESENT. Without the receiver's action only the 30-second look would heal it, which this test does not wait for. */
    @Test
    public void userPresentAloneWakesIt() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        ShadowVpn.allowed = true;
        Cfg.setFastWanted(app, true);
        lockScreen();
        FastVpn svc = org.robolectric.Robolectric.buildService(FastVpn.class).create().get();
        svc.onStartCommand(new android.content.Intent(app, FastVpn.class).setAction(FastVpn.START), 0, 1);
        awaitIs(FastVpn.State.PAUSED);
        check(FastVpn.state == FastVpn.State.PAUSED, "locked: paused");
        org.robolectric.Shadows.shadowOf((android.app.KeyguardManager) app.getSystemService(android.content.Context.KEYGUARD_SERVICE)).setKeyguardLocked(false);
        idleNow(svc);
        check(FastVpn.state == FastVpn.State.PAUSED, "unlocked but no event yet: still paused (the look is 30 s away)");
        app.sendBroadcast(new android.content.Intent(android.content.Intent.ACTION_USER_PRESENT));
        long end = System.currentTimeMillis() + 5000;
        while (FastVpn.state == FastVpn.State.PAUSED && System.currentTimeMillis() < end) {
            idleNow(svc);
            Thread.sleep(50);
        }
        FastVpn.State st = FastVpn.state;
        svc.onDestroy();
        check(st != FastVpn.State.PAUSED, "USER_PRESENT woke the service and it went on: " + st);
    }

    /** The launcher changes its word (custom launcher -> Quickstep) while the screen stays on and unlocked: no screen event comes, the observer of the word wakes the service. */
    @Test
    public void theLaunchersWordWakesTheService() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        ShadowVpn.allowed = true;
        Cfg.setFastWanted(app, true);
        launcherSays("quiet:custom launcher");
        FastVpn svc = org.robolectric.Robolectric.buildService(FastVpn.class).create().get();
        svc.onStartCommand(new android.content.Intent(app, FastVpn.class).setAction(FastVpn.START), 0, 1);
        awaitIs(FastVpn.State.PAUSED);
        check(FastVpn.state == FastVpn.State.PAUSED, "the custom launcher: paused");
        launcherSays(FastRules.WORLD_QUICKSTEP);
        app.getContentResolver().notifyChange(android.provider.Settings.Global.getUriFor(FastRules.WORLD_KEY), null);
        long end = System.currentTimeMillis() + 5000;
        while (FastVpn.state == FastVpn.State.PAUSED && System.currentTimeMillis() < end) {
            idleNow(svc);
            Thread.sleep(50);
        }
        FastVpn.State st = FastVpn.state;
        svc.onDestroy();
        check(st != FastVpn.State.PAUSED, "the word turned to Quickstep: the service looked at once and went on: " + st);
    }

    /** A screen / unlock event that was missed must not keep Fast Wi-Fi down: the service looks at the gate by itself every half minute while paused (level-triggered). */
    @Test
    public void aMissedEventIsHealedByTheLook() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        ShadowVpn.allowed = true;
        Cfg.setFastWanted(app, true);
        lockScreen();
        FastVpn svc = org.robolectric.Robolectric.buildService(FastVpn.class).create().get();
        svc.onStartCommand(new android.content.Intent(app, FastVpn.class).setAction(FastVpn.START), 0, 1);
        awaitIs(FastVpn.State.PAUSED);
        // unlocked in Quickstep, and no broadcast and no observer call reaches the service (the word is never touched here: writing it would wake the observer)
        org.robolectric.Shadows.shadowOf((android.os.PowerManager) app.getSystemService(android.content.Context.POWER_SERVICE)).turnScreenOn(true);
        org.robolectric.Shadows.shadowOf((android.app.KeyguardManager) app.getSystemService(android.content.Context.KEYGUARD_SERVICE)).setKeyguardLocked(false);
        idleNow(svc);
        check(FastVpn.state == FastVpn.State.PAUSED, "nothing woke the service yet (no event): still paused");
        passTime(svc, (int) (FastVpn.PAUSE_LOOK_MS / 1000) + 2);
        long end = System.currentTimeMillis() + 5000;
        while (FastVpn.state == FastVpn.State.PAUSED && System.currentTimeMillis() < end) {
            idleNow(svc);
            Thread.sleep(50);
        }
        FastVpn.State st = FastVpn.state;
        svc.onDestroy();
        check(st != FastVpn.State.PAUSED, "the half-minute look found the gate open and went on: " + st);
    }

    /** No word from the launcher (not installed, switch off, no adb permission): LinkMeter goes by its own look: unlocked and screen on = it runs, as before. */
    @Test
    public void withoutTheLaunchersWordItRunsWhenUnlocked() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        ShadowVpn.allowed = true;
        Cfg.setFastWanted(app, true);
        openGate();
        FastVpn svc = org.robolectric.Robolectric.buildService(FastVpn.class).create().get();
        svc.onStartCommand(new android.content.Intent(app, FastVpn.class).setAction(FastVpn.START), 0, 1);
        awaitIs(FastVpn.State.OFF);
        awaitIs(FastVpn.State.WAITING);
        FastVpn.State st = FastVpn.state;
        svc.onDestroy();
        check(st != FastVpn.State.PAUSED, "no word, unlocked, screen on: not paused: " + st);
        // and the screen going off pauses it with no word at all
        FastVpn.state = FastVpn.State.OFF;
        screenOff();
        FastVpn svc2 = org.robolectric.Robolectric.buildService(FastVpn.class).create().get();
        svc2.onStartCommand(new android.content.Intent(app, FastVpn.class).setAction(FastVpn.START), 0, 1);
        awaitIs(FastVpn.State.OFF);
        awaitIs(FastVpn.State.WAITING);
        FastVpn.State dark = FastVpn.state;
        String detail = FastVpn.detail;
        svc2.onDestroy();
        check(dark == FastVpn.State.PAUSED, "screen off, no word: paused (LinkMeter's own look): " + dark);
        check(detail.contains("the screen is off"), "and says why: " + detail);
    }

    /** The service is gone while the choice is on and the tablet is locked: opening the app must not ask Android for the VPN slot (it would take it from another VPN app). */
    @Test
    public void resumeWhileLockedDoesNotAskAndroid() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        ShadowVpn.allowed = false;   // asking would give "PERMISSION"
        Cfg.setMode(app, Cfg.TABLET);   // resumeIfWanted is the tablet's
        Cfg.setFastWanted(app, true);
        lockScreen();
        FastVpn.state = FastVpn.State.OFF;
        FastVpn.startedAt = 0;
        FastVpn.resumeIfWanted(app);
        FastVpn.State st = FastVpn.state;
        int asked = ShadowVpn.prepares;
        String log = Cfg.fastLog(app);
        check(asked == 0, "locked: resume did not ask Android (prepare calls: " + asked + ")");
        check(st != FastVpn.State.PERMISSION, "and did not claim the OK is missing: " + st);
        check(log.contains("started again, paused (the lock screen is up)"), "the history says it was started again, paused: " + log);
    }
}
