package com.tj.linkmeter;

import android.app.AlertDialog;
import android.content.Context;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The main screen: how the phone is reached right now (its hotspot, Bluetooth, or not at all), three meters, and the switches
 * used most (hotspot, the phone's screen, Standby). Refreshed only while this tab is on screen; when the tablet's screen turns
 * off or another tab opens, the worker thread is shut down completely.
 *
 * What this screen takes care never to do: say that a switch moved when the phone only answered "Sent" (it looks at the status
 * until that shows the result, {@link FollowUp}); promise that the phone can be reached again after its hotspot goes off without
 * having called it over Bluetooth a moment before; keep waking a phone on Standby with questions nobody reads
 * ({@link PollPace}); or switch the tablet's Bluetooth on just to read the status.
 */
final class HomeTab extends Tab {
    /** The ring under the title: the hotspot's state once more, as a picture. It only shows what the card and the switches below say. */
    private HotspotDial dial;
    private MeterView mBat;
    private MeterView mCell;
    private MeterView mWifi;
    private TextView tStatus;
    private TextView chip;
    private LinearLayout banner;
    private TextView bannerTitle;
    private TextView bannerText;
    private Button bannerMain;
    private Button bannerOther;
    private Ui.Fact fHotspot;
    private Ui.Fact fScreen;
    private Ui.Fact fAirplane;
    private Ui.Fact fHeadset;
    private Ui.Fact fLocation;
    private Ui.Fact fSaver;
    private Ui.Fact fAndroid;
    private Button bHotspot;
    private Button bHotspotOff;
    private LinearLayout unknownRow;
    private Button bScreen;
    private Button bStandby;
    private TextView tNeed;
    private TextView tAction;
    /** The phone's 1.1.1.1 app (docs/WARP.md); hidden while the phone does not speak of it (not installed, or an older phone app). */
    private Ui.Toggle warp;
    private final android.widget.CompoundButton.OnCheckedChangeListener warpPressed = (b, on) -> warpPressed(on);
    private FastCard fast;

    private HandlerThread worker;
    private volatile Handler bg;
    private volatile boolean polling;
    /** Guards the one rule of the polling chain: at most one run of pollTask is waiting in the worker's queue. */
    private final Object chain = new Object();
    /** Questions in a row that got no status. Written by the worker thread only. */
    private volatile int misses;
    /** When the user last did something on this screen (opened it, pressed a button), on the clock that never jumps. */
    private volatile long lastAction;
    /** Since when the questions have been going out over Bluetooth (same clock); -1 while they do not. Written by the worker. */
    private volatile long btSince = -1;
    /** The next question is the result of a press, so it may switch the tablet's Bluetooth on. A status read by itself may not. */
    private volatile boolean pressed;
    /** True while {@link #follow} is set: the worker then asks every few seconds. */
    private volatile boolean following;
    /** Round 55 (T4): the chain stopped by itself ({@link PollPace#STOP}). Written by the worker thread only. */
    private volatile boolean chainStopped;
    /** Round 55 (T4): the last look was answered over the hotspot. Written by the worker thread only. */
    private volatile boolean lastOverHotspot;

    private JSONObject lastPhone;
    private String lastVia = "";
    private long lastOk;
    /** The phone answered the last question. */
    private boolean reachable;
    /** What the last button did, kept across a rebuild of the views. */
    private String actionMsg = "";
    private boolean actionOk = true;
    /** A switch was just pressed: until the phone has answered, the buttons wait. */
    private boolean busy;
    /** A switch was answered "Sent" (the phone acts after it answers): what to look for in the status, and since when. */
    private FollowUp follow;
    private long followSince;
    /** What the first hotspot button does when pressed. */
    private boolean hotspotButtonTurnsOff;
    /** The card's main button sends a switch right now ("Turn the hotspot on"), so it waits with the switches below. */
    private boolean bannerSends;
    /**
     * What the switch on its way asks of the tablet's own Wi-Fi (TabletWifiRules), decided at the press; and the Wi-Fi network the
     * tablet was on then IF the phone answered over it (so it was the phone's hotspot). Used once, when the switch is settled.
     */
    private TabletWifiRules.Wish wifiWish = TabletWifiRules.Wish.NONE;
    private long wifiNetworkAtPress = TabletWifiRules.NO_NETWORK;
    /**
     * Round 72: the tablet's half of "Hotspot on", from the press until the tablet has joined ({@link HotspotJoin}). The card under the title
     * shows it together with the phone's half, which is on its way while {@link #turningOn}.
     */
    private final HotspotJoin join;
    /** "Hotspot on" was pressed and the phone has not settled it yet; whether it has taken the request; whether it comes out of airplane mode. */
    private boolean turningOn;
    private boolean turnSent;
    private boolean turnFromAirplane;
    /** The WARP switch was pressed and is on its way: it shows the press until the phone has settled it. */
    private boolean warping;
    private boolean warpWanted;
    /** The tablet looks for the hotspot because of the card's Wi-Fi buttons, not because of "Hotspot on". */
    private boolean joinOnly;
    /** When the hotspot was last asked for (or joined) from here: a look begun before that says nothing about it. */
    private long turnedAt;
    /** The last look, for the card; null until the phone was asked once since this screen was opened. */
    private Snap lastSnap;
    /** A line right under the card's words, for what the card's own button just did (the result strip further down is out of sight). */
    private TextView bannerNote;
    /** When the line was written (elapsedRealtime): it goes away by itself after {@link #NOTE_MS}. */
    private long bannerNoteAt;
    private static final long NOTE_MS = 45000L;

    /** What one poll found. Built on the worker thread, shown on the UI thread. */
    private static final class Snap {
        boolean wifiOk;
        int wRssi;
        int wLvl = -1;
        int wLink;
        int wFreq;
        JSONObject phone;
        String via = "";
        String error = "";
        boolean justPaired;
        boolean onWifi;
        long at;
        /** When this question was begun (on the clock that never jumps): tells a look from before a switch from one after it. */
        long began;
        /** Why there is no status; null when there is one (or the tablet has just paired). */
        Trouble.Kind trouble;
        /** The phone was called over Bluetooth for this (answered or not). */
        boolean btTried;
        int misses;
        /** The tablet does not ask again by itself after this one (see {@link PollPace}). */
        boolean stopped;
    }

    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            Handler h = bg;
            if (h == null || !polling) {
                return;
            }
            boolean press = pressed || following; // looking for the result of a switch is part of that press
            pressed = false;
            final Snap s = poll(press);
            if (s.phone != null) {
                misses = 0;
            } else if (!s.justPaired) {
                misses++;
            }
            s.misses = misses;
            long now = SystemClock.elapsedRealtime();
            if (!s.btTried) {
                btSince = -1;
            } else if (btSince < 0) {
                // Bluetooth has just come into use. The time it may be asked by itself starts here, not when the screen was
                // opened: after an hour on the hotspot, one question that had to go over Bluetooth would otherwise be the last.
                btSince = now;
            }
            // round 58 review R5: over Bluetooth only presses count (as before: a scroll must not keep a Standby phone asked every 15 s);
            // over the hotspot any touch does (the idle pace, PollPace.WIFI_FRESH_FOR_MS)
            long wait = s.justPaired ? 300L : PollPace.next(Cfg.intervalMs(act), s.btTried, now - (s.btTried ? lastAction : Math.max(lastAction, lastTouch)),
                    s.btTried ? now - btSince : 0, misses, following);
            chainStopped = wait == PollPace.STOP;
            lastOverHotspot = s.phone != null && Reach.WIFI.equals(s.via);
            synchronized (chain) {
                // A press while this question was on its way has already queued the next one: that run carries the chain on.
                // Queuing another here would make two chains, each asking at the full rate, for as long as the tab is open.
                if (polling && bg == h && !h.hasCallbacks(this)) {
                    if (wait == PollPace.STOP) {
                        s.stopped = true;
                    } else {
                        h.postDelayed(this, wait);
                    }
                }
            }
            act.ui.post(() -> {
                // A poll that was running when Home was left may end after Home was opened again: only this session's polls paint.
                if (bg == h) {
                    show(s);
                }
            });
        }
    };

    /**
     * Round 55 (T4, {@link WifiBackRules}): the tablet joined a Wi-Fi network (the phone's hotspot may be back). Home may be waiting up to a
     * minute between looks, or have stopped asking (five minutes over Bluetooth): one look over the HOTSPOT ONLY, and if the phone answers
     * there, the usual chain goes on from now (at the usual pace, the phone being back). If it does not, nothing changes: no Bluetooth call is
     * made for this, and a stopped Home stays stopped. Worker thread, in line with the looks.
     */
    private final Runnable wifiBackLook = new Runnable() {
        @Override
        public void run() {
            Handler h = bg;
            if (h == null || !WifiBackRules.homeLooks(polling, misses, chainStopped, lastOverHotspot)) {
                return;
            }
            Reach.Result r = Call.reach(act).hotspotOnly("GET", "/s", 3500);
            if (r.resp == null) {
                return; // not the phone's hotspot, or the phone is not there yet: the chain goes on as it was
            }
            synchronized (chain) {
                if (polling && bg == h) {
                    h.removeCallbacks(pollTask);
                    h.post(pollTask); // the usual look, now: it paints and carries the chain on at the usual pace
                }
            }
        }
    };

    private final WifiBack.Listener wifiBack = () -> {
        Handler h = bg;
        if (polling && h != null) {
            h.removeCallbacks(wifiBackLook);
            h.post(wifiBackLook);
        }
    };

    HomeTab(MainActivity a) {
        super(a);
        join = new HotspotJoin(a, new HotspotJoin.Host() {
            @Override
            public void joinChanged() {
                paintCard();
            }

            @Override
            public void joinEnded(JoinRules.End why) {
                joinOver(why);
            }
        });
        a.join = join;
    }

    @Override
    String title() {
        return HOME;
    }

    @Override
    Icons.Kind icon() {
        return Icons.Kind.HOUSE;
    }

    @Override
    View build() {
        LinearLayout col = Ui.column(act);

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.title(act, "LinkMeter"), Ui.weight());
        chip = Ui.chip(act, "Looking…", Ui.GREY);
        head.addView(chip);
        col.addView(head);
        tStatus = Ui.text(act, "Looking for the phone…", 13, Ui.DIM, false);
        col.addView(tStatus, Ui.lp(act, 2));

        dial = new HotspotDial(act);
        col.addView(dial, Ui.lp(act, 14));

        // Only shown when it has something to say: the phone is not reached through its hotspot, or the way back to it is not ready.
        banner = Ui.card(act);
        bannerTitle = Ui.headline(act, "");
        banner.addView(bannerTitle);
        bannerText = Ui.hint(act, "");
        banner.addView(bannerText, Ui.lp(act, 2));
        bannerNote = Ui.text(act, "", 14, Ui.AMBER, true);
        bannerNote.setVisibility(View.GONE);
        banner.addView(bannerNote, Ui.lp(act, 8));
        bannerMain = Ui.primary(act, "", null);
        bannerOther = Ui.button(act, "", null);
        banner.addView(Ui.row(act, bannerMain, bannerOther), Ui.lp(act, 8));
        banner.setVisibility(View.GONE);
        bannerSends = false; // a new, empty card
        col.addView(banner, Ui.lp(act, 10));

        // Hotspot or Fast Wi-Fi (docs/FAST_WIFI.md): the card's "Turn the hotspot on" is this screen's own, with its follow-up
        if (fast != null) {
            fast.onHide(); // the old card's speed ticker must not outlive its views
        }
        fast = new FastCard(act, this::turnOn);
        if (lastPhone != null) {
            fast.phone(lastPhone);
        }
        col.addView(fast.view, Ui.lp(act, 10));

        mBat = new MeterView(act);
        mCell = new MeterView(act);
        mWifi = new MeterView(act);
        LinearLayout meters = new LinearLayout(act);
        meters.setOrientation(LinearLayout.HORIZONTAL);
        meters.setBackground(Look.hairline(act));
        meters.setPadding(0, Ui.dp(act, 14), 0, Ui.dp(act, 4));
        meters.addView(mBat, Ui.weight());
        meters.addView(mCell, Ui.weight());
        meters.addView(mWifi, Ui.weight());
        col.addView(meters, Ui.lp(act, 10));
        mBat.set("Phone battery", "--", "waiting for the phone", -1, 0f, Ui.GREY);
        mCell.set("Phone cell signal", "--", "waiting for the phone", -1, -1f, Ui.GREY);
        mWifi.set("Tablet Wi-Fi to phone", "--", "checking", -1, -1f, Ui.GREY);

        LinearLayout sw = Ui.card(act, "Switches", null);
        fHotspot = new Ui.Fact(act, "Phone's hotspot");
        fScreen = new Ui.Fact(act, "Phone's screen");
        fAirplane = new Ui.Fact(act, "Airplane mode");
        fLocation = new Ui.Fact(act, "Location");
        fSaver = new Ui.Fact(act, "LinkMeter's saver");
        fAndroid = new Ui.Fact(act, "Android's Battery saver");
        fHeadset = new Ui.Fact(act, "Headset");
        fHeadset.view.setVisibility(View.GONE); // only for a tablet whose calls work (docs/FLOATING_PHONE.md)
        sw.addView(fHotspot.view, Ui.lp(act, 8));
        sw.addView(fScreen.view, Ui.lp(act, 6));
        sw.addView(fAirplane.view, Ui.lp(act, 6));
        sw.addView(fLocation.view, Ui.lp(act, 6));
        sw.addView(fSaver.view, Ui.lp(act, 6));
        sw.addView(fAndroid.view, Ui.lp(act, 6));
        sw.addView(fHeadset.view, Ui.lp(act, 6));
        bHotspot = Ui.button(act, "Hotspot", v -> hotspotPressed());
        bScreen = Ui.button(act, "Screen", v -> screenPressed());
        bStandby = Ui.button(act, "Standby", v -> confirmOff(true));
        sw.addView(Ui.row(act, bHotspot, bScreen, bStandby), Ui.lp(act, 10));
        // Only while the phone does not say whether its hotspot is on: the button above then switches it on, this one off.
        bHotspotOff = Ui.button(act, "Hotspot off", v -> confirmOff(false));
        unknownRow = new LinearLayout(act);
        unknownRow.setOrientation(LinearLayout.VERTICAL);
        unknownRow.addView(bHotspotOff);
        unknownRow.addView(Ui.hint(act, "The phone does not say whether its hotspot is on, so both hotspot buttons are here."),
                Ui.lp(act, 2));
        unknownRow.setVisibility(View.GONE);
        sw.addView(unknownRow, Ui.lp(act, 2));
        warp = new Ui.Toggle(act, "WARP on the phone (1.1.1.1 app)", " ", false, warpPressed);
        warp.view.setVisibility(View.GONE);
        sw.addView(warp.view, Ui.lp(act, 8));
        tNeed = Ui.hint(act, "");
        tNeed.setTextColor(Ui.AMBER);
        tNeed.setVisibility(View.GONE);
        sw.addView(tNeed, Ui.lp(act, 6));
        tAction = Ui.hint(act, actionMsg);
        tAction.setTextColor(actionOk ? Ui.DIM : Ui.AMBER);
        tAction.setVisibility(actionMsg.isEmpty() ? View.GONE : View.VISIBLE);
        sw.addView(tAction, Ui.lp(act, 6));
        sw.addView(Ui.hint(act, Cfg.deepSleep(act)
                ? "\"Hotspot off\" also switches the phone's location off, airplane mode on and its screen off, so the phone uses "
                + "almost no battery (and gets no calls or texts meanwhile). \"Hotspot on\" wakes it over Bluetooth: airplane mode "
                + "off, hotspot on; location and the screen are left alone. Standby only switches the hotspot and the screen off. "
                + "More switches are in the " + PHONE + " tab."
                : "Standby switches the phone's hotspot and screen off, so the phone uses much less battery. "
                + "\"Hotspot on\" wakes it again over Bluetooth, if that link works. More switches are in the " + PHONE
                + " tab."), Ui.lp(act, 6));
        col.addView(sw, Ui.lp(act, 10));

        lastSnap = null;
        paintPhone(lastPhone == null);
        paintCard();
        paintSwitches();
        return Ui.scroll(act, col);
    }

    @Override
    void onShow() {
        if (polling) {
            // back from Android's Wi-Fi settings that LinkMeter had opened (Home went on behind them): the phone is asked now, as after every return
            touched();
            Handler back = bg;
            if (back != null) {
                synchronized (chain) {
                    back.removeCallbacks(pollTask);
                    back.post(pollTask);
                }
            }
            return;
        }
        polling = true;
        misses = 0;
        btSince = -1;
        pressed = false; // opening the screen is not a press: it does not switch the tablet's Bluetooth on
        lastAction = SystemClock.elapsedRealtime();
        worker = new HandlerThread("linkmeter-poll");
        worker.start();
        bg = new Handler(worker.getLooper());
        chainStopped = false;
        lastOverHotspot = false;
        lastTouch = SystemClock.elapsedRealtime();
        bg.post(pollTask);
        if (Net.wifi(act) == null) {
            // what the card and the switches say is from before: "Hotspot on" can be pressed now, not only after the phone has answered over
            // Bluetooth (on the hotspot the answer is here before a finger is: nothing is repainted for that)
            lastSnap = null;
            paintCard();
            paintSwitches();
        }
        WifiBack.add(act, wifiBack); // round 55 (T4): the hotspot coming back is seen at once, not at the next look (up to a minute, or never)
        if (fast != null) {
            fast.onShow();
        }
    }

    @Override
    void onHide() {
        join.stop(JoinRules.End.LEFT); // (Android's Wi-Fi settings that it opened itself do not end up here: MainActivity.onPause)
        polling = false;
        reachable = false;
        WifiBack.remove(wifiBack);
        if (fast != null) {
            fast.onHide();
        }
        Handler h = bg;
        bg = null;
        if (h != null) {
            h.removeCallbacksAndMessages(null);
        }
        if (worker != null) {
            worker.quitSafely();
            worker = null;
        }
        if (follow != null) {
            // nobody is looking any more: the phone is not asked on, and nothing is claimed about the switch (nor about the
            // lines above: they are the last answer, and after "Hotspot off" the phone may not be reachable for a new one).
            // Nothing was confirmed, so the tablet's own Wi-Fi is left as it is.
            wifiWish = TabletWifiRules.Wish.NONE;
            wifiNetworkAtPress = TabletWifiRules.NO_NETWORK;
            endFollow("Sent. LinkMeter stopped looking for the result when this screen was left. The lines above show the "
                    + "phone's latest answer, which may be from before the switch.", true);
        }
    }

    /** Round 58 (audit T6): the last touch anywhere on this screen (counts for the hotspot pace only: review R5). */
    private volatile long lastTouch;

    /** Round 58 (audit T6): any touch on this screen counts as somebody at the screen (the hotspot pace slows only without touches). */
    @Override
    void onUserInteraction() {
        long now = SystemClock.elapsedRealtime();
        boolean wasIdle = now - Math.max(lastAction, lastTouch) >= PollPace.WIFI_FRESH_FOR_MS;
        lastTouch = now;
        Handler h = bg;
        if (wasIdle && polling && h != null && lastOverHotspot && !chainStopped) {
            // review R5: back from an idle spell: the status is asked now, not after the rest of a 20 s wait
            synchronized (chain) {
                h.removeCallbacks(pollTask);
                h.post(pollTask);
            }
        }
    }

    /** The user did something on this screen: the status is worth asking for again (see {@link PollPace}). */
    private void touched() {
        lastAction = SystemClock.elapsedRealtime();
    }

    /** Asks the phone again right away, because the user pressed something. */
    private void askNow() {
        touched();
        pressed = true;
        Handler h = bg;
        if (polling && h != null) {
            synchronized (chain) {
                h.removeCallbacks(pollTask);
                h.post(pollTask);
            }
        }
    }

    /** Runs on the worker thread. press: the user pressed something for this question. */
    private Snap poll(boolean press) {
        Snap s = new Snap();
        s.at = System.currentTimeMillis();
        s.began = SystemClock.elapsedRealtime();
        // The tablet's own Wi-Fi strength. Shown whenever Android gives a real reading,
        // even if it won't say which network it is (some tablets hide that).
        try {
            WifiManager wm = (WifiManager) act.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            WifiInfo wi = wm.getConnectionInfo();
            if (wi != null) {
                int rssi = wi.getRssi();
                if (rssi > -127 && rssi < 0) {
                    s.wifiOk = true;
                    s.wRssi = rssi;
                    s.wLink = wi.getLinkSpeed();
                    s.wFreq = wi.getFrequency();
                    s.wLvl = WifiManager.calculateSignalLevel(rssi, 5);
                }
            }
        } catch (RuntimeException ignored) {
            // leave the strength meter on "not reported"
        }
        s.onWifi = s.wifiOk || Net.wifi(act) != null;

        Reach.Result res = Call.reach(act).call("GET", "/s", 3500, press);
        s.btTried = res.btTried;
        if (res.resp == null) {
            s.error = res.error;
            s.trouble = Trouble.of(false, 0, res.asked, res.btOff);
            return s;
        }
        s.via = res.via;
        if (res.resp.code == 401) {
            s.trouble = Trouble.of(true, 401, true, false);
            if (Reach.BLUETOOTH.equals(res.via)) {
                s.error = "The phone does not know this tablet. Pair them over the phone's hotspot first (on the phone: Pair tablet).";
                return s;
            }
            // Pairing only ever happens over the hotspot, and only while the phone's Pair window is open.
            try {
                Client.Resp p = Client.call(Net.phoneHost(act), "POST", "/pair", Cfg.token(act), 2500, 3500);
                if (p.code == 200) {
                    s.justPaired = true;
                    s.trouble = null;
                    s.error = "Paired with the phone. Reading status…";
                } else {
                    s.error = "The phone is reachable but not pairing yet. On the phone tap Pair tablet, then wait a few seconds.";
                }
            } catch (IOException e) {
                s.error = "The phone is reachable but pairing did not get through. On the phone tap Pair tablet.";
            }
        } else if (res.resp.code == 200) {
            try {
                s.phone = new JSONObject(res.resp.body);
            } catch (JSONException e) {
                s.error = "Couldn't read the phone's reply.";
                s.trouble = Trouble.of(true, 200, true, false);
            }
        } else {
            s.error = "The phone replied with an error (" + res.resp.code + ").";
            s.trouble = Trouble.of(true, res.resp.code, true, false);
        }
        return s;
    }

    /**
     * Round 55 (T5): one time format, made again only when the tablet's language changes. It was built anew for every status (every 5 s),
     * and building one reads the locale's patterns, which is slow on this tablet and leaves garbage each time. UI thread only (not thread-safe).
     */
    private DateFormat timeFormat;
    private Locale timeLocale;

    private DateFormat timeFormat() {
        Locale l = Locale.getDefault();
        java.util.TimeZone z = java.util.TimeZone.getDefault();
        if (timeFormat == null || !l.equals(timeLocale)) {
            timeFormat = DateFormat.getTimeInstance(DateFormat.MEDIUM);
            timeLocale = l;
        } else if (!z.getID().equals(timeFormat.getTimeZone().getID())) {
            timeFormat.setTimeZone(z); // the tablet's time zone changed (travel): the times follow, as a new format would
        }
        return timeFormat;
    }

    /** UI thread. Only touches views that actually need to change. */
    private void show(Snap s) {
        if (!polling || mBat == null) {
            return;
        }
        reachable = s.phone != null;
        if (s.phone != null) {
            lastPhone = s.phone;
            lastVia = s.via;
            lastOk = s.at;
            if (fast != null) {
                fast.phone(s.phone);
            }
            if (Reach.WIFI.equals(s.via)) {
                BtLink.heardOverHotspot(act, s.phone); // where its Bluetooth is, and what it says about its side of the link
            }
        }
        boolean stale = s.phone == null && s.misses >= 2;

        if (s.wifiOk) {
            StringBuilder sub = new StringBuilder();
            sub.append(s.wRssi).append(" dBm");
            if (s.wLink > 0) {
                sub.append(" · ").append(s.wLink).append(" Mbps");
            }
            if (s.wFreq > 0) {
                sub.append(" · ").append(s.wFreq >= 4900 ? "5 GHz" : "2.4 GHz");
            }
            mWifi.set("Tablet Wi-Fi to phone", Ui.quality(s.wLvl), sub.toString(),
                    s.wLvl, -1f, Ui.levelColor(s.wLvl));
        } else if (s.onWifi) {
            mWifi.set("Tablet Wi-Fi to phone", "Connected", "this tablet doesn't report the signal",
                    -1, -1f, Ui.GREY);
        } else if (Boolean.FALSE.equals(TabletWifi.on(act))) {
            mWifi.set("Tablet Wi-Fi to phone", "Off", "the tablet's Wi-Fi is switched off", -1, -1f, Ui.GREY);
        } else {
            // what the phone itself says about its hotspot, when it answered another way; nothing is guessed from the silence
            Boolean hs = s.phone == null ? null : Call.flag(s.phone, "hs");
            mWifi.set("Tablet Wi-Fi to phone", "Not connected", s.phone == null ? "join the phone's hotspot"
                    : hs == null ? "the tablet is not on the phone's hotspot"
                    : hs ? "the hotspot is on, the tablet has not joined it" : "the phone's hotspot is off", -1, -1f, Ui.GREY);
        }

        paintPhone(stale || s.stopped);

        DateFormat tf = timeFormat();
        if (s.phone != null) {
            boolean bt = Reach.BLUETOOTH.equals(s.via);
            Ui.paintChip(chip, bt ? "Bluetooth" : "Hotspot", bt ? Ui.ACCENT : Ui.GREEN);
            tStatus.setText(s.stopped
                    ? "Last asked at " + tf.format(new Date(s.at)) + ". LinkMeter has stopped asking by itself, because every "
                    + "question over Bluetooth wakes the phone. Press Ask again for a fresh reading."
                    : "Connected · updated " + tf.format(new Date(s.at)));
            tStatus.setTextColor(Ui.DIM);
        } else {
            Ui.paintChip(chip, s.justPaired ? "Pairing" : "Not connected", s.justPaired ? Ui.GREEN : Ui.AMBER);
            String extra = lastPhone != null
                    ? " Showing the last values from " + tf.format(new Date(lastOk)) + "."
                    : "";
            tStatus.setText(s.error + extra + (s.stopped ? " LinkMeter has stopped asking by itself." : ""));
            tStatus.setTextColor(Ui.AMBER);
        }
        // (before the card and the buttons are painted: when this look settles a switch, they are free again)
        if (s.phone != null && s.began >= turnedAt) {
            Boolean hsNow = Call.flag(s.phone, "hs");
            if (Boolean.TRUE.equals(hsNow)) {
                join.phoneOn(); // there is something to join now
            }
            if (join.active() && !turningOn && !join.covers() && (Reach.WIFI.equals(s.via) && Net.wifi(act) != null || joinOnly && Boolean.FALSE.equals(hsNow))) {
                join.stop(JoinRules.End.NOTHING); // reached over its hotspot already, or that is off and nobody asked for it: the card says so
            }
        }
        if (follow != null && !s.justPaired && s.began >= followSince) {
            FollowUp.Outcome o = follow.look(Call.seen(s.phone));
            if (o == null && SystemClock.elapsedRealtime() - followSince >= follow.giveUpMs()) {
                o = follow.giveUp();
            }
            if (o != null) {
                if (turningOn && !o.ok) {
                    note(o.text); // (the tablet goes on looking for its own time: the phone may only have been out of reach)
                }
                endFollow(o.text, o.ok);
                settleWifi(o.ok, o.text); // (a follow-up that gave up says ok = false: the tablet's Wi-Fi is left alone then)
            }
        }
        lastSnap = s;
        paintCard();
        paintSwitches();
    }

    /** Why the switches cannot be used although the phone answers; "" when they can. p: the phone's last status. */
    private static String needs(JSONObject p) {
        int priv = p.optInt("priv", Priv.READY);
        if (priv == Priv.READY) {
            return "";
        }
        return priv == Priv.NO_PERM
                ? "The switches need Shizuku on the phone, and LinkMeter is not allowed in it yet. Open LinkMeter on the phone "
                + "and tap Allow in Shizuku."
                : "The switches need Shizuku on the phone, and it is not running. After a phone restart: " + PHONE
                + " tab > Start everything.";
    }

    /**
     * Why the Bluetooth link cannot be relied on, for this screen: LinkState's words, and where the button they name is (the
     * words are written for the Settings card, where the button is right below them).
     */
    private String linkWords() {
        String w = BtLink.words(act);
        return w.contains("Press ") ? w + " That button is in " + SETTINGS + ", under Bluetooth link." : w;
    }

    /** The phone says Fast Wi-Fi's own network is up, and this tablet uses Fast Wi-Fi over it: the hotspot is off on purpose. */
    private boolean joiningFastNetwork(JSONObject phone) {
        JSONObject f = phone.optJSONObject("fast");
        return f != null && f.optBoolean("direct", false) && f.optBoolean("dup", false) && Cfg.fastWanted(act)
                && FastRules.LINK_DIRECT.equals(Cfg.fastLink(act));
    }

    /** The card under the title: "Hotspot on" at work, else what the last look says, else (nothing asked yet) the button to press at once. */
    private void paintCard() {
        if (banner == null) {
            return;
        }
        bannerSends = false;
        if (turningOn || join.active()) {
            paintTurning();
        } else if (lastSnap != null) {
            paintBanner(lastSnap);
        } else {
            paintUnasked();
        }
        if (bannerSends) {
            bannerMain.setEnabled(canTurnOn());
        }
        paintDial();
    }

    /** The ring: what is known already, drawn again only when it has changed. */
    private void paintDial() {
        if (turningOn || join.active()) {
            boolean phoneOn = join.phoneIsOn();
            dial.set(turningOn ? "Starting" : "Joining", phoneOn ? "the phone's is on" : turnSent || !turningOn ? "waiting for the phone"
                    : "calling the phone", phoneOn ? 0.66f : turnSent || !turningOn ? 0.33f : 0.12f, Ui.AMBER, true);
            return;
        }
        JSONObject p = lastPhone;
        Boolean hs = p == null ? null : Call.flag(p, "hs");
        if (hs == null) {
            dial.set("--", p == null ? "waiting for the phone" : "not known", 0f, Ui.DIM, false);
            return;
        }
        String how = !reachable ? "when last seen" : Reach.WIFI.equals(lastVia) ? hs ? "tablet connected" : "reached over Wi-Fi"
                : !hs && Boolean.TRUE.equals(Call.flag(p, "air")) ? "phone in airplane mode" : "reached over Bluetooth";
        dial.set(hs ? "On" : "Off", how, hs ? 1f : 0f, Ui.GREEN, reachable);
    }

    /** Both halves of "Hotspot on" while they are at work: the phone's (the request and its result), the tablet's (joining). */
    private void paintTurning() {
        showNote(false);
        boolean phoneOn = join.phoneIsOn(); // (every press begins without it: HotspotJoin.start)
        String phone = turningOn || phoneOn ? JoinRules.phoneLine(turnSent, phoneOn, turnFromAirplane) : "";
        String tablet = join.active() ? join.tabletLine() : Net.wifi(act) != null ? JoinRules.JOINED_LINE : "";
        banner.setVisibility(View.VISIBLE);
        bannerTitle.setText(turningOn ? "Turning the hotspot on" : "Joining the phone's hotspot");
        bannerText.setText(phone.isEmpty() || tablet.isEmpty() ? phone + tablet : phone + "\n" + tablet);
        if (join.offersPage()) {
            bannerMain.setText("Wi-Fi settings");
            bannerMain.setOnClickListener(v -> join.again(false));
            bannerMain.setEnabled(true);
        } else {
            bannerMain.setText(turningOn ? "Turning on…" : "Joining…");
            bannerMain.setEnabled(false);
        }
        bannerOther.setText("Stop");
        bannerOther.setOnClickListener(v -> join.stop(JoinRules.End.STOPPED));
        bannerOther.setVisibility(join.active() ? View.VISIBLE : View.GONE);
    }

    /**
     * The phone was not asked yet since this screen was opened. Over Bluetooth its answer takes some seconds, and a tablet that is on no Wi-Fi
     * network was most likely picked up to turn the hotspot on: the button is there at once, and the press waits for the link by itself.
     */
    private void paintUnasked() {
        showNote(true);
        if (!BtLink.ready(act) || Net.wifi(act) != null) {
            banner.setVisibility(View.GONE); // the hotspot route answers at once
            return;
        }
        banner.setVisibility(View.VISIBLE);
        bannerTitle.setText("The tablet is not on the phone's hotspot");
        bannerText.setText("The phone is being called over Bluetooth.");
        bannerMain.setText("Turn the hotspot on");
        bannerMain.setOnClickListener(v -> turnOn());
        bannerSends = true;
        bannerOther.setVisibility(View.GONE);
    }

    /** What the last look says, when it has something to say. */
    private void paintBanner(Snap s) {
        showNote(s.phone == null || !Reach.WIFI.equals(s.via));
        if (s.phone != null && Reach.BLUETOOTH.equals(s.via) && joiningFastNetwork(s.phone)) {
            // Fast Wi-Fi's own network replaced the hotspot on purpose: not "the hotspot is off, turn it on"
            banner.setVisibility(View.VISIBLE);
            bannerTitle.setText("The tablet is joining Fast Wi-Fi's network");
            bannerText.setText("The phone's hotspot is off on purpose: Fast Wi-Fi uses the phone's own Wi-Fi network ("
                    + FastRules.FAST_NET + "). The tablet joins it by itself within a few seconds (if Android asks \"Allow suggested "
                    + "Wi-Fi networks?\", tap Yes); until then the phone is reached over Bluetooth.");
            bannerMain.setText("Wi-Fi settings");
            bannerMain.setOnClickListener(v -> joinHotspot(true));
            bannerMain.setEnabled(true);
            bannerOther.setVisibility(View.VISIBLE);
            bannerOther.setText("Ask again");
            bannerOther.setOnClickListener(v -> askNow());
            return;
        }
        if (s.phone != null && Reach.BLUETOOTH.equals(s.via)) {
            Boolean hs = Call.flag(s.phone, "hs");
            banner.setVisibility(View.VISIBLE);
            if (hs != null && hs && Boolean.FALSE.equals(TabletWifi.on(act))) {
                // The tablet cannot join anything while its own Wi-Fi is off: "joins by itself" would be wrong. Say so, offer the switch.
                bannerTitle.setText("The hotspot is on, but the tablet's Wi-Fi is off");
                bannerText.setText("The tablet cannot join the phone's hotspot while its own Wi-Fi is off. Until it is on, the phone is "
                        + "reached over Bluetooth, which carries the switches and the status but no internet, files or screen.");
                bannerMain.setText("Switch Wi-Fi on");
                bannerMain.setOnClickListener(v -> joinHotspot(false));
                bannerMain.setEnabled(true);
                bannerOther.setVisibility(View.GONE);
            } else if (hs != null && hs) {
                // On a Wi-Fi network (very likely the hotspot itself) it is only this question that did not get through there:
                // "has not joined it yet" would be a guess, and usually a wrong one.
                bannerTitle.setText(s.onWifi ? "The phone answered over Bluetooth this time"
                        : "The hotspot is on, the tablet has not joined it yet");
                bannerText.setText(s.onWifi
                        ? "The phone says its hotspot is on, and the tablet is on a Wi-Fi network, but the phone did not answer "
                        + "there just now. LinkMeter keeps trying the hotspot first. If this stays, check in Wi-Fi settings that "
                        + "the tablet is on the phone's hotspot."
                        : "The tablet joins the phone's hotspot by itself, usually within half a minute. Until then the phone "
                        + "is reached over Bluetooth. If it does not join, open Wi-Fi settings and pick the phone's hotspot.");
                bannerMain.setText("Ask again");
                bannerMain.setOnClickListener(v -> askNow());
                bannerMain.setEnabled(true);
                bannerOther.setVisibility(View.VISIBLE);
                bannerOther.setText("Wi-Fi settings");
                bannerOther.setOnClickListener(v -> joinHotspot(true));
            } else {
                String need = needs(s.phone);
                boolean asleep = hs != null && Boolean.TRUE.equals(Call.flag(s.phone, "air"));
                bannerTitle.setText(hs == null ? "The phone is reached over Bluetooth"
                        : asleep ? "The phone's hotspot is off and airplane mode is on" : "The phone's hotspot is off");
                bannerText.setText((hs == null
                        ? "The phone does not say whether its hotspot is on. Bluetooth carries the switches and the status but "
                        + "no internet, files or screen. Switching the hotspot on does no harm if it is on already."
                        : asleep
                        ? "The phone is reached over Bluetooth, which carries the switches and the status but no internet, files or "
                        + "screen. \"Turn the hotspot on\" ends airplane mode first and then switches the hotspot on; location and "
                        + "the screen are left alone."
                        : "The phone is reached over Bluetooth, which carries the switches and the status but no internet, "
                        + "files or screen.") + (need.isEmpty() ? "" : " " + need));
                bannerMain.setText("Turn the hotspot on");
                bannerMain.setOnClickListener(v -> turnOn());
                bannerSends = true; // greyed and freed by paintSwitches, together with the other switches
                // over Bluetooth the tablet asks seldom, and stops by itself: the button to ask now is always at hand
                bannerOther.setVisibility(View.VISIBLE);
                bannerOther.setText("Ask again");
                bannerOther.setOnClickListener(v -> askNow());
            }
            return;
        }
        Trouble.Kind k = s.trouble;
        if (k != null && Trouble.shown(k, lastPhone != null, s.misses, s.stopped, s.btTried)) {
            boolean linkOk = BtLink.state(act) == LinkState.Kind.READY;
            if (Trouble.wifiFirst(k, TabletWifi.on(act))) {
                // the phone's hotspot cannot be reached while the tablet's own Wi-Fi is off: that comes first (after "Hotspot on" the
                // phone may well have done it, and Bluetooth, the only other way, is what the phone disturbs when it leaves airplane mode)
                banner.setVisibility(View.VISIBLE);
                bannerTitle.setText(Trouble.WIFI_OFF_TITLE);
                bannerText.setText(Trouble.wifiOffText(k, s.btTried, linkOk ? "" : linkWords()));
                bannerMain.setText("Switch Wi-Fi on");
                bannerMain.setOnClickListener(v -> joinHotspot(false));
                bannerMain.setEnabled(true);
                bannerOther.setVisibility(View.VISIBLE);
                bannerOther.setText("Ask again");
                bannerOther.setOnClickListener(v -> askNow()); // a press: this one may switch the tablet's Bluetooth on
                return;
            }
            String text = Trouble.text(k, Reach.BLUETOOTH.equals(s.via), s.btTried, linkOk ? "" : linkWords());
            if (k == Trouble.Kind.PHONE_ERROR) {
                text += " The " + PHONE + " tab has \"Update phone from this tablet\".";
            }
            banner.setVisibility(View.VISIBLE);
            bannerTitle.setText(Trouble.title(k));
            bannerText.setText(text);
            bannerMain.setText(Trouble.button(k));
            bannerMain.setOnClickListener(v -> askNow()); // a press: this one may switch the tablet's Bluetooth on
            bannerMain.setEnabled(true);
            if (Trouble.offersRestart(k)) {
                bannerOther.setVisibility(View.VISIBLE);
                bannerOther.setText("After a phone restart");
                bannerOther.setOnClickListener(v -> act.openTab(PHONE));
            } else {
                bannerOther.setVisibility(View.GONE);
            }
            return;
        }
        LinkState.Kind link = BtLink.state(act);
        if (s.phone != null && s.phone.has("bt") && LinkState.saidOnHome(link) && !BtLink.offerHidden(act)) {
            // On the hotspot, and the way to reach the phone WITHOUT the hotspot is not there: say so while it is easy to mend.
            // (Not to a phone app from before the link; which states of the link are worth a card: LinkState.saidOnHome.)
            banner.setVisibility(View.VISIBLE);
            if (link == LinkState.Kind.NO_ADDRESS || link == LinkState.Kind.NOT_ALLOWED) {
                bannerTitle.setText("Reach the phone when its hotspot is off");
                bannerText.setText("With the Bluetooth link the tablet can switch the phone's hotspot on and off, so the hotspot "
                        + "only runs while you use it. Setting it up is one button in " + SETTINGS + ".");
                bannerMain.setText("Set it up");
            } else {
                bannerTitle.setText("The Bluetooth link is not ready");
                bannerText.setText(linkWords() + " Without that link, a hotspot that is switched off can only be switched "
                        + "on again at the phone.");
                bannerMain.setText("Open " + SETTINGS);
            }
            bannerMain.setOnClickListener(v -> act.openTab(SETTINGS));
            bannerMain.setEnabled(true);
            bannerOther.setVisibility(View.VISIBLE);
            bannerOther.setText("Not now");
            bannerOther.setOnClickListener(v -> {
                BtLink.hideOffer(act); // hides this card and nothing else: the link's own switch is in Settings and stays as it is
                banner.setVisibility(View.GONE);
            });
            return;
        }
        banner.setVisibility(View.GONE);
    }

    private void paintPhone(boolean stale) {
        if (lastPhone == null || mBat == null) {
            return;
        }
        int bat = lastPhone.optInt("bat", -1);
        boolean chg = lastPhone.optBoolean("chg", false);
        StringBuilder bsub = new StringBuilder(chg ? "Charging" : "On battery");
        if (lastPhone.has("tmp")) {
            bsub.append(String.format(Locale.US, " · %.0f°C", lastPhone.optDouble("tmp")));
        }
        int bcol = stale ? Ui.GREY : (bat >= 50 ? Ui.GREEN : (bat >= 20 ? Ui.AMBER : Ui.RED));
        mBat.set("Phone battery", bat >= 0 ? bat + "%" : "--", bsub.toString(),
                -1, bat >= 0 ? bat / 100f : 0f, bcol);

        int lvl = lastPhone.optInt("lvl", -1);
        StringBuilder csub = new StringBuilder(lastPhone.optString("net", "?"));
        if (lastPhone.has("dbm")) {
            csub.append(" · ").append(lastPhone.optInt("dbm")).append(" dBm");
        }
        mCell.set("Phone cell signal", Ui.quality(lvl), csub.toString(),
                lvl, -1f, stale ? Ui.GREY : Ui.levelColor(lvl));
    }

    /**
     * The headset line of the Switches card: the headset that is connected to the phone and its battery, from the live picture of the
     * phone's calls (which the app already holds while calls are used); nothing at all for a tablet whose calls do not work.
     */
    private void paintHeadset() {
        CallWatch w = act.callWatch();
        Calls.Now n = w == null ? null : w.latest();
        boolean show = n != null && w.status() == CallWatch.OK;
        fHeadset.view.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) {
            return;
        }
        if (n.headset.isEmpty()) {
            fHeadset.set("not connected to the phone", Ui.DIM);
        } else if (BatteryRules.known(n.headsetBattery)) {
            BatteryRules.Band b = BatteryRules.band(n.headsetBattery);
            fHeadset.set(n.headset + " · " + BatteryRules.percent(n.headsetBattery), b == BatteryRules.Band.GOOD ? Ui.GREEN
                    : b == BatteryRules.Band.OK ? Ui.FG : b == BatteryRules.Band.LOW ? Ui.AMBER : Ui.RED);
        } else {
            fHeadset.set(n.headset + " · battery not shown", Ui.FG);
        }
    }

    /** The three lines and the buttons of the Switches card, from the phone's last status. */
    private void paintSwitches() {
        if (fHotspot == null) {
            return;
        }
        if (fast != null) {
            fast.setHomeBusy(busy); // the Internet card's "Turn the hotspot on" waits while a switch of Home is on its way
        }
        paintHeadset();
        paintDial();
        JSONObject p = lastPhone;
        // A phone app from before these switches says neither "hs" nor "bt". A newer one always says "bt", and leaves "hs" out
        // only when it cannot tell whether its hotspot is on: that is "not known", never "off".
        boolean newApp = p != null && p.has("bt");
        Boolean hs = p == null ? null : Call.flag(p, "hs");
        Boolean scr = p == null ? null : Call.flag(p, "scr");
        if (p == null) {
            fHotspot.set("--", Ui.DIM);
            fScreen.set("--", Ui.DIM);
            fAirplane.set("--", Ui.DIM);
            fLocation.set("--", Ui.DIM);
            fSaver.set("--", Ui.DIM);
            fAndroid.set("--", Ui.DIM);
        } else {
            // (values from a phone that no longer answers are the last ones seen: shown, but not lit)
            if (hs != null) {
                fHotspot.set(hs ? "on" : "off", hs && reachable ? Ui.GREEN : Ui.DIM);
            } else {
                fHotspot.set(newApp ? "not known" : "update the phone's app", newApp ? Ui.DIM : Ui.AMBER);
            }
            if (scr != null) {
                fScreen.set(scr ? "on" : "off", scr && reachable ? Ui.FG : Ui.DIM);
            } else {
                fScreen.set("--", Ui.DIM);
            }
            Boolean air = Call.flag(p, "air");
            fAirplane.set(air == null ? "--" : air ? "on" : "off", air != null && air && reachable ? Ui.FG : Ui.DIM);
            Boolean loc = Call.flag(p, "loc");
            if (loc != null) {
                fLocation.set(loc ? "on" : "off", loc && reachable ? Ui.FG : Ui.DIM);
            } else {
                fLocation.set(p.has("deep") ? "not known" : "update the phone's app", p.has("deep") ? Ui.DIM : Ui.AMBER);
            }
            fSaver.set(SaverPlan.homeFact(p.optBoolean("eco", false), p.optBoolean("ecoAuto", true), p.optInt("priv", -1)),
                    reachable ? Ui.FG : Ui.DIM);
            // Android's own Battery saver is another thing than LinkMeter's saver: what ANDROID says, said apart
            Boolean option = Call.flag(p, "ecoSys");
            if (option == null) {
                fAndroid.set(PhoneTabRules.ANDROID_SAVER_OLD_APP, reachable ? Ui.AMBER : Ui.DIM);
            } else {
                SystemSaver.Line l = SystemSaver.fact(Call.flag(p, "psm"), option.booleanValue(), p.optBoolean("esys", false),
                        p.optBoolean("eco", false), p.optString("psmHs", SystemSaver.HS_NONE));
                fAndroid.set(l.text, Ui.tone(l.tone, reachable));
            }
        }
        // Not known (a newer phone app that cannot tell): both hotspot buttons. An older app: the old guess, on when the
        // phone is reached through a network.
        boolean both = hs == null && newApp;
        // (a tablet that is on no Wi-Fi network and has not reached the phone: what the phone said last is old, and "on" is what is wanted)
        boolean cutOff = !reachable && Net.wifi(act) == null;
        hotspotButtonTurnsOff = !both && !cutOff && (hs != null ? hs : p != null && !Reach.BLUETOOTH.equals(lastVia));
        boolean screenOn = scr == null || scr;
        bHotspot.setText(turningOn ? "Turning on…" : hotspotButtonTurnsOff ? "Hotspot off" : "Hotspot on");
        unknownRow.setVisibility(both ? View.VISIBLE : View.GONE);
        bScreen.setText(screenOn ? "Sleep screen" : "Wake screen");
        String need = p == null ? "" : needs(p);
        boolean can = reachable && !busy && p != null && need.isEmpty();
        if (bannerSends) {
            bannerMain.setEnabled(canTurnOn());
        }
        bHotspot.setEnabled(hotspotButtonTurnsOff ? can : canTurnOn());
        bHotspotOff.setEnabled(can);
        bScreen.setEnabled(can);
        bStandby.setEnabled(can && (hs == null || hs || screenOn));
        paintWarp(p, can);
        // Made from the status every time, not kept as a message: it goes away by itself once Shizuku is running again.
        tNeed.setText(need);
        tNeed.setVisibility(reachable && !need.isEmpty() ? View.VISIBLE : View.GONE);
    }

    /**
     * May "Hotspot on" be pressed? Also while the phone has not answered yet (or not this time), as long as there is a way to it: the request
     * then waits for the link, instead of the user. A phone that answers but cannot switch (no Shizuku) says so beside the greyed button.
     */
    private boolean canTurnOn() {
        return !busy && (reachable ? lastPhone != null && needs(lastPhone).isEmpty() : BtLink.ready(act) || Net.wifi(act) != null);
    }

    /** The WARP switch shows what the phone last said, never what was pressed: a press that came to nothing goes back by itself. */
    private void paintWarp(JSONObject p, boolean can) {
        JSONObject w = p == null ? null : p.optJSONObject("warp");
        warp.view.setVisibility(w == null ? View.GONE : View.VISIBLE);
        if (w == null) {
            return;
        }
        String st = w.optString("st", WarpRules.NOT_KNOWN);
        boolean may = can && WarpRules.usable(st);
        if (warping) {
            warp.show(warpWanted, warpPressed); // (the screen may have been built anew since the press)
            warp.sub.setText(warpWanted ? "Connecting…" : "Disconnecting…");
        } else {
            warp.show(WarpRules.shownOn(st), warpPressed);
            warp.sub.setText(WarpRules.words(st, Cfg.fastWanted(act) && FastVpn.state == FastVpn.State.ON));
        }
        warp.sw.setEnabled(may);
        warp.view.setEnabled(may);
    }

    /** The phone's own answer says it is done: the switch keeps showing that until the next status, instead of going back and forth. */
    private void saidWarp(boolean on) {
        JSONObject w = lastPhone == null ? null : lastPhone.optJSONObject("warp");
        if (w != null) {
            try {
                w.put("st", on ? WarpRules.ON : WarpRules.OFF);
            } catch (JSONException ignored) {
                // the next status says it
            }
        }
    }

    private void warpPressed(boolean on) {
        if (busy) {
            paintSwitches(); // (the line is greyed then: this press came in the same moment)
            return;
        }
        warping = true;
        warpWanted = on;
        send(on ? "warp_on" : "warp_off", on ? "Switching WARP on" : "Switching WARP off", 45000);
    }

    private void setAction(String s, boolean ok) {
        actionMsg = s;
        actionOk = ok;
        if (tAction != null) {
            tAction.setText(s);
            tAction.setTextColor(ok ? Ui.DIM : Ui.AMBER);
            tAction.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    // ------------------------------------------------------------------------------------------------ the switches

    /** "Hotspot on", from every button of this screen. The phone's half and the tablet's ({@link HotspotJoin}) start together. */
    private void turnOn() {
        if (busy) {
            return;
        }
        turningOn = true;
        joinOnly = false;
        turnSent = false;
        turnedAt = SystemClock.elapsedRealtime();
        turnFromAirplane = lastPhone != null && lastPhone.optBoolean("air", false);
        bannerNoteAt = turnedAt - NOTE_MS; // an older line on the card is not about this press
        send("hotspot_on", "Switching the hotspot on", 45000);
        join.start(Cfg.wifiFollow(act), false, false);
        paintCard();
    }

    private void send(final String action, String label, int readMs) {
        if (busy) {
            return; // one switch at a time: the one on its way (or the Bluetooth check before one) is named on the screen
        }
        touched();
        busy = true;
        // Does the tablet's own Wi-Fi go OFF with this switch (TabletWifiRules; on is HotspotJoin's)? Decided now, from what is true now; done
        // only once the phone's switch is settled. If the phone answered over the Wi-Fi at the last look, the network the tablet is on IS its
        // hotspot.
        wifiWish = turningOn ? TabletWifiRules.Wish.NONE : TabletWifiRules.atPress(Cfg.wifiFollow(act), action, TabletWifi.on(act));
        wifiNetworkAtPress = Reach.WIFI.equals(lastVia) ? TabletWifi.network(act) : TabletWifiRules.NO_NETWORK;
        paintSwitches();
        setAction(label + "…", true);
        Call.run(act, "POST", "/act?name=" + action, readMs, (ok, text, json) -> {
            // "later": the phone answered BEFORE acting, because the action takes away the link it was asked over. That answer
            // only means "sent"; what became of the switch is read from the status.
            boolean sentOnly = ok && json != null && json.optBoolean("later", false);
            // "Hotspot on" takes the phone longer from airplane mode (it ends that, waits for its radio, then starts the hotspot). Over Bluetooth
            // it answers "sent" only then, whatever the last status said.
            turnFromAirplane = turnFromAirplane || turningOn && sentOnly && Reach.BLUETOOTH.equals(Call.lastVia(act));
            if (ok && TabletWifiRules.wishOf(action) == TabletWifiRules.Wish.OFF && !join.covers()) {
                join.stop(JoinRules.End.NOTHING); // the hotspot goes off (or is off): nothing to join any more
            }
            FollowUp f = sentOnly ? FollowUp.of(action, turnFromAirplane) : null;
            Handler h = bg;
            if (f != null && polling && h != null) {
                follow = f;
                followSince = SystemClock.elapsedRealtime();
                following = true;
                turnSent = true;
                setAction("Sent. Looking at the phone's status to see what it did…", true);
                synchronized (chain) {
                    h.removeCallbacks(pollTask);
                    h.postDelayed(pollTask, FollowUp.EVERY_MS);
                }
                paintCard();
                paintSwitches(); // the call is over: only the status is read now
                return;
            }
            if (warping && ok && !sentOnly) {
                saidWarp(action.equals("warp_on"));
            }
            boolean wasOn = turningOn;
            busy = false;
            turningOn = false;
            warping = false;
            setAction(text, ok); // a switch that did not move comes back as an error: shown in the warning colour
            if (wasOn && ok && !sentOnly) {
                join.phoneOn();
            } else if (wasOn && !ok) {
                note(text); // on the card, where the button is
                if (!Reach.mayBeDone(text)) {
                    join.stop(JoinRules.End.REFUSED); // (a lost answer is no "no": the tablet goes on looking for its own time)
                }
            }
            paintCard();
            paintSwitches();
            // look again now and a little later: a hotspot takes a few seconds to come up or go down
            askNow();
            act.ui.postDelayed(this::askNow, 4000);
            // a "Sent" is not a result (the screen may have been left before it could be followed): only a final answer that was
            // ok says the phone did it (over Bluetooth the phone answers after acting)
            settleWifi(ok && !sentOnly, text);
        });
    }

    /** The tablet stopped looking for the hotspot: joined, or why not. */
    private void joinOver(JoinRules.End why) {
        String said = JoinRules.endWords(why);
        if (!said.isEmpty()) {
            note(said);
        }
        if (why == JoinRules.End.JOINED) {
            // the phone can be asked over its hotspot now, once the two have settled: the card stays as it is until that answer
            act.ui.postDelayed(this::askNow, WifiBackRules.SETTLE_MS);
            paintTurning();
            return;
        }
        paintCard();
    }

    /** The follow-up of a "sent" switch is over: its last word. */
    private void endFollow(String text, boolean ok) {
        follow = null;
        following = false;
        busy = false;
        turningOn = false;
        warping = false;
        setAction(text, ok);
        paintSwitches();
    }

    /**
     * The phone's switch is settled: now the tablet's own Wi-Fi, if it goes with the switch (TabletWifiRules decides, from what is
     * true NOW). confirmed: the phone said it moved, or its status showed it. A switch that did not move, or that nobody
     * confirmed because the screen was left, leaves the tablet's Wi-Fi alone. What became of the Wi-Fi is added to the line that
     * already tells what the phone did.
     */
    private void settleWifi(boolean confirmed, final String phoneSaid) {
        TabletWifiRules.Wish wish = wifiWish;
        long before = wifiNetworkAtPress;
        wifiWish = TabletWifiRules.Wish.NONE;
        wifiNetworkAtPress = TabletWifiRules.NO_NETWORK;
        if (wish == TabletWifiRules.Wish.NONE) {
            return;
        }
        final TabletWifiRules.Verdict v = TabletWifiRules.atResult(wish, confirmed, TabletWifi.on(act), before, TabletWifi.network(act));
        if (v == TabletWifiRules.Verdict.NOTHING) {
            return;
        }
        if (v == TabletWifiRules.Verdict.LEAVE_ON_OTHER_NETWORK) {
            addWifiWords(phoneSaid, TabletWifiRules.words(v, TabletWifiRules.Way.DONE), true);
            return;
        }
        // (the panel opens only while the app is in front: Android 10 lets an app open a screen only then, and nobody would see it)
        TabletWifi.set(act, false, act::inFront,
                way -> addWifiWords(phoneSaid, TabletWifiRules.words(v, way), TabletWifiRules.good(true, way)));
    }

    /**
     * The card's "Switch Wi-Fi on" and "Wi-Fi settings": the tablet's half alone, for a hotspot that is on (or that cannot be asked about).
     * page: Android's Wi-Fi settings are what was asked for, whatever else would do.
     */
    private void joinHotspot(boolean page) {
        touched();
        joinOnly = true;
        // the user's own press wins over an automatic step that still waits for the phone (a Hotspot off's "Wi-Fi off")
        wifiWish = TabletWifiRules.Wish.NONE;
        wifiNetworkAtPress = TabletWifiRules.NO_NETWORK;
        bannerNoteAt = SystemClock.elapsedRealtime() - NOTE_MS;
        turnedAt = SystemClock.elapsedRealtime();
        join.start(true, lastSnap != null && lastSnap.phone != null && Boolean.TRUE.equals(Call.flag(lastSnap.phone, "hs")), page);
    }

    /** Writes the line under the card's words (see {@link #bannerNote}); the card shows it when it is painted next. */
    private void note(String s) {
        if (bannerNote != null) {
            bannerNote.setText(s);
            bannerNoteAt = SystemClock.elapsedRealtime();
        }
    }

    /** Shows or hides the line under the card's words: only on a card it can be about, and only while it is recent. */
    private void showNote(boolean here) {
        if (bannerNote == null) {
            return;
        }
        boolean fresh = SystemClock.elapsedRealtime() - bannerNoteAt < NOTE_MS && bannerNote.getText().length() > 0;
        bannerNote.setVisibility(here && fresh ? View.VISIBLE : View.GONE);
    }

    /** Adds the Wi-Fi sentence to the phone's result line, unless a newer line has taken its place meanwhile. */
    private void addWifiWords(String phoneSaid, String wifiSaid, boolean ok) {
        if (!actionMsg.equals(phoneSaid) || wifiSaid.isEmpty()) {
            return;
        }
        setAction(TabletWifiRules.join(phoneSaid, wifiSaid), actionOk && ok);
    }

    private void hotspotPressed() {
        if (hotspotButtonTurnsOff) {
            confirmOff(false);
        } else {
            turnOn();
        }
    }

    private void screenPressed() {
        if (busy) {
            return;
        }
        touched();
        boolean on = lastPhone == null || lastPhone.optBoolean("scr", true);
        busy = true;
        paintSwitches();
        setAction(on ? "Putting the phone's screen to sleep…" : "Waking the phone's screen…", true);
        Call.run(act, "POST", on ? PhonePower.SLEEP : PhonePower.WAKE, 20000, (ok, text, json) -> {
            busy = false;
            setAction(text, ok);
            paintSwitches();
            askNow();
        });
    }

    /**
     * "Hotspot off" or Standby was pressed. With the hotspot off, Bluetooth is the only way back to the phone, so before
     * anything is sent the tablet CALLS the phone over Bluetooth, now. A stored address, or a link that worked yesterday, proves
     * nothing about this moment (the phone's Bluetooth may be off, the phone out of range). Only if that call is answered does
     * the question say the hotspot can be switched on again from here; otherwise it says the phone may have to be picked up,
     * with the reason, and leaves the choice to the user.
     */
    private void confirmOff(final boolean standby) {
        if (busy) {
            return;
        }
        touched();
        join.noPage();
        if (!BtLink.ready(act)) {
            askOff(standby, false, linkWords()); // there is nothing to call: say why
            return;
        }
        busy = true;
        paintSwitches();
        setAction("Checking the Bluetooth link…", true);
        LinkCheck.run(act, why -> {
            busy = false;
            setAction("", true);
            paintSwitches();
            if (polling && fHotspot != null) { // this screen is still the one on show
                askOff(standby, why.isEmpty(), why);
            }
        });
    }

    private void askOff(final boolean standby, boolean linkWorks, String why) {
        // "Hotspot off" in its deep form (location off, airplane mode on, screen off) only when the user wants it, this phone's app
        // knows it, and the Bluetooth link just answered: airplane mode takes Bluetooth away on this phone, so the phone only stays
        // in it while Bluetooth can stay on, and the tablet only asks for it while it knows the way back works.
        boolean phoneKnows = lastPhone != null && lastPhone.has("deep");
        boolean wanted = Cfg.deepSleep(act);
        final boolean deep = !standby && wanted && phoneKnows && linkWorks;
        String what = standby
                ? "The phone's hotspot and its screen go off. The phone stays on and can still take calls and texts."
                : deep
                ? "The phone's hotspot goes off, then location goes off (if it is on), airplane mode goes on and the screen goes off, so "
                + "the phone uses almost no battery. In airplane mode it gets no calls or texts."
                : "The phone's hotspot goes off, and the tablet loses its internet.";
        String back = deep
                ? "The phone answered over Bluetooth just now, and it only stays in airplane mode while Bluetooth can stay on, so "
                + "\"Hotspot on\" from this tablet can wake it: it ends airplane mode and switches the hotspot on, and leaves location "
                + "and the screen alone. That works as long as the phone stays in Bluetooth range."
                : linkWorks
                ? "The phone answered over Bluetooth just now, so " + (standby ? "it can be woken" : "the hotspot can be switched "
                + "on again") + " from this tablet with \"Hotspot on\", as long as the phone stays in Bluetooth range."
                : "After this the phone may have to be picked up to switch its hotspot on again, because Bluetooth is then the "
                + "only way to it from this tablet.\n\n" + why;
        String extra = "";
        if (!standby && !deep && wanted) {
            extra = !phoneKnows
                    ? "\n\nThis phone's app is older, so it only switches the hotspot off. Update it (" + PHONE + " tab) to get location, "
                    + "airplane mode and the screen with it."
                    : !linkWorks
                    ? "\n\nLocation, airplane mode and the screen are left alone this time: with no working Bluetooth link the tablet could "
                    + "not wake the phone again."
                    : "";
        }
        String go = (standby ? "Standby" : "Turn it off") + (linkWorks ? "" : " anyway");
        CallWatch cw = act.callWatch();
        String onCall = cw != null && cw.status() == CallWatch.OK && cw.lead() != null
                ? "A CALL IS ON. " + (deep ? "Airplane mode would end it." : "The call goes on (the phone makes it), but this tablet loses its "
                + "internet and so its view of the call.") + "\n\n" : "";
        AlertDialog.Builder b = new AlertDialog.Builder(act)
                .setTitle(standby ? "Put the phone on standby?" : "Turn the hotspot off?")
                .setMessage(onCall + what + "\n\n" + back + extra)
                .setPositiveButton(go, (d, w) -> {
                    if (standby) {
                        send("standby", "Putting the phone on standby", 60000);
                    } else if (deep) {
                        send("hotspot_off_deep", "Putting the phone to sleep", 60000);
                    } else {
                        send("hotspot_off", "Switching the hotspot off", 45000);
                    }
                });
        if (deep) {
            b.setNeutralButton("Hotspot only", (d, w) -> send("hotspot_off", "Switching the hotspot off", 45000));
        }
        b.setNegativeButton("Cancel", null).show();
    }
}
