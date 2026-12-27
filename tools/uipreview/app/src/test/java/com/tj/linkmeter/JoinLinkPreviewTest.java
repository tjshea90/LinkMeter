package com.tj.linkmeter;

import static com.tj.linkmeter.PreviewTest.later;
import static com.tj.linkmeter.PreviewTest.linkProved;
import static com.tj.linkmeter.PreviewTest.press;
import static com.tj.linkmeter.PreviewTest.settle;
import static com.tj.linkmeter.PreviewTest.tablet;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.wifi.WifiManager;
import android.os.PowerManager;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Collections;
import java.util.UUID;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;

/**
 * Review R1 of v0.2.363: LinkMeter left behind Android's Wi-Fi settings goes on looking for the hotspot, and ends that minutes later. A job of the
 * Launcher (pocket return) or of TikLive (its wake) that is on the Bluetooth link at that moment must not lose it. The REAL Home, BtLink, LinkClient,
 * LinkServer, PocketJob and TikLiveWakeJob; only the radio is a loopback socket.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 29, qualifiers = "w565dp-h916dp-port-170dpi", shadows = {JoinLinkPreviewTest.Dev.class, JoinLinkPreviewTest.Sock.class})
public class JoinLinkPreviewTest {
    static int port;
    static final long T0 = System.currentTimeMillis();

    static void log(String s) {
        System.out.println(String.format("%6.1f s  %s", (System.currentTimeMillis() - T0) / 1000f, s));
    }

    @Implements(BluetoothDevice.class)
    public static class Dev extends org.robolectric.shadows.ShadowBluetoothDevice {
        @Implementation
        protected BluetoothSocket createInsecureRfcommSocketToServiceRecord(UUID u) {
            return Shadow.newInstanceOf(BluetoothSocket.class);
        }
    }

    @Implements(BluetoothSocket.class)
    public static class Sock {
        Socket s;

        @Implementation
        protected void connect() throws IOException {
            s = new Socket(InetAddress.getLoopbackAddress(), port);
        }

        @Implementation
        protected InputStream getInputStream() throws IOException {
            return s.getInputStream();
        }

        @Implementation
        protected OutputStream getOutputStream() throws IOException {
            return s.getOutputStream();
        }

        @Implementation
        protected void close() throws IOException {
            if (s != null && !s.isClosed()) {
                StackTraceElement[] t = new Throwable().getStackTrace();
                StringBuilder by = new StringBuilder();
                for (StackTraceElement e : t) {
                    if (e.getClassName().contains("linkmeter") && !e.getClassName().contains("Preview")) {
                        by.append(e.getClassName().replace("com.tj.linkmeter.", "")).append('.').append(e.getMethodName()).append(" < ");
                    }
                }
                log("TABLET closes the Bluetooth connection: " + by + " thread " + Thread.currentThread().getName());
                s.close();
            }
        }
    }

    static volatile String status;

    /** The pretend phone's end: the app's own LinkServer, with a phone that takes its time as a real one does. */
    static void phone(Context c) throws Exception {
        final ServerSocket ss = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        port = ss.getLocalPort();
        final String token = Cfg.token(c);
        Thread t = new Thread(() -> {
            while (true) {
                final Socket s;
                try {
                    s = ss.accept();
                } catch (IOException e) {
                    return;
                }
                new Thread(() -> {
                    try {
                        LinkServer.serve(s.getInputStream(), s.getOutputStream(), LinkAuth.newNonce(), () -> Collections.singleton(token), (r, out) -> {
                            String name = r.q("name");
                            long ms = r.path.equals("/s") ? 150 : name.equals("phone_tidy") ? 4000 : name.equals("wifi_off") ? 2500 : name.equals("tiklive_wake") ? 3500 : name.equals("eco_auto_on") ? 1500 : 200;
                            if (!r.path.equals("/s")) {
                                log("PHONE gets " + r.path + " " + name);
                            }
                            try {
                                Thread.sleep(ms);
                            } catch (InterruptedException e) {
                                return;
                            }
                            if (r.path.equals("/s")) {
                                Http.json(out, 200, status);
                            } else if (name.equals("hotspot_on")) {
                                status = PreviewTest.Pretend.status(true, false);
                                Http.json(out, 200, "{\"ok\":true,\"later\":true,\"out\":\"Sent. The phone will do it in a moment.\"}");
                            } else if (name.equals("hotspot_off_deep")) {
                                Http.json(out, 200, "{\"ok\":true,\"later\":true,\"out\":\"Sent. The phone will do it in a moment.\"}");
                                status = PreviewTest.Pretend.status(false, false).replace("\"air\":false", "\"air\":true,\"psm\":true,\"dres\":\"The hotspot is off. Airplane mode is on.\"");
                                log("PHONE goes to sleep");
                            } else {
                                Http.json(out, 200, "{\"ok\":true,\"out\":\"" + name + " done.\"}");
                            }
                        }, new LinkServer.Watch() {
                            @Override public void waiting(long ms) { }
                            @Override public void working() { }
                        });
                    } catch (IOException e) {
                        // over
                    }
                }).start();
            }
        });
        t.setDaemon(true);
        t.start();
    }

    @Test
    public void thePocketReturnAfterAHotspotPress() throws Exception {
        TabletWifi.refusedForTest = true;
        TabletWifi.assumeShownForTest = true;
        Context c = RuntimeEnvironment.getApplication();
        Cfg.setMode(c, Cfg.TABLET);
        Shadows.shadowOf((ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE)).clearAllNetworks();
        ((WifiManager) c.getSystemService(Context.WIFI_SERVICE)).setWifiEnabled(false);
        BluetoothAdapter.getDefaultAdapter().enable();
        Call.reach = null; // the app's own Reach, with the real BtLink
        status = PreviewTest.Pretend.status(false, false).replace("\"air\":false", "\"air\":true");
        phone(c);
        linkProved();
        MainActivity a = tablet();
        settle();
        settle();
        log("Home is up");
        press(a, "Turn the hotspot on");
        settle();
        settle();
        log("pressed; Android's Wi-Fi screen covers LinkMeter");
        PreviewTest.lastTablet.pause();
        settle();
        later(1100);
        log("the user presses Home, then the Launcher's Back to custom tile: pocket return");
        PocketJob.start(c);
        settle();
        PowerManager pm = c.getSystemService(PowerManager.class);
        Shadows.shadowOf(pm).turnScreenOn(false);
        log("the tablet's screen goes dark");
        later(1100);
        later(2600);
        for (int i = 0; i < 60; i++) {
            PocketJob.Snapshot s = PocketJob.snapshot(c);
            if (s.state == PocketRules.State.DONE || s.state == PocketRules.State.FAILED) {
                break;
            }
            Thread.sleep(500);
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
        }
        PocketJob.Snapshot s = PocketJob.snapshot(c);
        log("POCKET RETURN: " + s.state + "  sent=" + s.sent + "  " + s.text);
        WifiFollowPreviewTest.check(HotspotJoin.last.contains("screen off after"), "the looking ended meanwhile: " + HotspotJoin.last);
        WifiFollowPreviewTest.check(s.state == PocketRules.State.DONE, "the pocket return kept its link: " + s.text);
        Shadows.shadowOf(pm).turnScreenOn(true);
        TabletWifi.refusedForTest = false;
        TabletWifi.assumeShownForTest = false;
        Call.reach = null;
    }

    /** Hotspot on, the Wi-Fi switched on in Android's settings, Home, TikLive: its wake job is on the link when the tablet joins. */
    @Test
    public void theTikLiveWakeWhileTheTabletJoins() throws Exception {
        TabletWifi.refusedForTest = true;
        TabletWifi.assumeShownForTest = true;
        Context c = RuntimeEnvironment.getApplication();
        Cfg.setMode(c, Cfg.TABLET);
        Shadows.shadowOf((ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE)).clearAllNetworks();
        ((WifiManager) c.getSystemService(Context.WIFI_SERVICE)).setWifiEnabled(false);
        BluetoothAdapter.getDefaultAdapter().enable();
        Call.reach = null;
        status = PreviewTest.Pretend.status(false, false).replace("\"air\":false", "\"air\":true,\"airlm\":true");
        phone(c);
        linkProved();
        MainActivity a = tablet();
        settle();
        settle();
        press(a, "Turn the hotspot on");
        settle();
        settle();
        log("pressed; Android's Wi-Fi screen covers LinkMeter");
        PreviewTest.lastTablet.pause();
        ((WifiManager) c.getSystemService(Context.WIFI_SERVICE)).setWifiEnabled(true);
        later(1100);
        log("the user presses Home and opens TikLive, which asks for its helper");
        TikLiveWakeJob.start(c);
        settle();
        WifiFollowPreviewTest.addWifiNetwork(100);
        log("the tablet has joined the hotspot");
        later(1100);
        later(2600);
        for (int i = 0; i < 60; i++) {
            String s = TikLiveWakeJob.snapshot()[0];
            if (s.equals("DONE") || s.equals("FAILED")) {
                break;
            }
            Thread.sleep(500);
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
        }
        // the job ends before the next test begins: they share the one Bluetooth connection of the process
        for (int i = 0; i < 400 && !jobIsOver(); i++) {
            Thread.sleep(250);
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(1000));
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
        }
        WifiFollowPreviewTest.check(jobIsOver(), "the job is over");
        log("TIKLIVE WAKE: " + TikLiveWakeJob.snapshot()[0] + "  " + TikLiveWakeJob.snapshot()[1]);
        WifiFollowPreviewTest.check(HotspotJoin.last.contains("joined after"), "the looking ended meanwhile: " + HotspotJoin.last);
        WifiFollowPreviewTest.check(!TikLiveWakeJob.snapshot()[1].contains("closed on this tablet"), "the wake kept its link: " + TikLiveWakeJob.snapshot()[1]);
        TabletWifi.refusedForTest = false;
        TabletWifi.assumeShownForTest = false;
        Call.reach = null;
    }

    private static boolean jobIsOver() {
        return Thread.getAllStackTraces().keySet().stream().noneMatch(t -> t.getName().equals("linkmeter-tiklive"));
    }
}
