package com.tj.linkmeter;

import static com.tj.linkmeter.PreviewTest.later;
import static com.tj.linkmeter.PreviewTest.linkProved;
import static com.tj.linkmeter.PreviewTest.press;
import static com.tj.linkmeter.PreviewTest.settle;
import static com.tj.linkmeter.PreviewTest.shot;
import static com.tj.linkmeter.PreviewTest.tablet;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.wifi.WifiManager;
import android.provider.Settings;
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
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowConnectivityManager;
import org.robolectric.shadows.ShadowNetwork;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowNetworkInfo;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;

/**
 * The tablet's own Wi-Fi follows the phone's hotspot, against the REAL Home tab and the real TabletWifi code: a pretend phone
 * behind {@link Call#reach}, a pretend Wi-Fi manager (it, unlike Android 10, lets the app switch Wi-Fi: {@link TabletWifi#refusedForTest}
 * stands for the real Android), a pretend list of Wi-Fi networks. Pictures go to tools/uipreview/out/state-home-wifi-*.png.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 29, qualifiers = "w565dp-h916dp-port-170dpi", shadows = WifiFollowPreviewTest.Tasks.class)
public class WifiFollowPreviewTest {
    private static final String LATER = "{\"ok\":true,\"later\":true,\"out\":\"Sent. The phone will do it in a moment.\"}";

    /** A pretend Android never pauses the activity when a screen is started: every screen it accepts counts as up (TabletWifi.showSwitch). */
    @org.junit.Before
    public void setUp() {
        TabletWifi.assumeShownForTest = true;
        CLOSED.clear();
    }

    @After
    public void tearDown() {
        TabletWifi.refusedForTest = false;
        TabletWifi.assumeShownForTest = false;
        HotspotJoin.last = "";
    }

    // ------------------------------------------------------------------------------------------------ helpers

    static android.app.Application app() {
        return RuntimeEnvironment.getApplication();
    }

    static WifiManager wifi() {
        return (WifiManager) app().getSystemService(Context.WIFI_SERVICE);
    }

    @SuppressWarnings("deprecation")
    static void wifiIs(boolean on) {
        wifi().setWifiEnabled(on);
    }

    static boolean wifiIsOn() {
        return wifi().isWifiEnabled();
    }

    static Network addWifiNetwork(int id) {
        ConnectivityManager cm = (ConnectivityManager) app().getSystemService(Context.CONNECTIVITY_SERVICE);
        ShadowConnectivityManager sc = shadowOf(cm);
        Network n = ShadowNetwork.newInstance(id);
        NetworkCapabilities nc = ShadowNetworkCapabilities.newInstance();
        ((ShadowNetworkCapabilities) Shadow.extract(nc)).addTransportType(NetworkCapabilities.TRANSPORT_WIFI);
        sc.addNetwork(n, ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_WIFI, 0, true,
                NetworkInfo.State.CONNECTED));
        sc.setNetworkCapabilities(n, nc);
        return n;
    }

    static void noNetworks() {
        shadowOf((ConnectivityManager) app().getSystemService(Context.CONNECTIVITY_SERVICE)).clearAllNetworks();
    }

    static void dropNetwork(Network n) {
        shadowOf((ConnectivityManager) app().getSystemService(Context.CONNECTIVITY_SERVICE)).removeNetwork(n);
    }

    static TextView textContaining(View v, String part) {
        if (v instanceof TextView && v.isShown() && ((TextView) v).getText().toString().contains(part)) {
            return (TextView) v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                TextView t = textContaining(g.getChildAt(i), part);
                if (t != null) {
                    return t;
                }
            }
        }
        return null;
    }

    static void mustShow(MainActivity a, String part) {
        if (textContaining(a.getWindow().getDecorView(), part) == null) {
            throw new AssertionError("the screen does not say: " + part);
        }
    }

    static void mustNotShow(MainActivity a, String part) {
        if (textContaining(a.getWindow().getDecorView(), part) != null) {
            throw new AssertionError("the screen says, but should not: " + part);
        }
    }

    static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("FAILED: " + what);
        }
    }

    /** Was Android's own Wi-Fi switch opened (the panel)? Consumes the screens that were started. */
    static boolean panelWasOpened(MainActivity a) {
        Intent i = shadowOf(a).getNextStartedActivity();
        return i != null && Settings.Panel.ACTION_INTERNET_CONNECTIVITY.equals(i.getAction());
    }

    static boolean nothingWasOpened(MainActivity a) {
        return shadowOf(a).getNextStartedActivity() == null;
    }

    /** The phone's hotspot is off and the phone is reached over Bluetooth, as on a morning with the tablet's Wi-Fi off. */
    static Pretend hotspotOffOverBluetooth() {
        Pretend p = new Pretend();
        p.via = "bt";
        p.status = Pretend.status(false, true);
        p.install();
        linkProved();
        noNetworks();
        return p;
    }

    /** The tablet is on the phone's hotspot (network 100) and the link back over Bluetooth is proved. */
    static Pretend onTheHotspot() {
        Pretend p = new Pretend();
        p.status = Pretend.status(true, true);
        p.bluetoothToo = true;
        p.actReply = LATER;
        p.install();
        linkProved();
        noNetworks();
        return p;
    }

    /** Presses Hotspot off, answers the question with Yes, and lets the phone's "Sent" arrive. */
    static void hotspotOffYes(MainActivity a, String button) throws Exception {
        settle();
        press(a, button);
        settle();
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        check(d != null && d.isShowing(), "the question is open");
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        settle();
    }

    // ------------------------------------------------------------------------------------------------ Hotspot on

    /** Android 10 for this app: it may not switch the Wi-Fi, and (no location permission) may not ask for looks either. Tj's tablet. */
    static void likeTheTablet() {
        TabletWifi.refusedForTest = true;
    }

    /** Android would take looks for networks asked by the app. */
    static void looksAllowed() {
        shadowOf(app()).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION);
        shadowOf(app().getSystemService(android.location.LocationManager.class)).setLocationEnabled(true);
    }

    /** Were Android's Wi-Fi settings opened, so that LinkMeter can close them again? Consumes the screens that were started. */
    static boolean settingsWereOpened(MainActivity a) {
        ShadowActivity.IntentForResult i = shadowOf(a).getNextStartedActivityForResult();
        shadowOf(a).getNextStartedActivity(); // (the pretend Android keeps every start in both lists)
        return i != null && Settings.ACTION_WIFI_SETTINGS.equals(i.intent.getAction()) && i.requestCode == MainActivity.REQ_JOIN;
    }

    /** Requests of LinkMeter to Android to close a screen that it had opened for an answer (the numbers it had opened them with). */
    static final java.util.List<Integer> CLOSED = java.util.Collections.synchronizedList(new java.util.ArrayList<>());

    /** Android's activity service as Robolectric pretends it (it answers nothing), listening for those requests. */
    @Implements(className = "android.app.ActivityTaskManager", isInAndroidSdk = false)
    public static class Tasks {
        @Implementation
        protected static android.app.IActivityTaskManager getService() {
            final android.app.IActivityTaskManager nothing = ReflectionHelpers.createNullProxy(android.app.IActivityTaskManager.class);
            return (android.app.IActivityTaskManager) java.lang.reflect.Proxy.newProxyInstance(nothing.getClass().getClassLoader(),
                    new Class<?>[] {android.app.IActivityTaskManager.class}, (o, m, args) -> {
                        if (m.getName().equals("finishSubActivity")) {
                            CLOSED.add((Integer) args[2]);
                        }
                        return m.invoke(nothing, args);
                    });
        }
    }

    /** Did LinkMeter close Android's Wi-Fi settings, for real and in its own record? */
    static boolean settingsWereClosed() {
        return record("settings closed") && CLOSED.contains(MainActivity.REQ_JOIN);
    }

    static boolean record(String part) {
        return HotspotJoin.last.contains(part);
    }

    /** The tablet has joined the phone's hotspot, and the phone answers there. */
    static void joinedTheHotspot(Pretend p, int network) {
        wifiIs(true);
        addWifiNetwork(network);
        p.status = Pretend.status(true, true);
        p.via = "wifi";
    }

    /**
     * THE REQUEST of round 72, a whole press on Tj's tablet: its Wi-Fi off, the phone asleep in airplane mode and slow over Bluetooth. The
     * button works before the phone has answered anything; Android's Wi-Fi settings are there at the press, not after the phone; the request and
     * its follow-up go on behind them; the tablet joins, LinkMeter closes them by itself and shows the phone again.
     */
    @Test
    public void aWholePressFromTheFirstMoment() throws Exception {
        likeTheTablet();
        Pretend p = asleepOverBluetooth();
        p.btDelayMs = 1500; // every call over Bluetooth takes its time
        MainActivity a = tablet();
        ShadowLooper.idleMainLooper();
        check(p.targets.isEmpty(), "the phone has not answered anything yet");
        mustShow(a, "The tablet is not on the phone's hotspot");
        press(a, "Turn the hotspot on");
        mustShow(a, "Turning the hotspot on"); // on the very frame of the press
        mustShow(a, "Turning on…");
        settle();
        check(settingsWereOpened(a), "Android's Wi-Fi settings opened at the press");
        mustShow(a, "Phone: being asked…");
        mustShow(a, "Tablet: turn its Wi-Fi on in the settings that opened.");
        shot(a, "state-home-hotspot-turning-on");
        PreviewTest.lastTablet.pause(); // they cover LinkMeter
        Thread.sleep(3200);
        settle();
        check(p.asked("/act?name=hotspot_on"), "the request went out behind them, once the first status was through");
        mustShow(a, "Phone: ending airplane mode and starting its hotspot…");
        wifiIs(true); // Tj's one tap
        p.btDelayMs = 0;
        later(1100);
        mustShow(a, "Tablet: looking for the hotspot…");
        shot(a, "state-home-hotspot-looking");
        p.status = Pretend.status(true, false);
        later(3100);
        mustShow(a, "Phone: its hotspot is on.");
        joinedTheHotspot(p, 100);
        later(1100);
        check(record("joined after") && settingsWereClosed(), "LinkMeter closed them as soon as the tablet had joined: " + HotspotJoin.last);
        check(!a.join.active(), "nothing looks any more");
        PreviewTest.lastTablet.resume();
        later(1000);
        mustNotShow(a, "Turning the hotspot on");
        mustNotShow(a, "Joining the phone's hotspot");
        mustNotShow(a, "stopped looking for the result");
        check(nothingWasOpened(a), "no second screen");
        shot(a, "state-home-hotspot-joined");
    }

    /** The settings were opened for nothing: the phone refuses. They are closed, and the card itself says why. */
    @Test
    public void aPhoneThatRefusesClosesTheSettings() throws Exception {
        likeTheTablet();
        Pretend p = hotspotOffOverBluetooth();
        p.actCode = 409;
        p.actReply = "{\"err\":\"The hotspot could not be switched on: the phone refused the request.\"}";
        wifiIs(false);
        MainActivity a = tablet();
        settle();
        p.btDelayMs = 1500;
        press(a, "Turn the hotspot on");
        settle();
        check(settingsWereOpened(a), "opened at the press");
        Thread.sleep(1000);
        p.btDelayMs = 0;
        settle();
        check(record("refused after") && settingsWereClosed(), "closed again: " + HotspotJoin.last);
        check(!a.join.active(), "nothing to look for");
        mustShow(a, "The hotspot could not be switched on");
        mustShow(a, "The phone's hotspot is off");
        check(PreviewTest.findButton(a.getWindow().getDecorView(), "Turn the hotspot on").isEnabled(), "and it can be pressed again");
        shot(a, "state-home-hotspot-refused");
    }

    /** The setting is off: the tablet's Wi-Fi is not touched and no screen comes up, only the phone's half is done. */
    @Test
    public void theSettingOffLeavesTheWifiAlone() throws Exception {
        hotspotOffOverBluetooth();
        Cfg.setWifiFollow(app(), false);
        wifiIs(false);
        MainActivity a = tablet();
        settle();
        press(a, "Turn the hotspot on");
        settle();
        check(!wifiIsOn(), "the Wi-Fi was not switched");
        check(nothingWasOpened(a), "nothing opened");
        mustShow(a, "Done.");
        mustNotShow(a, "The tablet's Wi-Fi is on");
    }

    /** The Wi-Fi is on and Android takes looks: no screen at all, a look the moment the phone says on, and an end at the join. */
    @Test
    public void withTheWifiOnTheTabletLooksByItself() throws Exception {
        looksAllowed();
        Pretend p = asleepOverBluetooth();
        likeTheTablet();
        wifiIs(true);
        MainActivity a = tablet();
        settle();
        press(a, "Hotspot on");
        settle();
        check(nothingWasOpened(a), "no screen");
        check(!record("a look"), "no look before the hotspot can be up: " + HotspotJoin.last);
        p.status = Pretend.status(true, false);
        later(3100);
        check(record("the phone says on") && record("a look"), "a look as soon as the phone says its hotspot is on: " + HotspotJoin.last);
        joinedTheHotspot(p, 100);
        later(1100);
        check(record("joined after") && !settingsWereClosed(), HotspotJoin.last);
        check(!a.join.active(), "and nothing looks any more");
    }

    /** The phone's hotspot is on and LinkMeter's own look has not brought the tablet there: the settings take over, once, and look every 10 seconds. */
    @Test
    public void aLookThatFindsNothingOpensTheSettings() throws Exception {
        looksAllowed();
        Pretend p = asleepOverBluetooth();
        likeTheTablet();
        wifiIs(true);
        MainActivity a = tablet();
        settle();
        press(a, "Hotspot on");
        settle();
        p.status = Pretend.status(true, false);
        later(3100);
        check(record("a look"), "LinkMeter looks first: " + HotspotJoin.last);
        for (int i = 0; i < 8; i++) {
            later(1000);
        }
        check(nothingWasOpened(a), "and gives that look its time: " + HotspotJoin.last);
        for (int i = 0; i < 4; i++) {
            later(1000);
        }
        check(settingsWereOpened(a), "then the settings: " + HotspotJoin.last);
        PreviewTest.lastTablet.pause();
        later(1100);
        PreviewTest.lastTablet.resume(); // the user does not want them
        settle();
        for (int i = 0; i < 30; i++) {
            later(1000);
        }
        check(a.join.active() && nothingWasOpened(a), "not a second time: " + HotspotJoin.last);
    }

    /** The same with the user's setting off: no screen is opened by itself, the button is there. */
    @Test
    public void withTheSettingOffTheSettingsAreOnlyOffered() throws Exception {
        looksAllowed();
        Cfg.setWifiFollow(app(), false);
        Pretend p = asleepOverBluetooth();
        likeTheTablet();
        wifiIs(true);
        MainActivity a = tablet();
        settle();
        press(a, "Hotspot on");
        settle();
        p.status = Pretend.status(true, false);
        for (int i = 0; i < 28; i++) {
            later(1000);
        }
        check(nothingWasOpened(a), "offered, not opened: " + HotspotJoin.last);
        mustShow(a, "Wi-Fi settings");
    }

    /**
     * Android refuses the look after all (its count for this app is spent): asked once, not again and again. The settings open as soon as the phone's
     * hotspot is on, because nobody else looks.
     */
    @Test
    public void aRefusedLookOpensTheSettings() throws Exception {
        looksAllowed();
        shadowOf(wifi()).setStartScanSucceeds(false);
        Pretend p = hotspotOffOverBluetooth();
        likeTheTablet();
        wifiIs(true);
        MainActivity a = tablet();
        settle();
        press(a, "Hotspot on");
        settle();
        p.status = Pretend.status(true, false);
        for (int i = 0; i < 20; i++) {
            later(1000);
        }
        check(HotspotJoin.last.split("a look refused").length - 1 == 1, "asked once: " + HotspotJoin.last);
        check(settingsWereOpened(a), "opened: " + HotspotJoin.last);
    }

    /** With Android's Wi-Fi settings open nobody else looks, and LinkMeter destroyed behind them leaves nothing going on. */
    @Test
    public void theSettingsLookAloneAndADestroyEndsIt() throws Exception {
        looksAllowed();
        likeTheTablet();
        asleepOverBluetooth();
        MainActivity a = tablet();
        settle();
        press(a, "Turn the hotspot on");
        settle();
        PreviewTest.lastTablet.pause();
        wifiIs(true);
        for (int i = 0; i < 15; i++) {
            later(1000);
        }
        check(a.join.active() && !record("a look"), "the settings look, LinkMeter does not: " + HotspotJoin.last);
        HotspotJoin join = a.join;
        PreviewTest.lastTablet.stop().destroy();
        check(!join.active() && record("left after"), "over with the screen: " + HotspotJoin.last);
    }

    /** Never more looks than Android grants, and after two minutes nothing goes on: no look, no question to the phone from here. */
    @Test
    public void theLookingEndsByItself() throws Exception {
        looksAllowed();
        Cfg.setWifiFollow(app(), false); // (no settings by themselves: LinkMeter's own looks to the end)
        Pretend p = hotspotOffOverBluetooth();
        likeTheTablet();
        wifiIs(true);
        MainActivity a = tablet();
        settle();
        press(a, "Turn the hotspot on");
        settle();
        for (int i = 0; i < 125 && a.join.active(); i++) {
            ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(1000));
            ShadowLooper.idleMainLooper();
            if (i == 40) {
                settle();
                mustShow(a, "Wi-Fi settings"); // LinkMeter's own looks had their chance: offered, not opened
            }
        }
        settle();
        check(!a.join.active() && record("time after 120 s"), "over after two minutes: " + HotspotJoin.last);
        check(HotspotJoin.last.split("a look ").length - 1 <= 4, "at most four looks: " + HotspotJoin.last);
        check(nothingWasOpened(a), "no screen came up by itself");
        mustShow(a, "stopped looking");
        shot(a, "state-home-hotspot-not-found");
    }

    /**
     * Battery: LinkMeter stays at work behind Android's Wi-Fi settings, but only until the looking is over. If nobody comes back, Home stops
     * asking the phone, just as when the app is left.
     */
    @Test
    public void nothingGoesOnBehindForgottenSettings() throws Exception {
        likeTheTablet();
        Pretend p = asleepOverBluetooth();
        MainActivity a = tablet();
        settle();
        press(a, "Turn the hotspot on");
        settle();
        PreviewTest.lastTablet.pause();
        int before = p.statusAsked.get();
        later(3100);
        later(3100);
        check(p.statusAsked.get() > before, "the phone is asked behind the settings (the follow-up)");
        for (int i = 0; i < 125 && a.join.active(); i++) {
            ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(1000));
            ShadowLooper.idleMainLooper();
        }
        check(!a.join.active() && !settingsWereClosed(), "over; the settings are left to the user: " + HotspotJoin.last);
        later(3000); // the moment LinkMeter is given to come back
        settle();
        int then = p.statusAsked.get();
        for (int i = 0; i < 10; i++) {
            later(10_000);
        }
        check(p.statusAsked.get() == then, "nothing is asked any more: " + then + " -> " + p.statusAsked.get());
        PreviewTest.lastTablet.resume();
        settle();
        check(p.statusAsked.get() > then, "back in front: asked again");
    }

    /** The tablet's screen goes dark behind the settings: over at once, and they are closed. */
    @Test
    public void aDarkScreenEndsIt() throws Exception {
        likeTheTablet();
        asleepOverBluetooth();
        MainActivity a = tablet();
        settle();
        press(a, "Turn the hotspot on");
        settle();
        PreviewTest.lastTablet.pause();
        shadowOf(app().getSystemService(android.os.PowerManager.class)).turnScreenOn(false);
        later(1100);
        check(!a.join.active() && record("screen off after") && settingsWereClosed(), HotspotJoin.last);
        shadowOf(app().getSystemService(android.os.PowerManager.class)).turnScreenOn(true);
    }

    /** Back from the settings without switching the Wi-Fi on: said on the card, nothing opened again by itself. */
    @Test
    public void backWithTheWifiStillOff() throws Exception {
        likeTheTablet();
        Pretend p = hotspotOffOverBluetooth();
        wifiIs(false);
        MainActivity a = tablet();
        settle();
        p.status = Pretend.status(true, true); // the phone does it
        press(a, "Turn the hotspot on");
        settle();
        check(settingsWereOpened(a), "opened");
        PreviewTest.lastTablet.pause();
        later(1100);
        PreviewTest.lastTablet.resume();
        later(5000);
        check(!a.join.active() && record("wifi still off after"), HotspotJoin.last);
        mustShow(a, "The tablet's Wi-Fi is still off, so it cannot join the phone's hotspot.");
        mustShow(a, "The hotspot is on, but the tablet's Wi-Fi is off");
        check(nothingWasOpened(a), "not opened again by itself");
        shot(a, "state-home-wifi-still-off");
    }

    /** Back from the settings with the Wi-Fi on but not joined yet: it goes on, and the settings are offered (nobody else looks). */
    @Test
    public void backWithTheWifiOnGoesOn() throws Exception {
        likeTheTablet();
        Pretend p = asleepOverBluetooth();
        MainActivity a = tablet();
        settle();
        press(a, "Turn the hotspot on");
        settle();
        check(settingsWereOpened(a), "opened");
        PreviewTest.lastTablet.pause();
        wifiIs(true);
        PreviewTest.lastTablet.resume();
        settle();
        check(a.join.active(), "still at it");
        mustShow(a, "Turning the hotspot on");
        press(a, "Wi-Fi settings");
        settle();
        check(settingsWereOpened(a), "opened again on the user's own press");
        PreviewTest.lastTablet.pause();
        joinedTheHotspot(p, 100);
        later(1100);
        check(record("joined after") && settingsWereClosed(), HotspotJoin.last);
    }

    /** Stop: the tablet's half ends at once; the phone's half is not undone, and the card says so. */
    @Test
    public void stopEndsTheLooking() throws Exception {
        looksAllowed();
        likeTheTablet();
        Pretend p = asleepOverBluetooth();
        wifiIs(true);
        MainActivity a = tablet();
        settle();
        press(a, "Turn the hotspot on");
        settle();
        press(a, "Stop");
        settle();
        check(!a.join.active() && record("stopped after"), HotspotJoin.last);
        mustShow(a, "Turning the hotspot on"); // the phone's half goes on
        p.status = Pretend.status(true, false);
        later(3100);
        mustShow(a, "The tablet stopped looking for the hotspot.");
        mustShow(a, "The hotspot is on.");
    }

    /** The app is really left (not by its own Wi-Fi settings): both halves end, as before round 72. */
    @Test
    public void leavingTheAppStillEndsTheFollowUp() throws Exception {
        looksAllowed();
        likeTheTablet();
        Pretend p = asleepOverBluetooth();
        wifiIs(true);
        MainActivity a = tablet();
        settle();
        press(a, "Turn the hotspot on");
        settle();
        PreviewTest.lastTablet.pause();
        check(!a.join.active() && record("left after"), HotspotJoin.last);
        settle();
        int then = p.statusAsked.get();
        later(3100);
        later(3100);
        check(p.statusAsked.get() == then, "the phone is not asked while the app is out of sight");
        PreviewTest.lastTablet.resume();
        settle();
        mustShow(a, "stopped looking for the result");
    }

    /** The user is gone before a screen could be opened: Android 10 would not show it, so none is started. */
    @Test
    public void noScreenIsOpenedWhileTheAppIsOutOfSight() throws Exception {
        likeTheTablet();
        hotspotOffOverBluetooth();
        wifiIs(false);
        MainActivity a = tablet();
        settle();
        press(a, "Turn the hotspot on");
        PreviewTest.lastTablet.pause(); // at once, before the settings were started
        settle();
        check(nothingWasOpened(a), "no screen opened by an app that is out of sight");
        check(!a.join.active(), "and nothing goes on");
    }

    /** The settings do not come up (accepted by Android, but LinkMeter was never covered): its small panels, as before. */
    @Test
    public void whenTheSettingsDoNotComeUpThePanelsAreTried() throws Exception {
        likeTheTablet();
        TabletWifi.assumeShownForTest = false;
        hotspotOffOverBluetooth();
        wifiIs(false);
        MainActivity a = tablet();
        settle();
        press(a, "Turn the hotspot on");
        settle();
        check(settingsWereOpened(a), "Android's Wi-Fi settings first");
        later(JoinRules.PAGE_MS + 100);
        check(panelWasOpened(a), "then the Internet panel");
        PreviewTest.lastTablet.pause(); // that one came up
        later(TabletWifi.SHOW_FIRST_MS + 100);
        check(a.join.active() && a.join.covers(), "behind it LinkMeter stays at work too");
        check(nothingWasOpened(a), "nothing else is stacked on it");
    }

    /** None of Android's screens comes up: said on the card, with what to do. */
    @Test
    public void whenNothingComesUpTheCardSaysSo() throws Exception {
        likeTheTablet();
        TabletWifi.assumeShownForTest = false;
        hotspotOffOverBluetooth();
        wifiIs(false);
        MainActivity a = tablet();
        settle();
        press(a, "Turn the hotspot on");
        settle();
        later(JoinRules.PAGE_MS + 100);
        later(TabletWifi.SHOW_FIRST_MS + 100);
        later(TabletWifi.SHOW_NEXT_MS + 100);
        later(TabletWifi.SHOW_NEXT_MS + 100);
        check(!a.join.active(), "over: " + HotspotJoin.last);
        mustShow(a, "The tablet's Wi-Fi is still off");
    }

    /** A tablet that is on another network (the home router) keeps it: nothing is opened, nothing looks. */
    @Test
    public void aTabletOnAnotherNetworkIsLeftThere() throws Exception {
        likeTheTablet();
        hotspotOffOverBluetooth();
        wifiIs(true);
        addWifiNetwork(101);
        MainActivity a = tablet();
        settle();
        press(a, "Turn the hotspot on");
        settle();
        check(nothingWasOpened(a), "no screen");
        check(!a.join.active(), "no looking: " + HotspotJoin.last);
        mustShow(a, "Done.");
    }

    // ------------------------------------------------------------------------------------------------ Hotspot off and Standby

    /** On the phone's hotspot, Hotspot off: once the phone says it is off, the tablet's Wi-Fi goes off too. */
    @Test
    public void hotspotOffSwitchesTheWifiOff() throws Exception {
        Pretend p = onTheHotspot();
        wifiIs(true);
        Network hotspot = addWifiNetwork(100);
        MainActivity a = tablet();
        hotspotOffYes(a, "Hotspot off");
        check(wifiIsOn(), "not before the phone has said anything");
        dropNetwork(hotspot); // the hotspot is gone, and the phone answers over Bluetooth that it is off
        p.via = "bt";
        p.status = Pretend.status(false, true);
        later(3100);
        check(!wifiIsOn(), "the tablet's Wi-Fi is off after Hotspot off");
        mustShow(a, "The hotspot is off. The tablet's Wi-Fi is off.");
        shot(a, "state-home-wifi-switched-off");
    }

    /** The hotspot is on, the tablet's Wi-Fi is on but it is not on the hotspot: the phone is reached over Bluetooth, which acts before it answers. */
    private static Pretend hotspotOnOverBluetooth() {
        Pretend p = hotspotOffOverBluetooth();
        p.status = Pretend.status(true, true);
        p.actReply = "{\"ok\":true,\"out\":\"The hotspot is off.\"}";
        wifiIs(true);
        return p;
    }

    /** Over Bluetooth the phone's answer IS the result: the tablet's Wi-Fi goes off with it, without waiting for a status. */
    @Test
    public void overBluetoothTheAnswerSwitchesTheWifiOff() throws Exception {
        hotspotOnOverBluetooth();
        MainActivity a = tablet();
        hotspotOffYes(a, "Hotspot off");
        check(!wifiIsOn(), "the tablet's Wi-Fi is off");
        mustShow(a, "The tablet's Wi-Fi is off.");
    }

    /** The user does not want that: only the phone's half is done. */
    @Test
    public void theSettingOffLeavesTheWifiOnAfterHotspotOff() throws Exception {
        hotspotOnOverBluetooth();
        Cfg.setWifiFollow(app(), false);
        MainActivity a = tablet();
        hotspotOffYes(a, "Hotspot off");
        check(wifiIsOn(), "left on");
        check(nothingWasOpened(a), "nothing opened");
    }

    /** The user has left the app before the phone's answer came: Android would not show the switch, so it is not opened. */
    @Test
    public void theOffSwitchIsNotOpenedWhileTheAppIsOutOfSight() throws Exception {
        TabletWifi.refusedForTest = true;
        Pretend p = hotspotOnOverBluetooth();
        MainActivity a = tablet();
        settle();
        p.btDelayMs = 600;
        press(a, "Hotspot off");
        settle();
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        PreviewTest.lastTablet.pause();
        settle();
        later(1000);
        check(wifiIsOn() && nothingWasOpened(a), "nothing opened from behind");
    }

    /** Android refuses: its switch is opened, and Home does not claim the Wi-Fi is off. */
    @Test
    public void hotspotOffOpensAndroidsSwitchWhenAndroidRefuses() throws Exception {
        TabletWifi.refusedForTest = true;
        Pretend p = onTheHotspot();
        wifiIs(true);
        Network hotspot = addWifiNetwork(100);
        MainActivity a = tablet();
        hotspotOffYes(a, "Hotspot off");
        dropNetwork(hotspot);
        p.via = "bt";
        p.status = Pretend.status(false, true);
        later(3100);
        check(wifiIsOn(), "the app was refused: still on");
        check(panelWasOpened(a), "Android's Wi-Fi switch was opened");
        mustShow(a, "Switch the tablet's Wi-Fi off in the panel that opened");
        mustNotShow(a, "The tablet's Wi-Fi is off.");
        shot(a, "state-home-wifi-off-asked");
    }

    /** The hotspot's network is still there (it takes a moment to be given up) when the phone confirms: still the hotspot's. */
    @Test
    public void theDyingHotspotNetworkIsTheHotspots() throws Exception {
        Pretend p = onTheHotspot();
        wifiIs(true);
        addWifiNetwork(100);
        MainActivity a = tablet();
        hotspotOffYes(a, "Hotspot off");
        p.via = "bt";
        p.status = Pretend.status(false, true);
        later(3100);
        check(!wifiIsOn(), "the same network as at the press is still the hotspot's: Wi-Fi off");
    }

    /** The tablet fell onto another network (the home router) after the hotspot went away: that network is not ours to cut. */
    @Test
    public void hotspotOffLeavesAnotherNetworkAlone() throws Exception {
        Pretend p = onTheHotspot();
        wifiIs(true);
        Network hotspot = addWifiNetwork(100);
        MainActivity a = tablet();
        hotspotOffYes(a, "Hotspot off");
        dropNetwork(hotspot);
        addWifiNetwork(101); // the home router
        p.via = "bt";
        p.status = Pretend.status(false, true);
        later(3100);
        check(wifiIsOn(), "the tablet is on another network: Wi-Fi stays on");
        check(nothingWasOpened(a), "no panel either");
        mustShow(a, "The hotspot is off. The tablet's Wi-Fi was left on: the tablet is on another network.");
        shot(a, "state-home-wifi-left-on");
    }

    /** Hotspot also on, but the tablet is on the home router (the phone is reached over Bluetooth): Hotspot off must not cut the router. */
    @Test
    public void hotspotOffWhileOnTheRouterLeavesIt() throws Exception {
        Pretend p = new Pretend();
        p.via = "bt";
        p.status = Pretend.status(true, true);
        p.actReply = "{\"ok\":true,\"out\":\"The hotspot is off.\"}";
        p.install();
        linkProved();
        noNetworks();
        wifiIs(true);
        addWifiNetwork(101); // the home router
        MainActivity a = tablet();
        settle();
        press(a, "Hotspot off");
        settle();
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        check(d != null && d.isShowing(), "the question is open");
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        settle();
        check(wifiIsOn(), "the router keeps its Wi-Fi");
        check(nothingWasOpened(a), "no panel");
        mustShow(a, "The hotspot is off. The tablet's Wi-Fi was left on: the tablet is on another network.");
    }

    /** Standby switches the hotspot off with the screen: the tablet's Wi-Fi goes off like after Hotspot off. */
    @Test
    public void standbySwitchesTheWifiOffToo() throws Exception {
        Pretend p = onTheHotspot();
        wifiIs(true);
        Network hotspot = addWifiNetwork(100);
        MainActivity a = tablet();
        hotspotOffYes(a, "Standby");
        dropNetwork(hotspot);
        p.via = "bt";
        p.status = Pretend.status(false, false);
        later(3100);
        check(!wifiIsOn(), "the tablet's Wi-Fi is off after Standby");
        mustShow(a, "The tablet's Wi-Fi is off.");
    }

    /** The screen is left before the phone has confirmed: nothing is known, so the tablet's Wi-Fi is not touched. */
    @Test
    public void leavingTheScreenConfirmsNothing() throws Exception {
        TabletWifi.refusedForTest = false;
        Pretend p = onTheHotspot();
        wifiIs(true);
        addWifiNetwork(100);
        MainActivity a = tablet();
        hotspotOffYes(a, "Hotspot off");
        a.openTab(Tab.SPEED);
        settle();
        p.via = "bt";
        p.status = Pretend.status(false, true);
        later(3100);
        a.openTab(Tab.HOME);
        later(3100);
        check(wifiIsOn(), "nobody confirmed the switch: Wi-Fi stays on");
        check(nothingWasOpened(a), "no panel");
        mustNotShow(a, "The tablet's Wi-Fi is off");
    }

    /** The phone never confirmed (its status still says the hotspot is on): the follow-up gives up, and the Wi-Fi stays. */
    @Test
    public void aGivenUpFollowUpLeavesTheWifiAlone() throws Exception {
        onTheHotspot();
        wifiIs(true);
        addWifiNetwork(100);
        MainActivity a = tablet();
        hotspotOffYes(a, "Hotspot off");
        for (int i = 0; i < 14; i++) { // 14 x 3.1 s: past the 40 s the follow-up waits, with the phone still saying the hotspot is on
            later(3100);
        }
        check(wifiIsOn(), "never confirmed: Wi-Fi stays on");
        mustNotShow(a, "The tablet's Wi-Fi is off");
    }

    // ------------------------------------------------------------------------------------------------ the card, the meter, Settings

    /** The hotspot is on but the tablet's Wi-Fi is off: the card says why the tablet has not joined, and its button gets it there. */
    @Test
    public void theCardWhenTheHotspotIsOnAndTheTabletsWifiIsOff() throws Exception {
        likeTheTablet();
        Pretend p = new Pretend();
        p.via = "bt";
        p.status = Pretend.status(true, true);
        p.install();
        linkProved();
        noNetworks();
        wifiIs(false);
        MainActivity a = tablet();
        settle();
        mustShow(a, "The hotspot is on, but the tablet's Wi-Fi is off");
        mustNotShow(a, "joins the phone's hotspot by itself");
        // (the meter "Tablet Wi-Fi to phone: Off" is drawn, not a text view: look at the picture)
        shot(a, "state-home-wifi-off-card");
        press(a, "Switch Wi-Fi on");
        settle();
        check(settingsWereOpened(a), "Android's Wi-Fi settings were opened");
        mustShow(a, "Joining the phone's hotspot");
        mustShow(a, "Phone: its hotspot is on.");
        PreviewTest.lastTablet.pause();
        joinedTheHotspot(p, 100);
        later(1100);
        check(settingsWereClosed(), "and closed at the join: " + HotspotJoin.last);
        check(!p.asked("/act?name=hotspot_on"), "nothing is asked of the phone");
    }

    /** The same card where the app is allowed to switch and to look: Wi-Fi comes on, no screen. */
    @Test
    public void theCardsButtonSwitchesTheWifiOnWhereAndroidAllows() throws Exception {
        looksAllowed();
        Pretend p = new Pretend();
        p.via = "bt";
        p.status = Pretend.status(true, true);
        p.install();
        linkProved();
        noNetworks();
        wifiIs(false);
        MainActivity a = tablet();
        settle();
        press(a, "Switch Wi-Fi on");
        settle();
        check(wifiIsOn(), "the tablet's Wi-Fi is on");
        check(nothingWasOpened(a), "no screen was needed");
        mustShow(a, "Tablet: looking for the hotspot…");
    }

    /** The card's button works while a switch is on its way: the connection that carries it stays open behind Android's settings. */
    @Test
    public void theCardsButtonWorksWhileASwitchIsOnItsWay() throws Exception {
        likeTheTablet();
        Pretend p = new Pretend();
        p.via = "bt";
        p.status = Pretend.status(true, true);
        p.install();
        linkProved();
        noNetworks();
        wifiIs(false);
        MainActivity a = tablet();
        settle();
        press(a, "Standby");
        settle();
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        check(d != null && d.isShowing(), "the question is open");
        p.btDelayMs = 1500;
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        press(a, "Switch Wi-Fi on");
        settle();
        check(settingsWereOpened(a), "Android's Wi-Fi settings were opened");
        PreviewTest.lastTablet.pause();
        Thread.sleep(1500);
        settle();
        check(p.asked("/act?name=standby"), "Standby got through");
        check(a.join.covers(), "behind the settings LinkMeter is still at work");
    }

    /** The phone cannot be reached at all and the tablet's Wi-Fi is off: the card leads with "Switch Wi-Fi on" (it had only "Ask again"). */
    @Test
    public void theCardOffersTheWifiSwitchWhenThePhoneCannotBeReached() throws Exception {
        likeTheTablet();
        Pretend p = new Pretend();
        p.via = "bt";
        p.btFails = true;
        p.install();
        linkProved();
        noNetworks();
        wifiIs(false);
        MainActivity a = tablet();
        settle();
        mustShow(a, "The tablet's Wi-Fi is off");
        mustShow(a, "and the phone did not answer over Bluetooth either");
        mustNotShow(a, "Can't reach the phone");
        check(PreviewTest.findButton(a.getWindow().getDecorView(), "Hotspot on").isEnabled(), "the hotspot can still be asked for: the press calls the phone again");
        shot(a, "state-home-wifi-off-unreached");
        press(a, "Switch Wi-Fi on");
        settle();
        check(settingsWereOpened(a), "Android's Wi-Fi settings were opened");
    }

    /** Wi-Fi on but the hotspot not joined: the card's text sends the user to Wi-Fi settings, and its second button opens them. */
    @Test
    public void theNotJoinedCardOpensWifiSettings() throws Exception {
        likeTheTablet();
        Pretend p = new Pretend();
        p.via = "bt";
        p.status = Pretend.status(true, true);
        p.install();
        linkProved();
        noNetworks();
        wifiIs(true);
        MainActivity a = tablet();
        settle();
        mustShow(a, "The hotspot is on, the tablet has not joined it yet");
        press(a, "Wi-Fi settings");
        settle();
        check(settingsWereOpened(a), "Android's Wi-Fi settings were opened");
    }

    /** On a network that is not the phone's, Wi-Fi settings asked for by hand stay open until the tablet is on ANOTHER one. */
    @Test
    public void settingsAskedForOnAnotherNetworkStayOpen() throws Exception {
        likeTheTablet();
        Pretend p = new Pretend();
        p.via = "bt";
        p.status = Pretend.status(true, true);
        p.install();
        linkProved();
        noNetworks();
        wifiIs(true);
        Network router = addWifiNetwork(101);
        MainActivity a = tablet();
        settle();
        press(a, "Wi-Fi settings");
        settle();
        check(settingsWereOpened(a), "opened");
        PreviewTest.lastTablet.pause();
        later(1100);
        later(1100);
        check(a.join.active() && !settingsWereClosed(), "still on the router: not closed under the user");
        dropNetwork(router);
        joinedTheHotspot(p, 100);
        later(1100);
        check(record("joined after") && settingsWereClosed(), HotspotJoin.last);
    }

    /**
     * Your own press wins: Hotspot off waits to switch the Wi-Fi off until the phone confirms; if you switch the Wi-Fi on meanwhile
     * with the card's button, the confirmation does not switch it off again behind your back.
     */
    @Test
    public void yourOwnWifiPressWinsOverAPendingWifiOff() throws Exception {
        likeTheTablet();
        Pretend p = onTheHotspot();
        wifiIs(true);
        Network hotspot = addWifiNetwork(100);
        MainActivity a = tablet();
        hotspotOffYes(a, "Hotspot off"); // Sent: the Wi-Fi off waits for the phone's confirmation
        // the tablet left the hotspot and its Wi-Fi was switched off by hand; the phone answers over Bluetooth, its hotspot still on
        dropNetwork(hotspot);
        noNetworks();
        wifiIs(false);
        p.via = "bt";
        later(3100);
        mustShow(a, "The hotspot is on, but the tablet's Wi-Fi is off");
        press(a, "Switch Wi-Fi on");
        settle();
        check(settingsWereOpened(a), "your press opened Android's Wi-Fi settings");
        wifiIs(true); // you switched it on there
        p.status = Pretend.status(false, true); // only now does the phone's status show the hotspot off: Hotspot off is confirmed
        later(3100);
        mustShow(a, "The hotspot is off.");
        check(nothingWasOpened(a), "the confirmation of Hotspot off does not open anything to take your Wi-Fi away again");
        check(wifiIsOn(), "your Wi-Fi stays on");
    }

    /** With the Wi-Fi on but not joined the old card stays (the tablet really does join by itself then). */
    @Test
    public void theUsualCardWhenTheWifiIsOn() throws Exception {
        Pretend p = new Pretend();
        p.via = "bt";
        p.status = Pretend.status(true, true);
        p.install();
        linkProved();
        noNetworks();
        wifiIs(true);
        MainActivity a = tablet();
        settle();
        mustShow(a, "The hotspot is on, the tablet has not joined it yet");
        mustNotShow(a, "Wi-Fi is off");
    }

    /** The switch in Settings: on by default, and what it stores. */
    @Test
    public void theSettingsSwitch() throws Exception {
        Pretend p = new Pretend();
        p.install();
        linkProved();
        MainActivity a = tablet();
        a.openTab(Tab.SETTINGS);
        settle();
        TextView title = textContaining(a.getWindow().getDecorView(), "Switch the tablet's Wi-Fi with the hotspot");
        check(title != null, "the switch is in Settings");
        check(Cfg.wifiFollow(app()), "on by default");
        shot(a, "state-settings-wifi-follow");
        ((View) title.getParent().getParent()).performClick(); // the whole line is the switch
        check(!Cfg.wifiFollow(app()), "the tap switched it off");
        ((View) title.getParent().getParent()).performClick();
        check(Cfg.wifiFollow(app()), "and on again");
    }

    // ------------------------------------------------------------------------------------------------ edges found by reading the code

    /**
     * "Sent" is not a result. Hotspot off over the hotspot is answered "Sent" (the phone acts afterwards); if the Home screen is
     * already left when that answer arrives, nobody looks for the result, so the tablet's Wi-Fi must not be touched.
     */
    @Test
    public void aSentAnswerAfterTheScreenWasLeftConfirmsNothing() throws Exception {
        Pretend p = onTheHotspot();
        wifiIs(true);
        addWifiNetwork(100);
        MainActivity a = tablet();
        settle();
        press(a, "Hotspot off");
        settle();
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        check(d != null && d.isShowing(), "the question is open");
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        a.openTab(Tab.SPEED); // the screen is left at once: the phone's "Sent" arrives after that
        settle();
        p.via = "bt";
        p.status = Pretend.status(false, true);
        later(3100);
        a.openTab(Tab.HOME);
        later(3100);
        check(wifiIsOn(), "only \"Sent\" arrived, nobody confirmed it: the Wi-Fi stays on");
        check(nothingWasOpened(a), "no panel");
        mustNotShow(a, "The tablet's Wi-Fi is off");
    }

    // ------------------------------------------------------------------------------------------------ the report of 2026-11-12

    /** A phone in airplane mode (after the deep Hotspot off), reached over Bluetooth, with the tablet's Wi-Fi off. */
    static Pretend asleepOverBluetooth() {
        Pretend p = new Pretend();
        p.via = "bt";
        p.status = Pretend.status(false, false).replace("\"air\":false", "\"air\":true");
        p.actReply = LATER;
        p.install();
        linkProved();
        noNetworks();
        wifiIs(false);
        return p;
    }

    /** With the Wi-Fi on the card is the usual one: no Wi-Fi switch, the phone's trouble as before. */
    @Test
    public void theUnreachedCardIsTheUsualOneWithTheWifiOn() throws Exception {
        Pretend p = new Pretend();
        p.via = "bt";
        p.btFails = true;
        p.install();
        linkProved();
        noNetworks();
        wifiIs(true);
        MainActivity a = tablet();
        settle();
        mustShow(a, "Can't reach the phone");
        mustNotShow(a, "The tablet's Wi-Fi is off");
        check(PreviewTest.findButton(a.getWindow().getDecorView(), "Switch Wi-Fi on") == null, "no Wi-Fi switch on the card");
    }

    // ------------------------------------------------------------------------------------------------ the fresh review of v0.2.362

    /**
     * R2, R3: the phone was not reached at first; the card's "Switch Wi-Fi on", then back with the Wi-Fi on. The phone is asked at once, and when it
     * says that its hotspot is off, the card offers to turn it on instead of looking for it for two minutes.
     */
    @Test
    public void backFromTheSettingsThePhoneIsAskedAtOnce() throws Exception {
        likeTheTablet();
        Pretend p = hotspotOffOverBluetooth();
        p.btFails = true;
        wifiIs(false);
        MainActivity a = tablet();
        settle();
        press(a, "Switch Wi-Fi on");
        settle();
        check(settingsWereOpened(a), "opened");
        PreviewTest.lastTablet.pause();
        wifiIs(true);
        p.btFails = false; // the phone can be reached again; its hotspot is off
        later(2000);
        int before = p.btCalls.get();
        PreviewTest.lastTablet.resume();
        settle();
        check(p.btCalls.get() > before, "asked at once");
        check(!a.join.active(), "nobody looks for a hotspot that is off: " + HotspotJoin.last);
        mustShow(a, "The phone's hotspot is off");
        check(PreviewTest.findButton(a.getWindow().getDecorView(), "Turn the hotspot on").isEnabled(), "and it can be turned on");
        press(a, "Turn the hotspot on");
        settle();
        check(a.join.active(), "\"Hotspot on\" itself looks, whatever the phone's last status said");
        PreviewTest.lastTablet.pause();
        later(1100);
        PreviewTest.lastTablet.resume(); // back from the settings again, before the tablet has joined
        settle();
        check(!a.join.covers(), "LinkMeter is in front");
        later(3100);
        check(a.join.active(), "and it is not ended by a status that still says off: " + HotspotJoin.last);
    }

    /**
     * R2: the tablet is on the phone's hotspot already; Wi-Fi settings that did not come up must not leave two minutes of looking behind (settings that did,
     * and Back: {@link #backOnTheSameNetworkNothingIsLookedFor}).
     */
    @Test
    public void onTheHotspotAlreadyTheLookingEndsWithTheAnswer() throws Exception {
        likeTheTablet();
        TabletWifi.assumeShownForTest = false;
        Pretend p = new Pretend();
        p.via = "bt";
        p.status = Pretend.status(true, true);
        p.install();
        linkProved();
        noNetworks();
        wifiIs(true);
        addWifiNetwork(100);
        MainActivity a = tablet();
        settle();
        press(a, "Wi-Fi settings");
        settle();
        later(JoinRules.PAGE_MS + 100);
        later(TabletWifi.SHOW_FIRST_MS + 100);
        later(TabletWifi.SHOW_NEXT_MS + 100);
        later(TabletWifi.SHOW_NEXT_MS + 100);
        p.via = "wifi"; // the phone answers over its hotspot
        for (int i = 0; i < 25 && a.join.active(); i++) {
            later(3100);
        }
        check(!a.join.active() && !record("time after"), "over with the phone's first answer: " + HotspotJoin.last);
        mustNotShow(a, "Joining the phone's hotspot");
    }

    /** R2: the hotspot came on, the tablet still looks, and "Hotspot off" is pressed. */
    @Test
    public void hotspotOffEndsTheLooking() throws Exception {
        looksAllowed();
        likeTheTablet();
        Pretend p = hotspotOffOverBluetooth();
        wifiIs(true);
        MainActivity a = tablet();
        settle();
        p.actReply = "{\"ok\":true,\"out\":\"The hotspot is on.\"}";
        p.status = Pretend.status(true, true);
        press(a, "Turn the hotspot on");
        settle();
        check(a.join.active() && a.join.phoneIsOn(), "the tablet looks for it");
        p.actReply = "{\"ok\":true,\"out\":\"The hotspot is off.\"}";
        press(a, "Hotspot off");
        settle();
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        p.status = Pretend.status(false, true);
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        settle();
        check(!a.join.active(), "nothing to look for: " + HotspotJoin.last);
        mustNotShow(a, "Phone: its hotspot is on.");
        mustShow(a, "The phone's hotspot is off");
    }

    /** R4: another saved network was joined first. The tablet does not claim to be on the phone's hotspot. */
    @Test
    public void anotherNetworkIsNotCalledTheHotspot() throws Exception {
        likeTheTablet();
        asleepOverBluetooth();
        MainActivity a = tablet();
        settle();
        press(a, "Turn the hotspot on");
        settle();
        PreviewTest.lastTablet.pause();
        wifiIs(true);
        addWifiNetwork(101); // a router; the phone is still reached over Bluetooth only
        later(1100);
        PreviewTest.lastTablet.resume();
        settle();
        mustNotShow(a, "on the hotspot.");
        mustShow(a, "Tablet: on Wi-Fi, asking the phone over it.");
    }

    /** R5: the phone did it, only its answer was lost: the tablet goes on looking, and finds it. */
    @Test
    public void aLostAnswerIsNotARefusal() throws Exception {
        likeTheTablet();
        final Pretend p = hotspotOffOverBluetooth();
        wifiIs(false);
        MainActivity a = tablet();
        settle();
        Call.reach = new Reach(new Reach.Wifi() {
            @Override
            public boolean known() {
                return p.via.equals("wifi");
            }

            @Override
            public Client.Resp call(String m, String t, int r) {
                return p.answer(t);
            }
        }, new Reach.Bluetooth() {
            @Override
            public boolean ready() {
                return true;
            }

            @Override
            public Client.Resp call(String m, String t, int r, boolean pressed) throws java.io.IOException {
                Client.Resp said = p.answer(t);
                if (t.startsWith("/act")) {
                    p.status = Pretend.status(true, true); // the phone has done it
                    throw new java.io.IOException("the Bluetooth connection was lost while asking (" + Reach.MAY_BE_DONE + ": look at the status)");
                }
                return said;
            }
        }, android.os.SystemClock::elapsedRealtime);
        press(a, "Turn the hotspot on");
        settle();
        check(settingsWereOpened(a), "opened");
        PreviewTest.lastTablet.pause();
        wifiIs(true);
        settle();
        check(CLOSED.isEmpty() && a.join.active(), "the settings stay open: " + HotspotJoin.last);
        later(4100);
        check(a.join.phoneIsOn(), "the status shows that the hotspot is on");
        joinedTheHotspot(p, 100);
        later(1100);
        check(record("joined after") && settingsWereClosed(), "and the tablet joined it: " + HotspotJoin.last);
    }

    // ------------------------------------------------------------------------------------------------ the recheck of the fixes

    /** The usual Hotspot off (the phone goes to sleep with it) is only answered "Sent": the looking ends with that answer, not two minutes later. */
    @Test
    public void theDeepHotspotOffEndsTheLookingToo() throws Exception {
        looksAllowed();
        likeTheTablet();
        Pretend p = hotspotOffOverBluetooth();
        p.status = DeepSleepPreviewTest.status(false, true, false, Boolean.FALSE, true);
        wifiIs(true);
        MainActivity a = tablet();
        settle();
        p.actReply = "{\"ok\":true,\"out\":\"The hotspot is on.\"}";
        p.status = DeepSleepPreviewTest.status(true, true, false, Boolean.FALSE, true);
        press(a, "Turn the hotspot on");
        settle();
        check(a.join.active() && a.join.phoneIsOn(), "the tablet looks for it");
        p.actReply = LATER;
        press(a, "Hotspot off");
        settle();
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        settle();
        check(p.asked("/act?name=hotspot_off_deep"), "asked");
        check(!a.join.active(), "nothing to look for: " + HotspotJoin.last);
        mustNotShow(a, "Phone: its hotspot is on.");
    }

    /** Hotspot off is asked about while the tablet still looks: the settings do not come up over the question, nor after it was cancelled. */
    @Test
    public void noSettingsOpenOverTheHotspotOffQuestion() throws Exception {
        looksAllowed();
        likeTheTablet();
        Pretend p = hotspotOffOverBluetooth();
        wifiIs(true);
        MainActivity a = tablet();
        settle();
        p.actReply = "{\"ok\":true,\"out\":\"The hotspot is on.\"}";
        p.status = Pretend.status(true, true);
        press(a, "Turn the hotspot on");
        settle();
        later(2000);
        check(a.join.active() && a.join.phoneIsOn(), "the tablet looks for it");
        press(a, "Hotspot off");
        settle();
        check(ShadowAlertDialog.getLatestAlertDialog().isShowing(), "the question");
        for (int i = 0; i < 20; i++) {
            later(1000);
        }
        check(nothingWasOpened(a), "nothing over it: " + HotspotJoin.last);
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        settle();
        check(nothingWasOpened(a), "nothing after it: " + HotspotJoin.last);
    }

    /** On the hotspot, but the phone answers over Bluetooth only: back from the Wi-Fi settings on the same network, nothing is looked for. */
    @Test
    public void backOnTheSameNetworkNothingIsLookedFor() throws Exception {
        likeTheTablet();
        Pretend p = new Pretend();
        p.via = "bt";
        p.status = Pretend.status(true, true);
        p.install();
        linkProved();
        noNetworks();
        wifiIs(true);
        addWifiNetwork(100);
        MainActivity a = tablet();
        settle();
        press(a, "Wi-Fi settings");
        settle();
        PreviewTest.lastTablet.pause();
        later(1100);
        PreviewTest.lastTablet.resume();
        settle();
        check(!a.join.active(), "over: " + HotspotJoin.last);
        mustNotShow(a, "Joining the phone's hotspot");
    }
}
