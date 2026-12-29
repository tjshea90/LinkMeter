package com.tj.linkmeter;

import android.app.AlertDialog;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The tablet's "Phone" tab: the controls for the phone that Home does not have (the phone's Wi-Fi, the battery saver, Restart and
 * Power off, the app update, Restore everything, the safety check, and the steps after a restart of the phone), in the app's small
 * design system. The class keeps its old name: PhoneTab is the phone's own screen.
 *
 * It asks the phone for its status when it is shown and again after each press, and for nothing else: no timer runs while nothing
 * is happening, and nothing is sent while the tab is hidden. A switch that takes the link away (Restart, Power off, the phone's
 * Wi-Fi) is answered "Sent" before the phone acts; the tab then looks at the status ({@link FollowUp}) and says what became of it.
 * The last answer stays in a strip at the bottom of the screen and is kept when the tab is rebuilt.
 */
final class ControlTab extends Tab {
    // ---- what the phone last said
    private JSONObject lastPhone;
    private String lastVia = "";
    private boolean reachable;
    /** The tab has had one answer or one miss: before that there is nothing to say about reaching the phone. */
    private boolean heard;
    private Trouble.Kind trouble;
    private boolean btTried;
    private String troubleError = "";

    // ---- what the tab is doing
    /** The tab is on screen: nothing it started later may do work while it is hidden. */
    private boolean shown;
    /** A request is out: the buttons wait, so nothing is sent twice. */
    private boolean busy;
    private boolean asking;
    /** When the question that is out began, and which question is the newest: a question that never came back (a Bluetooth connect that hung) must not stop every later look. */
    private long askedAt;
    private int askSeq;
    private static final long ASK_STUCK_MS = 12_000;
    private FollowUp follow;
    private long followSince;
    /** Counts the follow-ups, so that a look from one that has ended cannot go on. */
    private int followGen;
    private boolean moreOpen;
    /** A question is on the screen: a second tap on the same button must not stack another one (confirming both would send twice). */
    private boolean questionOpen;
    private long ownCode = -2;
    /** Volume presses sent and not answered yet (a few may be in flight: each is one step, the phone does them in turn). */
    private int volPending;
    private final CallWatch.Listener volListener = w -> paintVolume();

    // ---- the last answer, kept across a rebuild of the views (a tab is rebuilt each time it is shown)
    private String resultWhat = "";
    private String resultText = "";
    private boolean resultOk = true;
    private boolean resultWorking;

    // ---- views
    private Ui.ResultBar bar;
    private ScrollView scroll;
    private TextView chip;
    private TextView status;
    private LinearLayout banner;
    private TextView bannerTitle;
    private TextView bannerText;
    private Button bannerMain;
    private Button bannerOther;
    private boolean bannerSends;
    private PhoneTabRules.Banner bannerKind = PhoneTabRules.Banner.NONE;
    private Ui.Fact fVolHeadset;
    private VolumeView volMedia;
    private VolumeView volCall;
    private TextView tVolNote;
    private Ui.Fact fSaver;
    private Ui.Choice saver;
    private Ui.Fact fAndroid;
    private Ui.Choice androidSaver;
    private TextView tCurrent;
    private Ui.Fact fWifi;
    private Button bWifiOn;
    private Button bWifiOff;
    private Ui.Fact fAirplane;
    private Ui.Fact fLocation;
    private Button bLocOn;
    private Button bLocOff;
    private Button bRestart;
    private Button bPoweroff;
    private Button bRestore;
    private Button bSafety;
    private LinearLayout bootCard;
    private BootSection boot;
    private Ui.Fact fOwn;
    private Ui.Fact fPhoneApp;
    private TextView tLastUpdate;
    private TextView tUpdateNote;
    private Button bUpdate;
    private Button bMore;
    private LinearLayout moreCard;
    private Ui.Choice band;
    private Ui.Choice channel;
    private Button bRestartHotspot;
    private Button bPrepare;
    private Button bProbe;

    ControlTab(MainActivity a) {
        super(a);
    }

    /** On screen this tab is "Phone". The class keeps its name: PhoneTab is the phone's own screen. */
    @Override
    String title() {
        return PHONE;
    }

    @Override
    Icons.Kind icon() {
        return Icons.Kind.PHONE;
    }

    // ------------------------------------------------------------------------------------------------ the screen

    @Override
    View build() {
        LinearLayout col = Ui.column(act);
        bar = new Ui.ResultBar(act);

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.title(act, PHONE), Ui.weight());
        chip = Ui.chip(act, "Looking…", Ui.GREY);
        head.addView(chip);
        col.addView(head);
        status = Ui.text(act, "Looking for the phone…", 13, Ui.DIM, false);
        col.addView(status, Ui.lp(act, 2));

        // Only shown when it has something to say.
        banner = Ui.card(act);
        bannerTitle = Ui.headline(act, "");
        banner.addView(bannerTitle);
        bannerText = Ui.hint(act, "");
        banner.addView(bannerText, Ui.lp(act, 2));
        bannerMain = Ui.primary(act, "", null);
        bannerOther = Ui.button(act, "", null);
        banner.addView(Ui.row(act, bannerMain, bannerOther), Ui.lp(act, 8));
        banner.setVisibility(View.GONE);
        col.addView(banner, Ui.lp(act, 10));

        LinearLayout vol = Ui.card(act, "Headset volume", "Changes the volume of the Bluetooth headset that is connected to the phone, one step "
                + "at a time, like the phone's own volume keys. The phone's speaker is never touched.");
        fVolHeadset = new Ui.Fact(act, "Headset");
        vol.addView(fVolHeadset.view, Ui.lp(act, 8));
        volMedia = new VolumeView(act, false, VolumeRules.shortName(Calls.STREAM_MEDIA), by -> volumeStep(Calls.STREAM_MEDIA, by));
        vol.addView(volMedia, Ui.lp(act, 8));
        volCall = new VolumeView(act, false, VolumeRules.shortName(Calls.STREAM_CALL), by -> volumeStep(Calls.STREAM_CALL, by));
        vol.addView(volCall, Ui.lp(act, 10));
        tVolNote = Ui.hint(act, "");
        vol.addView(tVolNote, Ui.lp(act, 6));
        col.addView(vol, Ui.lp(act, 10));

        LinearLayout bat = Ui.card(act, "Battery", PhoneTabRules.SAVER_CARD_HINT);
        fSaver = new Ui.Fact(act, "LinkMeter's saver");
        bat.addView(fSaver.view, Ui.lp(act, 8));
        saver = new Ui.Choice(act, new String[] {"Automatic", "Off"}, -1, i -> send(i == 0 ? "eco_auto_on" : "eco_auto_off",
                i == 0 ? "Switching LinkMeter's saver to Automatic" : "Switching LinkMeter's saver off", 45000));
        bat.addView(saver.view, Ui.lp(act, 8));
        fAndroid = new Ui.Fact(act, "Android's Battery saver");
        bat.addView(fAndroid.view, Ui.lp(act, 8));
        androidSaver = new Ui.Choice(act, new String[] {"Also switch on", "Leave alone"}, -1, i -> send(
                i == 0 ? SystemSaver.ACTION_ON : SystemSaver.ACTION_OFF,
                i == 0 ? "Switching Android's own Battery saver on with LinkMeter's saver" : "Leaving Android's own Battery saver alone", 60000));
        bat.addView(androidSaver.view, Ui.lp(act, 8));
        bat.addView(Ui.hint(act, PhoneTabRules.ANDROID_SAVER_HINT), Ui.lp(act, 8));
        tCurrent = Ui.text(act, "", 13, Ui.FG, false);
        tCurrent.setVisibility(View.GONE);
        bat.addView(tCurrent, Ui.lp(act, 8));
        bat.addView(Ui.hint(act, "Standby on " + HOME + " saves the most: it switches the phone's hotspot and screen off. "
                + "4G only (in the " + SIGNAL + " tab) also saves battery."), Ui.lp(act, 6));
        col.addView(bat, Ui.lp(act, 10));

        LinearLayout sw = Ui.card(act, "Switches", null);
        fWifi = new Ui.Fact(act, "Phone's Wi-Fi");
        sw.addView(fWifi.view, Ui.lp(act, 8));
        bWifiOn = Ui.button(act, "Wi-Fi on", v -> wifiPressed(true));
        bWifiOff = Ui.button(act, "Wi-Fi off", v -> wifiPressed(false));
        sw.addView(Ui.row(act, bWifiOn, bWifiOff), Ui.lp(act, 10));
        fLocation = new Ui.Fact(act, "Phone's location");
        sw.addView(fLocation.view, Ui.lp(act, 8));
        bLocOn = Ui.button(act, "Location on", v -> send("location_on", "Switching the phone's location on", 30000));
        bLocOff = Ui.button(act, "Location off", v -> send("location_off", "Switching the phone's location off", 30000));
        sw.addView(Ui.row(act, bLocOn, bLocOff), Ui.lp(act, 10));
        fAirplane = new Ui.Fact(act, "Phone's airplane mode");
        sw.addView(fAirplane.view, Ui.lp(act, 6));
        sw.addView(Ui.hint(act, "Hotspot, screen and Standby are on " + HOME + ". \"Hotspot off\" there also switches location off and "
                + "airplane mode on; \"Hotspot on\" ends airplane mode and leaves location alone, so location goes back on here. "
                + "Airplane mode alone has no button: the tablet could not wake the phone out of it."), Ui.lp(act, 6));
        col.addView(sw, Ui.lp(act, 10));

        LinearLayout pw = Ui.card(act, "Power", "For every day, Standby on " + HOME + " is better: the tablet can wake the phone "
                + "again. Restart and Power off cannot be undone from the tablet.");
        bRestart = Ui.danger(act, "Restart", v -> askRestart());
        bPoweroff = Ui.danger(act, "Power off", v -> askPowerOff());
        pw.addView(Ui.row(act, bRestart, bPoweroff), Ui.lp(act, 10));
        col.addView(pw, Ui.lp(act, 10));

        LinearLayout fix = Ui.card(act, "If something breaks", "Works over the hotspot and over Bluetooth, even when the phone has "
                + "no mobile data.");
        bRestore = Ui.primary(act, "Restore everything", v -> send("restore", "Putting everything back", 90000));
        bSafety = Ui.button(act, "Safety check", v -> send("safety", "Checking the phone", 40000));
        fix.addView(bRestore, Ui.lp(act, 10));
        fix.addView(bSafety, Ui.lp(act, 4));
        col.addView(fix, Ui.lp(act, 10));

        bootCard = Ui.card(act);
        boot = new BootSection(act);
        boot.build(bootCard); // start the phone after a restart: the tablet's hotspot, wireless debugging, Shizuku, the swap
        col.addView(bootCard, Ui.lp(act, 10));

        LinearLayout app = Ui.card(act, "Phone app", null);
        fOwn = new Ui.Fact(act, "This tablet");
        fPhoneApp = new Ui.Fact(act, "Phone");
        app.addView(fOwn.view, Ui.lp(act, 8));
        app.addView(fPhoneApp.view, Ui.lp(act, 6));
        tLastUpdate = Ui.hint(act, "");
        tLastUpdate.setVisibility(View.GONE);
        app.addView(tLastUpdate, Ui.lp(act, 6));
        bUpdate = Ui.button(act, "Update the phone", v -> updatePhone());
        app.addView(bUpdate, Ui.lp(act, 10));
        tUpdateNote = Ui.hint(act, "");
        app.addView(tUpdateNote, Ui.lp(act, 6));
        col.addView(app, Ui.lp(act, 10));

        bMore = Ui.quiet(act, moreOpen ? "Less" : "More", v -> toggleMore());
        col.addView(bMore, Ui.lp(act, 10));
        moreCard = Ui.card(act, "Hotspot Wi-Fi band", "Experimental: this phone may keep its own setting. Pick a band, then restart "
                + "the hotspot to use it. The answer says whether the phone kept your choice.");
        band = new Ui.Choice(act, new String[] {"2.4 GHz", "5 GHz", "Either"}, -1, i -> send(i == 0 ? "hotspot_band_2"
                : i == 1 ? "hotspot_band_5" : "hotspot_band_auto", "Setting the hotspot band", 40000));
        moreCard.addView(band.view, Ui.lp(act, 8));
        moreCard.addView(Ui.hint(act, "Channel on 2.4 GHz. Channels 1, 6 and 11 are the three that do not overlap: if the link is slow or drops "
                + "where other Wi-Fi networks are close, try each (restart the hotspot, then the Speed tab). \"Auto\" is the phone's own choice."),
                Ui.lp(act, 6));
        channel = new Ui.Choice(act, new String[] {"Auto", "1", "6", "11"}, -1, i -> send(i == 0 ? "hotspot_channel_auto"
                : i == 1 ? "hotspot_channel_1" : i == 2 ? "hotspot_channel_6" : "hotspot_channel_11", "Setting the hotspot channel", 40000));
        moreCard.addView(channel.view, Ui.lp(act, 8));
        bRestartHotspot = Ui.button(act, "Restart hotspot", v -> askRestartHotspot());
        moreCard.addView(bRestartHotspot, Ui.lp(act, 8));
        moreCard.addView(Ui.divider(act));
        moreCard.addView(Ui.heading(act, "Setup and checks"), Ui.lp(act, 6));
        bPrepare = Ui.button(act, "Prepare phone", v -> send("setup", "Preparing the phone", 40000));
        bProbe = Ui.button(act, "Probe phone", v -> probe());
        moreCard.addView(Ui.row(act, bPrepare, bProbe), Ui.lp(act, 8));
        moreCard.addView(Ui.hint(act, "Prepare phone gives LinkMeter the permissions it needs on the phone. Probe phone lists what "
                + "the phone's shell answers, for finding out what it supports."), Ui.lp(act, 6));
        moreCard.setVisibility(moreOpen ? View.VISIBLE : View.GONE);
        col.addView(moreCard, Ui.lp(act, 10));

        // the last answer, if there is one (a tab is rebuilt when it is shown again)
        if (resultWorking) {
            bar.working(resultWhat);
        } else if (!resultText.isEmpty()) {
            bar.working(resultWhat);
            bar.show(resultText, resultOk);
        }
        View root = Ui.withResultBar(act, col, bar);
        scroll = col.getParent() instanceof ScrollView ? (ScrollView) col.getParent() : null;
        paintAll();
        return root;
    }

    @Override
    void onHide() {
        shown = false;
        CallWatch w = act.callWatch();
        if (w != null) {
            w.removeListener(volListener);
        }
        followGen++; // a look that is on its way ends here
        if (follow != null) {
            follow = null;
            busy = false;
            setResult(resultWhat, "Sent. LinkMeter stopped looking for the result when this tab was left. The values shown are the "
                    + "phone's latest answer, which may be from before.", true);
        }
        if (boot != null) {
            boot.onHide();
        }
    }

    @Override
    void onShow() {
        shown = true;
        CallWatch w = act.callWatch();
        if (w != null) {
            w.addListener(volListener); // the volume card shows the phone's live picture (the same one the Calls tab and the floating phone use)
            if (Cfg.callsWatch(act)) {
                w.wake();
            }
        }
        if (boot != null) {
            boot.onShow();
        }
        paintAll();
        asking = false; // back from another app: a question that was out then may be dead (the link changed meanwhile); ask afresh
        refreshStatus();
    }

    // ------------------------------------------------------------------------------------------------ asking the phone

    /** What one question found. Built on a short-lived thread, used on the UI thread. */
    private static final class Snap {
        JSONObject phone;
        String via = "";
        String error = "";
        Trouble.Kind trouble;
        boolean btTried;
    }

    private interface Got {
        void got(Snap s);
    }

    /** press: this question is the result of a button, so it may switch the tablet's Bluetooth on (a status read by itself may not). */
    private void askStatus(final boolean press, final Got g) {
        new Thread(() -> {
            Snap s = new Snap();
            try {
                Reach.Result res = Call.reach(act).call("GET", "/s", 4000, press);
                s.btTried = res.btTried;
                if (res.resp == null) {
                    s.error = res.error;
                    s.trouble = Trouble.of(false, 0, res.asked, res.btOff);
                } else {
                    s.via = res.via;
                    if (res.resp.code == 200) {
                        try {
                            s.phone = new JSONObject(res.resp.body);
                        } catch (JSONException e) {
                            s.error = "Couldn't read the phone's reply.";
                            s.trouble = Trouble.of(true, 200, true, false);
                        }
                    } else {
                        s.error = res.resp.code == 401 ? "The phone does not know this tablet."
                                : "The phone replied with an error (" + res.resp.code + ").";
                        s.trouble = Trouble.of(true, res.resp.code, true, false);
                    }
                }
            } catch (RuntimeException e) {
                // an escape from this thread would end the app
                s.error = "LinkMeter could not ask the phone (" + e + ").";
                s.trouble = Trouble.Kind.NO_ANSWER;
            }
            final Snap fs = s;
            act.ui.post(() -> g.got(fs));
        }, "linkmeter-phone-status").start();
    }

    /** One status read: when the tab is shown, and after each press. Never while hidden, never two at once. */
    private void refreshStatus() {
        if (!shown || askBusy()) {
            return;
        }
        asking = true;
        askedAt = SystemClock.elapsedRealtime();
        final int my = ++askSeq;
        askStatus(false, s -> {
            if (my != askSeq) {
                return; // a newer question was asked meanwhile: this answer is old
            }
            asking = false;
            noted(s);
        });
    }

    /** A question is out and not long overdue. */
    private boolean askBusy() {
        return asking && SystemClock.elapsedRealtime() - askedAt < ASK_STUCK_MS;
    }

    /** The user pressed "Ask again": this question may switch the tablet's Bluetooth on. */
    private void askAgain() {
        if (!shown || askBusy()) {
            return;
        }
        asking = true;
        askedAt = SystemClock.elapsedRealtime();
        final int my = ++askSeq;
        askStatus(true, s -> {
            if (my != askSeq) {
                return;
            }
            asking = false;
            noted(s);
        });
    }

    private void noted(Snap s) {
        heard = true;
        reachable = s.phone != null;
        trouble = s.trouble;
        btTried = s.btTried;
        troubleError = s.error;
        if (s.phone != null) {
            lastPhone = s.phone;
            lastVia = s.via;
        }
        if (shown) {
            paintAll();
        }
    }

    // ------------------------------------------------------------------------------------------------ painting

    private long ownCode() {
        if (ownCode == -2) {
            try {
                ownCode = act.getPackageManager().getPackageInfo(act.getPackageName(), 0).getLongVersionCode();
            } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                ownCode = -1;
            }
        }
        return ownCode;
    }

    private String ownVersion() {
        try {
            android.content.pm.PackageInfo pi = act.getPackageManager().getPackageInfo(act.getPackageName(), 0);
            return pi.versionName + " (code " + pi.getLongVersionCode() + ")";
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return "not known";
        }
    }

    private boolean overBluetooth() {
        return Reach.BLUETOOTH.equals(lastVia);
    }

    private void paintAll() {
        if (status == null) {
            return;
        }
        paintHeader();
        paintBanner();
        paintVolume();
        paintBattery();
        paintSwitches();
        paintApp();
        paintButtons();
    }

    private void paintHeader() {
        if (!heard) {
            Ui.paintChip(chip, "Looking…", Ui.GREY);
            status.setText("Looking for the phone…");
            status.setTextColor(Ui.DIM);
        } else if (reachable) {
            boolean bt = overBluetooth();
            Ui.paintChip(chip, bt ? "Bluetooth" : "Hotspot", bt ? Ui.ACCENT : Ui.GREEN);
            int priv = lastPhone.optInt("priv", -1);
            status.setText("Phone app " + PhoneTabRules.versionText(lastPhone.optString("vn", ""), lastPhone.optLong("vc", -1)) + ". "
                    + (priv == Priv.READY ? "Shizuku is ready." : priv == Priv.NO_PERM ? "Shizuku is running, but LinkMeter is not allowed in it yet."
                    : priv == Priv.OFF ? "Shizuku is not running." : ""));
            status.setTextColor(Ui.DIM);
        } else {
            Ui.paintChip(chip, "Not connected", Ui.AMBER);
            status.setText(troubleError.isEmpty() ? "The phone does not answer." : troubleError);
            status.setTextColor(Ui.AMBER);
        }
    }

    /** The card under the title: only when it has something to say, the first of the four that applies. */
    private void paintBanner() {
        JSONObject p = lastPhone;
        Boolean air = p == null ? null : Call.flag(p, "air");
        Boolean running = null;
        Boolean allowed = null;
        if (p != null && p.has("priv")) {
            int priv = p.optInt("priv", -1);
            running = Boolean.valueOf(priv != Priv.OFF);
            allowed = Boolean.valueOf(priv == Priv.READY);
        }
        long phoneCode = p == null ? -1 : p.optLong("vc", -1);
        bannerKind = !heard ? PhoneTabRules.Banner.NONE : PhoneTabRules.banner(reachable, air, running, allowed, phoneCode, ownCode());
        bannerSends = false;
        bannerOther.setVisibility(View.GONE);
        bannerMain.setVisibility(View.VISIBLE);
        banner.setVisibility(bannerKind == PhoneTabRules.Banner.NONE ? View.GONE : View.VISIBLE);
        switch (bannerKind) {
            case UNREACHABLE: {
                Trouble.Kind k = trouble != null ? trouble : Trouble.Kind.NO_ANSWER;
                boolean linkOk = BtLink.state(act) == LinkState.Kind.READY;
                String text = Trouble.text(k, overBluetooth(), btTried, linkOk ? "" : BtLink.words(act));
                if (k == Trouble.Kind.PHONE_ERROR) {
                    text += " \"Update the phone\" is further down in this tab.";
                }
                bannerTitle.setText(Trouble.title(k));
                bannerText.setText(text);
                bannerMain.setText(Trouble.button(k));
                bannerMain.setOnClickListener(v -> askAgain()); // a press: this one may switch the tablet's Bluetooth on
                if (Trouble.offersRestart(k)) {
                    bannerOther.setVisibility(View.VISIBLE);
                    bannerOther.setText("After a phone restart");
                    bannerOther.setOnClickListener(v -> showRestartCard());
                }
                break;
            }
            case AIRPLANE:
                bannerTitle.setText("Airplane mode is on");
                bannerText.setText("The phone's radios are off, so it has no mobile data and no hotspot.");
                bannerMain.setText("Switch it off");
                bannerMain.setOnClickListener(v -> send("airplane_off", "Switching airplane mode off", 20000));
                bannerSends = true;
                break;
            case SHIZUKU_OFF:
                bannerTitle.setText("Shizuku is not running on the phone");
                bannerText.setText("Most of the controls below need it. After a phone restart it has to be started again: the "
                        + "steps are further down, under After a phone restart.");
                bannerMain.setText("After a phone restart");
                bannerMain.setOnClickListener(v -> showRestartCard());
                break;
            case SHIZUKU_NOT_ALLOWED:
                bannerTitle.setText("LinkMeter is not allowed in Shizuku yet");
                bannerText.setText("Open LinkMeter on the phone itself and tap Allow in Shizuku. Most of the controls below need it.");
                bannerMain.setVisibility(View.GONE);
                break;
            case VERSION:
                bannerTitle.setText("The phone's app is a different version");
                bannerText.setText("Phone: " + PhoneTabRules.versionText(p.optString("vn", ""), phoneCode) + ". This tablet: "
                        + ownVersion() + ". Put the same version on both. "
                        + PhoneTabRules.updateBlocked(true, overBluetooth()));
                bannerMain.setText("Update the phone");
                bannerMain.setOnClickListener(v -> updatePhone());
                bannerSends = true;
                break;
            default:
                break;
        }
    }

    private void paintBattery() {
        if (lastPhone == null) {
            fSaver.set("not known", Ui.DIM);
            saver.select(-1);
            fAndroid.set("not known", Ui.DIM);
            androidSaver.select(-1);
            tCurrent.setVisibility(View.GONE);
            return;
        }
        boolean on = lastPhone.optBoolean("eco", false);
        boolean auto = lastPhone.optBoolean("ecoAuto", true);
        fSaver.set(SaverPlan.homeFact(on, auto, lastPhone.optInt("priv", -1)), reachable ? Ui.FG : Ui.DIM);
        saver.select(lastPhone.has("ecoAuto") ? (auto ? 0 : 1) : -1);
        // Android's own Battery saver: what ANDROID says ("psm"), never LinkMeter's own saver being on
        Boolean option = Call.flag(lastPhone, "ecoSys");
        if (option == null) {
            fAndroid.set(PhoneTabRules.ANDROID_SAVER_OLD_APP, reachable ? Ui.AMBER : Ui.DIM);
        } else {
            SystemSaver.Line l = SystemSaver.fact(Call.flag(lastPhone, "psm"), option.booleanValue(), lastPhone.optBoolean("esys", false), on,
                    lastPhone.optString("psmHs", SystemSaver.HS_NONE));
            fAndroid.set(l.text, Ui.tone(l.tone, reachable));
        }
        androidSaver.select(PhoneTabRules.androidSaverChoice(option));
        String cur = PhoneTabRules.currentWords(lastPhone.has("cur") ? Integer.valueOf(lastPhone.optInt("cur")) : null);
        tCurrent.setVisibility(cur == null ? View.GONE : View.VISIBLE);
        if (cur != null) {
            tCurrent.setText(cur);
            tCurrent.setTextColor(reachable ? Ui.FG : Ui.DIM);
        }
    }

    private void paintSwitches() {
        Boolean wifi = lastPhone == null ? null : Call.flag(lastPhone, "wifi");
        fWifi.set(PhoneTabRules.switchFact(wifi), reachable && wifi != null ? Ui.FG : Ui.DIM);
        Boolean loc = lastPhone == null ? null : Call.flag(lastPhone, "loc");
        fLocation.set(lastPhone != null && !lastPhone.has("deep") ? "update the phone's app" : PhoneTabRules.switchFact(loc),
                reachable && loc != null ? Ui.FG : lastPhone != null && !lastPhone.has("deep") ? Ui.AMBER : Ui.DIM);
        Boolean air = lastPhone == null ? null : Call.flag(lastPhone, "air");
        fAirplane.set(PhoneTabRules.switchFact(air), reachable && air != null ? Ui.FG : Ui.DIM);
    }

    private static boolean both0(String upd, String crash, String hlog) {
        return upd.isEmpty() && crash.isEmpty() && hlog.isEmpty();
    }

    private void paintApp() {
        fOwn.set(ownVersion(), Ui.FG);
        long phoneCode = lastPhone == null ? -1 : lastPhone.optLong("vc", -1);
        fPhoneApp.set(PhoneTabRules.versionText(lastPhone == null ? "" : lastPhone.optString("vn", ""), phoneCode), reachable ? Ui.FG : Ui.DIM);
        String upd = lastPhone == null ? "" : lastPhone.optString("upd", "");
        String crash = lastPhone == null ? "" : lastPhone.optString("crash", "");
        String hlog = lastPhone == null ? "" : lastPhone.optString("hlog", "");
        String holds = lastPhone == null || !lastPhone.has("holds") ? null : lastPhone.optString("holds", "");
        String holdLine = holds == null ? "" : holds.isEmpty() ? "LinkMeter holds nothing on the phone: it can sleep."
                : "LinkMeter is holding on the phone: " + holds + ".";
        String both = (upd.isEmpty() ? "" : "Last update on the phone: " + upd) + (upd.isEmpty() || crash.isEmpty() ? "" : "\n") + crash
                + (hlog.isEmpty() ? "" : (upd.isEmpty() && crash.isEmpty() ? "" : "\n") + "Hotspot changes (newest last):\n" + hlog)
                + (holdLine.isEmpty() ? "" : (both0(upd, crash, hlog) ? "" : "\n") + holdLine);
        tLastUpdate.setText(both);
        tLastUpdate.setVisibility(both.isEmpty() ? View.GONE : View.VISIBLE);
        String blocked = PhoneTabRules.updateBlocked(reachable, overBluetooth());
        tUpdateNote.setText(blocked.isEmpty()
                ? "Install the new version on this tablet first (open the downloaded file). This sends the tablet's copy to the phone, "
                + "which installs it and restarts the app by itself. Needs Shizuku on the phone."
                : blocked);
    }

    /** Which buttons can be pressed: the phone's buttons only while the phone answers and nothing is out. */
    private void paintButtons() {
        if (status == null) {
            return;
        }
        boolean can = reachable && !busy;
        for (Button b : new Button[] {bWifiOn, bWifiOff, bRestart, bPoweroff, bRestore, bSafety, bRestartHotspot, bPrepare, bProbe}) {
            b.setEnabled(can);
        }
        // the location buttons need a phone app that knows them (it says so with "deep" in its status)
        boolean locationKnown = can && lastPhone != null && lastPhone.has("deep");
        bLocOn.setEnabled(locationKnown);
        bLocOff.setEnabled(locationKnown);
        saver.setEnabled(can);
        androidSaver.setEnabled(can && lastPhone != null && lastPhone.has("ecoSys"));
        band.setEnabled(can);
        channel.setEnabled(can);
        boolean canUpdate = can && PhoneTabRules.updateBlocked(reachable, overBluetooth()).isEmpty();
        bUpdate.setEnabled(canUpdate);
        bannerMain.setEnabled(bannerSends ? (bannerKind == PhoneTabRules.Banner.VERSION ? canUpdate : can) : !busy);
    }

    private void showRestartCard() {
        if (scroll != null && bootCard != null) {
            scroll.smoothScrollTo(0, bootCard.getTop());
        }
    }

    private void toggleMore() {
        moreOpen = !moreOpen;
        bMore.setText(moreOpen ? "Less" : "More");
        moreCard.setVisibility(moreOpen ? View.VISIBLE : View.GONE);
        if (moreOpen && reachable) {
            readBand();
        }
    }

    // ------------------------------------------------------------------------------------------------ the last answer

    private void working(String what) {
        resultWhat = what;
        resultText = "";
        resultWorking = true;
        if (bar != null) {
            bar.working(what);
        }
    }

    // ------------------------------------------------------------------------------------------------ the headset's volume

    /** The "Headset volume" card from the live picture of the phone's calls (docs/PHONE_CALLS.md "Headset volume"). Decided by {@link VolumeRules}. */
    private void paintVolume() {
        if (volMedia == null) {
            return;
        }
        CallWatch w = act.callWatch();
        boolean heard = w != null && w.status() == CallWatch.OK;
        Calls.Now n = w == null ? new Calls.Now() : w.latest();
        boolean hs = heard && !n.headset.isEmpty();
        boolean callOn = heard && !n.calls.isEmpty();
        fVolHeadset.set(!heard ? "–" : hs ? n.headset : "none connected to the phone", hs ? Ui.FG : Ui.DIM);
        VolumeRules.Row media = VolumeRules.row(n.volume, Calls.STREAM_MEDIA, heard, hs, callOn);
        VolumeRules.Row call = VolumeRules.row(n.volume, Calls.STREAM_CALL, heard, hs, callOn);
        volMedia.bind(media, volPending > 0);
        volCall.bind(call, volPending > 0);
        String note = heard ? VolumeRules.cardNote(media, call)
                : VolumeRules.unheard(w == null ? CallWatch.IDLE : w.status(), w == null ? "" : w.problem(), Cfg.callsWatch(act), PhoneScreenRules.CALLS_SWITCH);
        tVolNote.setText(note);
        tVolNote.setVisibility(note.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** One press of a volume button: a refused row says why, an allowed one asks the phone for ONE step and shows what the phone read back. */
    private void volumeStep(final String stream, int by) {
        CallWatch w = act.callWatch();
        if (w == null) {
            return;
        }
        Calls.Now n = w.latest();
        VolumeRules.Row row = VolumeRules.row(n.volume, stream, w.status() == CallWatch.OK, !n.headset.isEmpty(), !n.calls.isEmpty());
        final String what = VolumeRules.name(stream);
        if (!row.enabled) {
            if (!row.why.isEmpty()) {
                setResult(what, row.why, false);
            }
            return;
        }
        if (volPending >= 3) {
            return; // three are on their way: the phone has to catch up
        }
        volPending++;
        paintVolume();
        w.volume(stream, by, (r, e) -> {
            volPending--;
            if (e != null) {
                setResult(what, TextsTab.explain(e), false);
            } else if (r != null) {
                setResult(what, r.ok ? r.out : r.why, r.ok);
            }
            paintVolume();
        });
    }

    private void setResult(String what, String text, boolean ok) {
        resultWhat = what;
        resultText = text == null ? "" : text;
        resultOk = ok;
        resultWorking = false;
        if (bar != null) {
            bar.working(what);
            bar.show(resultText, ok);
        }
    }

    // ------------------------------------------------------------------------------------------------ sending

    /** One press: sent once, its answer in the strip, then one more status read. */
    private void send(final String action, final String label, final int readMs) {
        if (busy) {
            return;
        }
        busy = true;
        working(label);
        paintButtons();
        // "Hotspot on" from airplane mode takes the phone longer (as in Home): it ends airplane mode and waits for its radio first
        final boolean fromAirplane = lastPhone != null && lastPhone.optBoolean("air", false);
        Call.run(act, "POST", "/act?name=" + action, readMs, (ok, text, json) -> {
            // "later": the phone answered BEFORE acting, because the action takes away the link it was asked over. That answer
            // only means "sent"; what became of the switch is read from the status.
            FollowUp f = ok && json != null && json.optBoolean("later", false) ? FollowUp.of(action, fromAirplane) : null;
            if (f != null && shown) {
                startFollow(f, label);
                return;
            }
            String said = !ok && PhoneTabRules.tooOld(text)
                    ? "The phone's app is too old for this. Update it first: \"Update the phone\" is further down in this tab."
                    : f != null ? "Sent. LinkMeter stopped looking for the result when this tab was left." : text;
            busy = false;
            setResult(label, said, ok || f != null);
            paintButtons();
            refreshStatus();
        });
    }

    private void startFollow(FollowUp f, String label) {
        follow = f;
        followSince = SystemClock.elapsedRealtime();
        final int gen = ++followGen;
        setResult(label, "Sent. Looking at the phone's status to see what it did…", true);
        act.ui.postDelayed(() -> followLook(gen), FollowUp.EVERY_MS);
    }

    private void followLook(final int gen) {
        if (gen != followGen || follow == null || !shown) {
            return;
        }
        askStatus(true, s -> { // looking for the result of a press is part of that press
            if (gen != followGen || follow == null) {
                return;
            }
            noted(s);
            FollowUp.Outcome o = follow.look(Call.seen(s.phone));
            if (o == null && SystemClock.elapsedRealtime() - followSince >= follow.giveUpMs()) {
                o = follow.giveUp();
            }
            if (o != null) {
                follow = null;
                busy = false;
                setResult(resultWhat, o.text, o.ok);
                paintButtons();
            } else {
                act.ui.postDelayed(() -> followLook(gen), FollowUp.EVERY_MS);
            }
        });
    }

    private void probe() {
        if (busy) {
            return;
        }
        busy = true;
        working("Asking the phone");
        paintButtons();
        Call.run(act, "GET", "/probe", 60000, (ok, text, json) -> {
            busy = false;
            setResult("Probe phone", text, ok);
            paintButtons();
        });
    }

    /** Reads the hotspot's band from the phone, to show the choice. Only when the More card is opened. */
    private void readBand() {
        Call.run(act, "POST", "/act?name=hotspot_info", 40000, (ok, text, json) -> {
            if (!ok || band == null || !shown) {
                return;
            }
            Matcher m = Pattern.compile("band=(\\d+)").matcher(text);
            if (m.find()) {
                int b = Integer.parseInt(m.group(1));
                band.select(b == 1 ? 0 : b == 2 ? 1 : b == 3 ? 2 : -1);
            }
            Matcher ch = Pattern.compile("channel=(\\d+)").matcher(text);
            if (ch.find() && channel != null) {
                int c = Integer.parseInt(ch.group(1));
                channel.select(c == 0 ? 0 : c == 1 ? 1 : c == 6 ? 2 : c == 11 ? 3 : -1);
            }
        });
    }

    // ------------------------------------------------------------------------------------------------ questions before a press

    private void confirm(String title, String message, String go, final Runnable then) {
        if (questionOpen) {
            return;
        }
        questionOpen = true;
        new AlertDialog.Builder(act)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(go, (d, w) -> then.run())
                .setNegativeButton("Cancel", null)
                .setOnDismissListener(d -> questionOpen = false)
                .show();
    }

    private void wifiPressed(boolean on) {
        final String action = on ? "wifi_on" : "wifi_off";
        final String label = on ? "Switching the phone's Wi-Fi on" : "Switching the phone's Wi-Fi off";
        Boolean hs = lastPhone == null ? null : Call.flag(lastPhone, "hs");
        if (!RemoteRoutes.cutsLink(action, overBluetooth(), hs)) {
            send(action, label, 45000);
            return;
        }
        // only where it can cut the way to the phone: the rule is the phone's own (RemoteRoutes.cutsLink)
        if (on) {
            confirm("Switch the phone's Wi-Fi on?", "Many phones cannot be a hotspot and join a Wi-Fi network at the same time, so the "
                    + "phone's hotspot may stop when its Wi-Fi comes on. The tablet then loses its connection to the phone. With the "
                    + "Bluetooth link set up, the hotspot can be switched on again from " + HOME + ".", "Switch it on",
                    () -> send(action, label, 45000));
        } else {
            confirm("Switch the phone's Wi-Fi off?", "The tablet may be reaching the phone through that Wi-Fi network. If so, it loses "
                    + "the phone when the Wi-Fi goes off. With the Bluetooth link set up the tablet still reaches the phone over "
                    + "Bluetooth.", "Switch it off", () -> send(action, label, 45000));
        }
    }

    private void askRestart() {
        confirm("Restart the phone?", "The phone restarts. Afterwards it has to be unlocked by hand, and Shizuku has to be started "
                + "again (the steps are under After a phone restart). Until then the tablet cannot switch anything on the "
                + "phone.", "Restart", () -> send("reboot", "Restarting the phone", 15000));
    }

    private void askPowerOff() {
        confirm("Power the phone off?", "The phone shuts down. Nothing can switch it on from this tablet: you will have to switch "
                + "it on by hand.", "Power off", () -> send("poweroff", "Powering the phone off", 15000));
    }

    /**
     * Restart hotspot. The hotspot is the way to the phone and it goes off for a moment, so first the tablet CALLS the phone over
     * Bluetooth, now ({@link LinkCheck}), and the question says only what that call showed.
     */
    private void askRestartHotspot() {
        if (busy) {
            return;
        }
        busy = true;
        working("Checking the Bluetooth link");
        paintButtons();
        LinkCheck.run(act, why -> {
            busy = false;
            resultWorking = false;
            resultText = "";
            if (bar != null) {
                bar.show("", true);
            }
            paintButtons();
            if (!shown) {
                return;
            }
            boolean linkWorks = why.isEmpty();
            String back = linkWorks
                    ? "The phone answered over Bluetooth just now, so if the hotspot does not come back it can be switched on again "
                    + "from this tablet with \"Hotspot on\" on " + HOME + "."
                    : "If the hotspot does not come back, the phone may have to be picked up to switch it on, because Bluetooth is "
                    + "then the only way to it from this tablet.\n\n" + why;
            confirm("Restart the hotspot?", "The phone's hotspot goes off and on again. The tablet loses its connection for about ten "
                    + "seconds and joins again when the hotspot is back.\n\n" + back, linkWorks ? "Restart" : "Restart anyway",
                    () -> send("hotspot_restart", "Restarting the hotspot", 45000));
        });
    }

    // ------------------------------------------------------------------------------------------------ the app update

    /** Sends this tablet's installed copy of the app to the phone, which installs it over itself. Over the hotspot only. */
    private void updatePhone() {
        if (busy) {
            return;
        }
        busy = true;
        working("Sending the app to the phone");
        paintButtons();
        new Thread(() -> {
            boolean ok = false;
            String text;
            try {
                String host = Net.phoneHost(act);
                if (host.isEmpty()) {
                    throw new IOException("The tablet is not on the phone's hotspot.");
                }
                File apk = new File(act.getApplicationInfo().sourceDir);
                try (FileInputStream in = new FileInputStream(apk)) {
                    Client.Resp r = Client.put(host, "/apk", Cfg.token(act), in, apk.length(), null);
                    text = r.body;
                    try {
                        JSONObject j = new JSONObject(r.body);
                        text = j.has("err") ? j.optString("err") : j.optString("out", r.body);
                    } catch (JSONException plain) {
                        // not JSON: show the text as it came
                    }
                    ok = r.code == 200;
                }
            } catch (IOException e) {
                text = "Couldn't update the phone: " + Client.say(e);
            }
            final boolean fOk = ok;
            final String fText = text;
            act.ui.post(() -> {
                busy = false;
                setResult("Update the phone", fText, fOk);
                paintButtons();
                if (fOk && fText.contains("installing")) {
                    // The phone app restarts; look again once it is back (and only if this tab is still the one on show).
                    act.ui.postDelayed(this::refreshStatus, 15000);
                    act.ui.postDelayed(this::refreshStatus, 30000);
                }
            });
        }, "linkmeter-update").start();
    }

    /** Asks the phone to put everything back and shows its report. Used by the Signal tab (one implementation for both tabs). */
    static void restoreDialog(final MainActivity act) {
        if (restoring) {
            Toast.makeText(act, "Already asking the phone to restore…", Toast.LENGTH_SHORT).show();
            return;
        }
        restoring = true;
        Toast.makeText(act, "Asking the phone to restore everything…", Toast.LENGTH_SHORT).show();
        Call.run(act, "POST", "/act?name=restore", 90000, (ok, text, json) -> {
            restoring = false;
            if (act.isFinishing() || act.isDestroyed()) {
                return; // the answer can take a minute and a half: this screen may be gone, and a question on it would crash
            }
            new AlertDialog.Builder(act)
                    .setTitle(ok ? "Restore everything" : "Couldn't restore")
                    .setMessage(text)
                    .setPositiveButton("OK", null)
                    .show();
        });
    }

    /** One request at a time (main thread only). */
    private static boolean restoring;
}
