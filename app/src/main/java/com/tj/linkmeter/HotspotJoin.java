package com.tj.linkmeter;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.wifi.WifiManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.widget.Toast;

/**
 * Tablet only (round 72). Gets the tablet onto the phone's hotspot from the moment "Hotspot on" is pressed, as {@link JoinRules} decides: its
 * Wi-Fi on, and somebody looking for networks all the time until it has joined; then everything stops at once. Beside the phone's half (the
 * request and its follow-up, {@link HomeTab}), not after it.
 *
 * <p>With Android's Wi-Fi settings open LinkMeter is out of sight but still at work: {@link #covers} says so, and {@link MainActivity} then
 * leaves Home running and the Bluetooth connection open (the request to the phone may still be on it) until the looking is over.
 *
 * <p>UI thread only. One looking at a time; {@link #start} while one runs begins anew.
 */
final class HotspotJoin {
    /** What the last press came to, with its times, for the Information box (Screen tab): the one way to see on the real tablet where time goes. */
    static volatile String last = "";

    /** The screen that shows the looking. */
    interface Host {
        /** Something it shows has changed. */
        void joinChanged();

        /** The looking is over ({@link #active} is false now). */
        void joinEnded(JoinRules.End why);
    }

    private final MainActivity act;
    private final Host host;

    private boolean active;
    private int gen;
    private long since;
    /** The Wi-Fi network the tablet was on at the press, if any (the settings can be asked for then too): being on it still is no news. */
    private long networkBefore = TabletWifiRules.NO_NETWORK;
    private long phoneOnAt = -1;
    private int looks;
    private long lastLookAt;
    /** The first look asked after the phone said that its hotspot is on, or -1. */
    private long lookedSinceOnAt = -1;
    /** Android refused a look that LinkMeter asked for: none is asked again for this press. */
    private boolean refusedLook;
    /** Android's Wi-Fi settings, opened from here, are (or are just coming) in front of LinkMeter. */
    private boolean covers;
    /** They may be opened for this press (the user's setting), and have not been yet. */
    private boolean mayOpen;
    /** They were opened so that LinkMeter can close them again ({@link MainActivity#REQ_JOIN}). */
    private boolean ours;
    /** What the card showed last (the Wi-Fi's state, whether the settings are offered): a tick repaints only when that changed. */
    private String painted = "";

    HotspotJoin(MainActivity act, Host host) {
        this.act = act;
        this.host = host;
    }

    boolean active() {
        return active;
    }

    /** Is LinkMeter out of sight only because Android's Wi-Fi settings, opened from here, are in front of it? */
    boolean covers() {
        return active && covers;
    }

    /** Has the phone said that its hotspot is on since the press? */
    boolean phoneIsOn() {
        return phoneOnAt >= 0;
    }

    boolean offersPage() {
        return active && JoinRules.offersPage(covers, !refusedLook && canLook(act), SystemClock.elapsedRealtime() - since);
    }

    String tabletLine() {
        return JoinRules.tabletLine(TabletWifi.on(act), covers);
    }

    /**
     * "Hotspot on" was pressed (or the tablet's Wi-Fi is wanted for a hotspot that is on already: phoneOn). follow: the tablet's Wi-Fi may be
     * switched with the hotspot (the user's setting). askPage: Android's Wi-Fi settings are what the user asked for, whatever else would do.
     */
    void start(final boolean follow, boolean phoneOn, final boolean askPage) {
        final int g = ++gen;
        active = true;
        covers = false;
        ours = false;
        mayOpen = follow;
        refusedLook = false;
        looks = 0;
        painted = "";
        since = SystemClock.elapsedRealtime();
        lastLookAt = since;
        lookedSinceOnAt = -1;
        networkBefore = TabletWifi.network(act);
        phoneOnAt = phoneOn ? since : -1;
        last = "the tablet's Wi-Fi " + (Boolean.TRUE.equals(TabletWifi.on(act)) ? "on" : "off") + " at the press" + (phoneOn ? ", the phone's hotspot on" : "");
        if (follow && Boolean.FALSE.equals(TabletWifi.on(act))) {
            final Context app = act.getApplicationContext();
            new Thread(() -> {
                TabletWifi.onQuietly(app); // the ways that need no screen (Android 10 refuses them at once unless Shizuku runs on the tablet)
                act.ui.post(() -> go(g, true, askPage));
            }, "linkmeter-wifi").start();
        } else {
            go(g, follow, askPage);
        }
    }

    private void go(int g, boolean follow, boolean askPage) {
        if (!active || g != gen) {
            return;
        }
        if (askPage) {
            openPage(g);
        } else {
            switch (JoinRules.how(follow, TabletWifi.on(act), Net.wifi(act) != null, canLook(act))) {
                case PAGE:
                    openPage(g);
                    break;
                case QUIET:
                    break;
                default:
                    end(JoinRules.End.NOTHING);
                    return;
            }
        }
        if (active && g == gen) {
            changed();
            tickLater(g);
        }
    }

    /** The phone's status (or its answer) says the hotspot is on: that is the moment to look. */
    void phoneOn() {
        if (active && phoneOnAt < 0) {
            phoneOnAt = SystemClock.elapsedRealtime();
            log("the phone says on");
            changed();
            look();
        }
    }

    /** Opens Android's Wi-Fi settings again (the card's button), and goes on looking from now. */
    void again(boolean phoneOn) {
        start(true, phoneOn || phoneIsOn(), true);
    }

    /** "Hotspot off" or Standby was pressed: Android's Wi-Fi settings do not open by themselves any more, over its question or before the phone's answer. */
    void noPage() {
        mayOpen = false;
    }

    void stop(JoinRules.End why) {
        if (active) {
            end(why);
        }
    }

    /** LinkMeter is in front again: Android's Wi-Fi settings were left (or never came up). */
    void resumed() {
        if (!active || !covers) {
            return;
        }
        covers = false;
        ours = false;
        log("back in LinkMeter");
        if (Boolean.FALSE.equals(TabletWifi.on(act)) && Net.wifi(act) == null) {
            end(JoinRules.End.WIFI_STILL_OFF);
        } else if (networkBefore != TabletWifiRules.NO_NETWORK && TabletWifi.network(act) == networkBefore) {
            end(JoinRules.End.NOTHING); // still on the network it was on at the press: nothing to look for
        } else {
            changed();
        }
    }

    // ------------------------------------------------------------------------------------------------ Android's Wi-Fi settings

    private void openPage(final int g) {
        mayOpen = false; // once per press: a user who has left them is not sent there again
        if (!act.inFront()) {
            end(JoinRules.End.LEFT); // Android 10 lets an app open a screen only while it is in front, and nobody would see it
            return;
        }
        final int pausesBefore = act.pauseCount();
        covers = true; // before it is started: the pause it causes comes before any answer
        try {
            act.startActivityForResult(new Intent(Settings.ACTION_WIFI_SETTINGS), MainActivity.REQ_JOIN);
            ours = true;
            log("Android's Wi-Fi settings opened");
        } catch (RuntimeException e) {
            otherScreens(g); // no such screen on this Android, or it is not allowed
            return;
        }
        Toast.makeText(act.getApplicationContext(), JoinRules.pageHint(!Boolean.FALSE.equals(TabletWifi.on(act))), Toast.LENGTH_LONG).show();
        if (TabletWifi.assumeShownForTest) {
            return;
        }
        act.ui.postDelayed(() -> {
            if (active && g == gen && covers && act.inFront() && act.pauseCount() == pausesBefore) {
                act.finishActivity(MainActivity.REQ_JOIN); // accepted, but nothing came up: not left behind for later
                ours = false;
                otherScreens(g);
            }
        }, JoinRules.PAGE_MS);
    }

    /** The settings did not come up: Android's small Wi-Fi panels (which LinkMeter cannot close), as before round 72. */
    private void otherScreens(final int g) {
        log("they did not come up, the small panels are tried");
        TabletWifi.showSwitch(act, shown -> {
            if (!active || g != gen) {
                return;
            }
            if (!shown) {
                covers = false;
                Toast.makeText(act.getApplicationContext(), TabletWifiRules.words(TabletWifiRules.Verdict.SWITCH_ON, TabletWifiRules.Way.FAILED),
                        Toast.LENGTH_LONG).show();
                if (Boolean.FALSE.equals(TabletWifi.on(act))) {
                    end(JoinRules.End.WIFI_STILL_OFF);
                } else {
                    changed();
                }
            }
        });
    }

    // ------------------------------------------------------------------------------------------------ looking

    /** Would Android take a look for networks asked by this app? It wants the location permission and location switched on. */
    static boolean canLook(Context c) {
        if (c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        LocationManager lm = c.getSystemService(LocationManager.class);
        return lm != null && lm.isLocationEnabled();
    }

    @SuppressWarnings("deprecation")
    private void look() {
        long now = SystemClock.elapsedRealtime();
        // (Android's Wi-Fi settings look by themselves while they are in front; an app out of sight is not granted a look anyway)
        if (covers || refusedLook || !act.inFront() || !Boolean.TRUE.equals(TabletWifi.on(act))
                || !JoinRules.lookNow(looks, now - lastLookAt, phoneOnAt < 0 ? -1 : now - phoneOnAt, lastLookAt <= phoneOnAt)) {
            return;
        }
        looks++;
        lastLookAt = now;
        if (phoneOnAt >= 0 && lookedSinceOnAt < 0) {
            lookedSinceOnAt = now;
        }
        boolean taken = false;
        try {
            WifiManager wm = (WifiManager) act.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            taken = wm != null && wm.startScan();
        } catch (RuntimeException e) {
            // refused: Android's own looks go on, and the card offers the Wi-Fi settings
        }
        log(taken ? "a look" : "a look refused by Android");
        if (!taken) {
            refusedLook = true;
            changed();
        }
    }

    private void tickLater(final int g) {
        act.ui.postDelayed(() -> tick(g), JoinRules.TICK_MS);
    }

    private void tick(int g) {
        if (!active || g != gen) {
            return;
        }
        long network = TabletWifi.network(act);
        boolean joined = network != TabletWifiRules.NO_NETWORK && network != networkBefore && Net.joined(act);
        JoinRules.End over = JoinRules.over(joined, screenOn(), SystemClock.elapsedRealtime() - since);
        if (over != null) {
            end(over);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (mayOpen && phoneOnAt >= 0 && !covers && network == TabletWifiRules.NO_NETWORK && act.inFront() && JoinRules.pageAfterAll(!refusedLook && canLook(act), looks, true,
                lookedSinceOnAt < 0 ? -1 : now - lookedSinceOnAt)) {
            log("not found by LinkMeter's own look");
            openPage(g);
            if (!active || g != gen) {
                return;
            }
        }
        look();
        changed();
        tickLater(g);
    }

    private boolean screenOn() {
        PowerManager pm = act.getSystemService(PowerManager.class);
        return pm == null || pm.isInteractive();
    }

    private void changed() {
        String now = tabletLine() + phoneIsOn() + offersPage();
        if (!now.equals(painted)) {
            painted = now;
            host.joinChanged();
        }
    }

    private void log(String what) {
        last = last + "; " + what + " " + (SystemClock.elapsedRealtime() - since + 500) / 1000 + " s";
    }

    private void end(JoinRules.End why) {
        active = false;
        log(why.name().toLowerCase(java.util.Locale.US).replace('_', ' ') + " after");
        gen++;
        covers = false;
        if (ours) {
            ours = false;
            if (JoinRules.closesPage(why)) {
                last = last + ", settings closed";
                act.finishActivity(MainActivity.REQ_JOIN); // LinkMeter is in front again, if its own screens were the ones on show
            }
        }
        host.joinEnded(why);
        act.joinOver();
    }
}
