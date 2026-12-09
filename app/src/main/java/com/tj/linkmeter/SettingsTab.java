package com.tj.linkmeter;

import android.Manifest;
import android.app.AlertDialog;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.method.DigitsKeyListener;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.text.DateFormat;
import java.util.Date;

/**
 * The tablet's own settings, in groups: the Bluetooth link (the way to the phone while its hotspot is off), the connection, this
 * tablet, and pairing. Nothing here runs in the background.
 */
final class SettingsTab extends Tab {
    private TextView linkChip;
    private TextView linkState;
    private TextView linkSaid;
    /** The line under the phone address field. */
    private TextView usingView;
    private Button setUpBtn;
    private Button testBtn;
    private Button findBtn;
    /** What the last press of a link button said; kept when the views are rebuilt. */
    private String linkMsg = "";
    private boolean linkBusy;
    private ActivityLogCard activityLog;

    SettingsTab(MainActivity a) {
        super(a);
    }

    @Override
    String title() {
        return SETTINGS;
    }

    @Override
    Icons.Kind icon() {
        return Icons.Kind.GEAR;
    }

    @Override
    View build() {
        LinearLayout col = Ui.column(act);
        col.addView(Ui.title(act, SETTINGS));
        buildLink(col);
        buildKeeper(col);
        buildConnection(col);
        buildTablet(col);
        buildFloating(col);
        buildFast(col);
        buildActivityLog(col);
        buildPairing(col);
        return Ui.scroll(act, col);
    }

    @Override
    void onShow() {
        paintLink();
        paintFloating(); // Android's permission may have been given on its own screen since this card was drawn
        if (activityLog != null) {
            activityLog.refresh(); // the VPN consent question, if any, is answered on its own screen too
        }
    }

    // ------------------------------------------------------------------------------------------------ the phone's safety net (keeper)

    private TextView keeperSaid;

    /** If the phone's app has stopped, the tablet can start it again over the hotspot alone, through a helper on the phone that outlives the app. */
    private void buildKeeper(LinearLayout col) {
        LinearLayout card = Ui.card(act);
        card.addView(Ui.heading(act, "If LinkMeter stops on the phone"));
        card.addView(Ui.hint(act, "The phone keeps a small helper running next to LinkMeter (it needs Shizuku, and is started by "
                + "LinkMeter on the phone). If the phone's LinkMeter ever stops, this tablet can start it again with the hotspot alone, "
                + "and Bluetooth comes back with it."), Ui.lp(act, 2));
        keeperSaid = Ui.body(act, KeeperClient.lastResult());
        card.addView(keeperSaid, Ui.lp(act, 8));
        final Button check = Ui.button(act, "Check", null);
        final Button restart = Ui.primary(act, "Restart now", null);
        check.setOnClickListener(v -> keeperRun(check, restart, false));
        restart.setOnClickListener(v -> keeperRun(check, restart, true));
        card.addView(Ui.row(act, restart, check), Ui.lp(act, 8));
        card.addView(Ui.divider(act));
        Ui.Toggle auto = new Ui.Toggle(act, "Start it again by itself",
                "When the phone answers but LinkMeter on it does not (a crash, a kill), the tablet asks the helper to start it, once a minute at most. "
                        + "Not if you stopped LinkMeter on the phone on purpose.", KeeperClient.auto(act), (b, on) -> KeeperClient.setAuto(act, on));
        card.addView(auto.view);
        col.addView(card, Ui.lp(act, 12));
    }

    private void keeperRun(final Button check, final Button restart, final boolean doRestart) {
        check.setEnabled(false);
        restart.setEnabled(false);
        keeperSaid.setText(doRestart ? "Asking the phone to start LinkMeter…" : "Asking the phone…");
        new Thread(() -> {
            String r;
            try {
                r = doRestart ? KeeperClient.restartNow(act, true) : KeeperClient.check(act);
            } catch (RuntimeException e) {
                r = "Could not ask: " + e;
            }
            final String out = r;
            act.ui.post(() -> {
                keeperSaid.setText(out);
                check.setEnabled(true);
                restart.setEnabled(true);
            });
        }, "linkmeter-keeper-ask").start();
    }

    // ------------------------------------------------------------------------------------------------ Bluetooth link

    private void buildLink(LinearLayout col) {
        LinearLayout card = Ui.card(act);
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.heading(act, "Bluetooth link"), Ui.weight());
        linkChip = Ui.chip(act, "", Ui.GREY);
        head.addView(linkChip);
        card.addView(head);
        card.addView(Ui.hint(act, "Reaches the phone while its hotspot is off, so the tablet can switch the hotspot (and the phone's "
                + "Wi-Fi, screen and standby) on and off by itself. It carries the switches and the status only: internet, files, "
                + "texts and the phone's screen still need the hotspot."), Ui.lp(act, 2));
        // how far the link can be relied on, from what the tablet knows: always the present state, whatever a button last said
        linkState = Ui.body(act, "");
        card.addView(linkState, Ui.lp(act, 8));
        // what the last press of a button here answered
        linkSaid = Ui.hint(act, "");
        card.addView(linkSaid, Ui.lp(act, 6));
        setUpBtn = Ui.primary(act, "Set up", v -> setUp());
        testBtn = Ui.button(act, "Test", v -> test());
        card.addView(Ui.row(act, setUpBtn, testBtn), Ui.lp(act, 8));
        findBtn = Ui.quiet(act, "Find the phone among paired Bluetooth devices", v -> find());
        card.addView(findBtn, Ui.lp(act, 2));
        card.addView(Ui.hint(act, "\"Find\" is only needed if Set up says the phone would not tell its Bluetooth address: pair the "
                + "phone and the tablet once in Android's Bluetooth settings first."), Ui.lp(act, 2));
        card.addView(Ui.divider(act));
        final Ui.Toggle[] use = new Ui.Toggle[1];
        use[0] = new Ui.Toggle(act, "Use Bluetooth when the hotspot is off",
                "Off: the tablet only ever talks to the phone over the hotspot.", BtLink.enabled(act), (b, on) -> {
                    BtLink.setEnabled(act, on);
                    paintLink();
                });
        card.addView(use[0].view);
        col.addView(card, Ui.lp(act, 12));
        paintLink();
    }

    /**
     * The chip and the state line say how far the link can be relied on, from what the tablet has seen (LinkState): "Ready"
     * only when the phone's address is stored, a call to it has been answered, the latest call did not fail and the phone's last
     * status says its side is listening. Anything less is named, with the button that is the way forward.
     */
    private void paintLink() {
        if (linkChip == null) {
            return;
        }
        LinkState.Kind k = BtLink.state(act);
        boolean on = BtLink.enabled(act);
        boolean ready = k == LinkState.Kind.READY;
        Ui.paintChip(linkChip, LinkState.chip(k), ready ? Ui.GREEN : on ? Ui.AMBER : Ui.GREY);
        StringBuilder state = new StringBuilder(BtLink.words(act));
        long okAt = Cfg.btOkAt(act);
        if (okAt > 0 && on) {
            String name = Cfg.getStr(act, "btName", "");
            state.append("\nLast answered over Bluetooth: ")
                    .append(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(okAt)))
                    .append(name.isEmpty() ? "" : " (" + name + ")").append('.');
        }
        if (on && BtLink.tabletBluetoothOff(act)) {
            state.append("\nBluetooth is off on this tablet right now. A button that needs it switches it on; reading the "
                    + "status does not.");
        }
        linkState.setText(state);
        linkState.setTextColor(!ready && on ? Ui.AMBER : Ui.FG);
        linkSaid.setText(linkMsg);
        linkSaid.setVisibility(linkMsg.isEmpty() ? View.GONE : View.VISIBLE);
        boolean callable = BtLink.ready(act); // there is an address to call
        setUpBtn.setEnabled(on && !linkBusy);
        setUpBtn.setText(callable ? "Set up again" : "Set up");
        testBtn.setEnabled(on && callable && !linkBusy);
        findBtn.setEnabled(on && !linkBusy);
    }

    private void say(String s) {
        linkMsg = s;
        paintLink();
    }

    private void busy(boolean b) {
        linkBusy = b;
        paintLink();
    }

    /** Android 12 and newer ask the user before an app may use Bluetooth (the user's tablet is older and is never asked). */
    private boolean permitted() {
        if (BtServer.hasPermission(act)) {
            return true;
        }
        act.requestPermissions(new String[] {Manifest.permission.BLUETOOTH_CONNECT}, MainActivity.REQ_BLUETOOTH);
        say("Allow \"Nearby devices\" for LinkMeter, then press the button again.");
        return false;
    }

    /**
     * The whole setup from the tablet, while it is on the phone's hotspot: the phone gives itself the Bluetooth permission and
     * switches Bluetooth on (through Shizuku), reads its own Bluetooth address and tells it; then the tablet calls it once.
     */
    private void setUp() {
        if (!permitted()) {
            return;
        }
        busy(true);
        say("Asking the phone to get its side ready…");
        Call.run(act, "POST", "/act?name=bt_setup", 60000, (ok, text, json) -> {
            if (!ok) {
                busy(false);
                say(text.contains("unknown action")
                        ? "The phone's app is too old for this. Update it first: " + PHONE + " tab > Update phone from this tablet."
                        : json != null ? text // the phone answered: its own words say why its side is not ready
                        : "The phone could not be asked: " + text + "\nThe setup needs the tablet on the phone's hotspot, and "
                        + "Shizuku running on the phone.");
                return;
            }
            final String phoneSaid = text;
            say(phoneSaid + "\nReading the phone's Bluetooth address…");
            Call.run(act, "GET", "/s", 6000, (ok2, text2, json2) -> {
                if (!ok2 || json2 == null) {
                    // the question did not get an answer: that says nothing about the phone's address, so no pairing advice
                    busy(false);
                    say(phoneSaid + "\nThen the phone's status could not be read (" + text2 + "), so the tablet does not have "
                            + "the phone's Bluetooth address yet. Press Set up again.");
                    return;
                }
                if (Reach.WIFI.equals(Call.lastVia(act))) {
                    // (only a status that came over the hotspot is believed about the address: Bluetooth replies are not signed)
                    BtLink.heardOverHotspot(act, json2);
                    String mac = json2.optString("btmac", "");
                    if (!BtAddr.valid(mac)) {
                        busy(false);
                        say(phoneSaid + "\nThe phone did not tell its Bluetooth address. Pair the phone and the tablet once in "
                                + "Android's Bluetooth settings (on both: Settings > Bluetooth, tap the other device), then press "
                                + "\"Find the phone among paired Bluetooth devices\".");
                        return;
                    }
                    Cfg.setBtMac(act, mac); // Set up is the one place where an address that had been proved is replaced
                } else if (!BtAddr.valid(Cfg.btMac(act))) {
                    busy(false);
                    say(phoneSaid + "\nThe tablet has to be on the phone's hotspot to learn the phone's Bluetooth address. Join "
                            + "the hotspot and press Set up again.");
                    return;
                }
                say(phoneSaid + "\nCalling the phone over Bluetooth to try it…");
                tryLink(phoneSaid + "\n");
            });
        });
    }

    private void test() {
        if (!permitted()) {
            return;
        }
        busy(true);
        say("Calling the phone over Bluetooth…");
        tryLink("");
    }

    /** One question over Bluetooth, off the screen's thread; the answer says whether the link works. */
    private void tryLink(final String before) {
        new Thread(() -> {
            String out;
            try {
                BtLink.close(); // a fresh connection: this is a test of calling, not of a connection that happens to be open
                Client.Resp r = BtLink.call(act, "GET", "/s", 8000, true);
                if (r.code == 200) {
                    out = "The phone answered over Bluetooth just now. When its hotspot is off, the " + HOME + " tab offers "
                            + "\"Turn the hotspot on\".";
                } else if (r.code == 401) {
                    out = "The phone answered over Bluetooth but does not know this tablet. Pair them in LinkMeter first (on the "
                            + "phone: Pair tablet, with the tablet on the hotspot).";
                } else {
                    out = "The phone answered over Bluetooth with an error (" + r.code + "): " + r.body;
                }
            } catch (IOException e) {
                out = "Bluetooth did not get through: " + e.getMessage() + ".\nIf Android asked to pair on the phone or on the "
                        + "tablet, accept it on both and press Test. The two devices must be within Bluetooth range (about one "
                        + "or two rooms).";
            }
            final String fOut = out;
            act.ui.post(() -> {
                busy(false);
                say(before + fOut);
            });
        }, "linkmeter-bt-test").start();
    }

    private void find() {
        if (!permitted()) {
            return;
        }
        busy(true);
        say("Trying each paired Bluetooth device (a few seconds each)…");
        final String prefer = Cfg.getStr(act, "btName", "");
        new Thread(() -> {
            final String out = BtLink.findAmongPaired(act, prefer);
            act.ui.post(() -> {
                busy(false);
                say(out);
            });
        }, "linkmeter-bt-find").start();
    }

    // ------------------------------------------------------------------------------------------------ connection

    /** The line under the phone address field: which address is in use right now, and how it was found. */
    private void paintUsing(boolean notSaved) {
        if (usingView == null) {
            return;
        }
        String found = Cfg.host(act).isEmpty() ? Net.phoneHost(act) : "";
        usingView.setText(PhoneAddress.using(notSaved, Cfg.host(act), found));
    }

    private void buildConnection(LinearLayout col) {
        LinearLayout card = Ui.card(act, "Connection", null);
        card.addView(Ui.text(act, "Phone address", 14, Ui.FG, false), Ui.lp(act, 8));
        EditText host = new EditText(act);
        host.setSingleLine(true);
        host.setKeyListener(DigitsKeyListener.getInstance("0123456789."));
        host.setTextColor(Ui.FG);
        host.setHint("automatic");
        host.setHintTextColor(Ui.DIM);
        host.setText(Cfg.host(act));
        host.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {}

            @Override
            public void afterTextChanged(Editable e) {
                // only a complete address, or nothing, is stored: a half typed "192." must not switch the automatic search off everywhere
                String store = PhoneAddress.toStore(e.toString());
                if (store != null) {
                    Cfg.setHost(act, store);
                }
                paintUsing(store == null);
            }
        });
        card.addView(host);
        usingView = Ui.hint(act, "");
        card.addView(usingView, Ui.lp(act, 2));
        paintUsing(false);
        card.addView(Ui.hint(act, "Leave it empty: on the phone's hotspot the tablet finds the phone by itself. Type an address "
                + "only if " + HOME + " says it cannot find the phone."), Ui.lp(act, 6));

        card.addView(Ui.text(act, "Ask the phone for its status every", 14, Ui.FG, false), Ui.lp(act, 12));
        final long[] values = {15000L, 5000L, 2000L};
        long cur = Cfg.intervalMs(act);
        int sel = cur >= 15000L ? 0 : cur <= 2000L ? 2 : 1;
        Ui.Choice every = new Ui.Choice(act, new String[] {"15 s", "5 s", "2 s"}, sel, i -> Cfg.setIntervalMs(act, values[i]));
        card.addView(every.view, Ui.lp(act, 2));
        card.addView(Ui.hint(act, "Only while the " + HOME + " tab is open. Longer saves battery on both devices. Over Bluetooth "
                + "every question wakes the phone, so there it is every 15 s at most, once a minute after the first minute, and "
                + "not at all after five minutes."), Ui.lp(act, 2));
        col.addView(card, Ui.lp(act, 12));
    }

    // ------------------------------------------------------------------------------------------------ this tablet

    private TextView headsetState;
    private final Runnable headsetTick = this::refreshHeadsetState;

    /** The headset mic line under its switch; looks again a few times, because Android answers after a second or two. */
    private void refreshHeadsetState() {
        if (headsetState == null) {
            return;
        }
        headsetState.setText(Cfg.headsetMic(act) ? "Headset mic: " + HeadsetMicService.status() : "Headset mic: off");
        headsetState.removeCallbacks(headsetTick); // one timer only, however often the switch is tapped
        if (Cfg.headsetMic(act)) {
            headsetState.postDelayed(headsetTick, 2000);
        }
    }

    private void buildTablet(LinearLayout col) {
        LinearLayout card = Ui.card(act, "This tablet", null);
        Ui.Toggle follow = new Ui.Toggle(act, "Switch the tablet's Wi-Fi with the hotspot",
                "\"Hotspot on\" switches this tablet's Wi-Fi on; \"Hotspot off\" and Standby switch it off. Android does not let an app "
                + "do that by itself: LinkMeter opens Android's Wi-Fi switch and you tap it. A tablet that is on another Wi-Fi "
                + "network keeps its Wi-Fi.",
                Cfg.wifiFollow(act), (b, on) -> Cfg.setWifiFollow(act, on));
        card.addView(follow.view, Ui.lp(act, 6));
        Ui.Toggle deep = new Ui.Toggle(act, "Hotspot off also puts the phone to sleep",
                "After the hotspot, \"Hotspot off\" switches the phone's location off, airplane mode on and its screen off, so it uses "
                + "almost no battery (no calls or texts meanwhile). \"Hotspot on\" ends airplane mode first and leaves location and the "
                + "screen alone. Airplane mode is only kept while Bluetooth stays on, so that this tablet can wake the phone, and is "
                + "only asked for right after the Bluetooth link answered.",
                Cfg.deepSleep(act), (b, on) -> Cfg.setDeepSleep(act, on));
        card.addView(deep.view, Ui.lp(act, 6));
        Ui.Toggle keep = new Ui.Toggle(act, "Keep the screen on in every tab",
                "The " + SCREEN + " tab keeps the tablet awake by itself while it is open (its own option). This is for all the other tabs.",
                Cfg.keepOn(act), (b, on) -> {
                    Cfg.setKeepOn(act, on);
                    act.applyKeepOn();
                });
        card.addView(keep.view, Ui.lp(act, 6));
        headsetState = new TextView(act);
        headsetState.setTextSize(13);
        Ui.Toggle mic = new Ui.Toggle(act, "Keep the headset mic on",
                "Gboard's voice typing and WhatsApp voice messages use the tablet's own mic unless the Bluetooth headset is already in its "
                + "call mode. This keeps it there (a notification shows while it is on), so they record from the headset. The headset "
                + "then sounds like a phone call (no music quality), so switch it off when you only listen. Some tablets or headsets "
                + "ignore it: the line below says what Android answered.",
                Cfg.headsetMic(act), (b, on) -> {
                    Cfg.setHeadsetMic(act, on);
                    HeadsetMicService.sync(act);
                    refreshHeadsetState();
                });
        card.addView(mic.view, Ui.lp(act, 6));
        card.addView(headsetState, Ui.lp(act, 6));
        refreshHeadsetState();
        Ui.Toggle share = new Ui.Toggle(act, "Let the phone browse this tablet's files",
                "Runs a small file service on the tablet (a notification shows while it is on). The " + FILES + " tab on the tablet does "
                + "not need it.", Cfg.shareFiles(act), (b, on) -> {
                    Cfg.setShareFiles(act, on);
                    if (on) {
                        act.startService();
                    } else {
                        act.stopService();
                    }
                });
        card.addView(share.view, Ui.lp(act, 6));
        col.addView(card, Ui.lp(act, 12));
    }

    // ------------------------------------------------------------------------------------------------ floating phone

    private TextView floatState;
    private Button floatAllow;
    private Button floatAccess;
    private Button floatAccessOff;
    private TextView floatDemandState;
    private TextView floatCommand;
    private Button floatGrant;

    /** The floating phone's switch, Android's permission and a way to see it now (docs/FLOATING_PHONE.md). */
    private void buildFloating(LinearLayout col) {
        LinearLayout card = Ui.card(act, "Floating phone", "A small phone that floats over every app on this tablet when the phone rings "
                + "or a call is on: who and how long, Answer and End, a dial pad you can open, the headset's battery and its Bluetooth "
                + "buttons. Drag it anywhere. It only controls the phone: the call and its sound stay on the phone and the headset. "
                + "Where it needs Accessibility (a Go tablet), Accessibility is off until you switch it on yourself in Android's settings: "
                + "the buttons below take you there.");
        Ui.Toggle on = new Ui.Toggle(act, "Pop up when the phone rings or a call is on",
                "Keeps a small service running on this tablet (it asks the phone once in a while, only while calls work). Switch it off "
                + "and the floating phone only shows when you press \"Show the phone now\".",
                Cfg.floatOn(act), (b, want) -> {
                    Cfg.setFloatOn(act, want);
                    FloatingPhone.sync(act);
                    paintFloating();
                    if (want && !FloatingPhone.canShow(act) && !FloatingPhone.onDemandActive(act)) {
                        AccessPrompt.show(act, this::allowOverlay); // it can not pop up while Accessibility is off: the prompt says how to switch it on
                    }
                });
        card.addView(on.view, Ui.lp(act, 6));
        floatState = Ui.hint(act, "");
        card.addView(floatState, Ui.lp(act, 4));
        Ui.Toggle demand = new Ui.Toggle(act, "Switch Accessibility on only while I use the floating phone",
                "Advanced, off by default. Accessibility is needed only to draw the card over other apps, yet while it is on every other app on "
                + "this tablet is told so and some do extra work. With this on, LinkMeter keeps it off, switches it on by itself while LinkMeter "
                + "is open and a call rings or is on (or when you press \"Show the phone now\"), and switches it off about a minute and a half "
                + "after the last call. The price: a call that rings while LinkMeter is closed is not shown on this tablet. Needs a one-time "
                + "permission, given by the adb command shown below.",
                Cfg.floatOnDemand(act), (b, want) -> {
                    Cfg.setFloatOnDemand(act, want);
                    FloatingPhone.onDemandChanged(act);
                    paintFloating();
                });
        card.addView(demand.view, Ui.lp(act, 6));
        floatDemandState = Ui.hint(act, "");
        card.addView(floatDemandState, Ui.lp(act, 4));
        floatCommand = Ui.hint(act, "The one-time permission: run this once from a computer, with the tablet connected by USB, then switch the "
                + "choice above on:\n" + FloatAccessToggle.GRANT_COMMAND);
        floatCommand.setTextIsSelectable(true); // a long press copies the command
        card.addView(floatCommand, Ui.lp(act, 4));
        floatGrant = Ui.primary(act, "Give the one-time permission", v -> grantSecureSettings());
        card.addView(floatGrant, Ui.lp(act, 8));
        floatAllow = Ui.primary(act, "Allow display over other apps", v -> allowOverlay());
        card.addView(floatAllow, Ui.lp(act, 8));
        floatAccess = Ui.primary(act, "Turn on with Accessibility", v -> AccessPrompt.openSettings(act));
        card.addView(floatAccess, Ui.lp(act, 8));
        floatAccessOff = Ui.quiet(act, "Switch Accessibility off (opens Android's settings)", v -> AccessPrompt.openSettings(act, false));
        card.addView(floatAccessOff, Ui.lp(act, 4));
        card.addView(Ui.hint(act, "Accessibility is off until you switch it on yourself, and LinkMeter never switches it on by itself (only the "
                + "advanced choice above does, if you make it). Tablets where Android turns \"Display over other apps\" off, like a Go tablet, "
                + "need it for the floating phone: press \"Turn on with Accessibility\", open \"LinkMeter floating phone\" in Android's "
                + "Accessibility settings and switch it on. LinkMeter uses it only to draw this window: it asks for no window content, receives "
                + "no events and never looks at your screen."), Ui.lp(act, 2));
        card.addView(Ui.button(act, "Show the phone now", v -> AccessPrompt.showNowOrAsk(act, this::allowOverlay)), Ui.lp(act, 8));
        card.addView(Ui.quiet(act, "Put it back at the right edge", v -> {
            Cfg.clearFloatPos(act);
            Toast.makeText(act, "It starts at the right edge the next time it shows.", Toast.LENGTH_SHORT).show();
        }), Ui.lp(act, 4));
        col.addView(card, Ui.lp(act, 12));
        paintFloating();
    }

    private void paintFloating() {
        if (floatState == null) {
            return;
        }
        floatState.setText(FloatingPhone.stateLine(act));
        boolean chosen = Cfg.floatOnDemand(act);
        boolean canToggle = FloatAccessToggle.canToggle(act);
        boolean active = FloatingPhone.onDemandActive(act);
        floatDemandState.setText(FloatServiceRules.stateLine(chosen, canToggle, FloatingPhone.accessOn()));
        floatDemandState.setVisibility(active ? View.GONE : View.VISIBLE); // when it works, the line under the first switch says it all
        floatGrant.setVisibility(chosen && !canToggle ? View.VISIBLE : View.GONE);
        floatCommand.setVisibility(canToggle ? View.GONE : View.VISIBLE); // the adb command stays in sight until the permission is there
        boolean can = FloatingPhone.canShow(act) || active; // on demand, a service that is off is its normal state, not a missing setup
        // Android's own screen is shown only where it can work; where it says "Feature not available" the Accessibility way is the one
        floatAllow.setVisibility(can || FloatingPhone.overlayUnavailable(act) ? View.GONE : View.VISIBLE);
        floatAccess.setVisibility(can ? View.GONE : View.VISIBLE);
        // a service the user switched on stays on until they switch it off: a way to Android's screen for that
        floatAccessOff.setVisibility(FloatingPhone.accessOn() && !active ? View.VISIBLE : View.GONE);
    }

    /**
     * Gives this app the one-time permission to change Android's secure settings (it is what lets the app switch its own Accessibility service on
     * and off): through Shizuku when this tablet has it, else the one command to run from a computer is shown. Read back either way.
     */
    private void grantSecureSettings() {
        new Thread(() -> {
            String say;
            try {
                if (FloatAccessToggle.canToggle(act)) {
                    say = "LinkMeter already has the permission.";
                } else if (Priv.ready()) {
                    Priv.run("pm grant " + act.getPackageName() + " " + Boot.PERM, 20);
                    say = FloatAccessToggle.canToggle(act) ? "The permission was given." : "The tablet did not give the permission. Nothing was changed.";
                } else {
                    say = "Shizuku is not running on this tablet. Run this once from a computer: " + FloatAccessToggle.GRANT_COMMAND;
                }
            } catch (IOException | RuntimeException e) {
                say = "The permission could not be given now (" + e.getMessage() + "). Run this once from a computer: " + FloatAccessToggle.GRANT_COMMAND;
            }
            final String told = say;
            act.ui.post(() -> {
                Toast.makeText(act, told, Toast.LENGTH_LONG).show();
                FloatingPhone.onDemandChanged(act); // the choice was made before the permission: it takes hold now
                paintFloating();
            });
        }, "linkmeter-secure-permission").start();
    }

    /** Asks Android for "Display over other apps": through Shizuku when this tablet has it, else on Android's own screen (read back either way). */
    private void allowOverlay() {
        new Thread(() -> {
            try {
                if (Priv.ready()) {
                    Priv.run("appops set " + act.getPackageName() + " SYSTEM_ALERT_WINDOW allow", 15);
                }
            } catch (java.io.IOException | RuntimeException ignored) {
                // the screen below is the way then
            }
            act.ui.post(() -> {
                if (FloatingPhone.canDraw(act)) {
                    FloatingPhone.sync(act);
                    paintFloating();
                    return;
                }
                try {
                    act.startActivity(FloatingPhone.permissionIntent(act));
                    Toast.makeText(act, "Switch on \"Allow display over other apps\" for LinkMeter, then come back.", Toast.LENGTH_LONG).show();
                } catch (RuntimeException e) {
                    Toast.makeText(act, "Open Settings > Apps > LinkMeter > Display over other apps.", Toast.LENGTH_LONG).show();
                }
            });
        }, "linkmeter-overlay-permission").start();
    }

    // ------------------------------------------------------------------------------------------------ Fast Wi-Fi

    /** Fast Wi-Fi's one option (docs/FAST_WIFI.md); the switch itself is on Home and in the quick settings tile. */
    private void buildFast(LinearLayout col) {
        LinearLayout card = Ui.card(act, "Fast Wi-Fi", "Switched on and off on " + HOME + " (\"Internet for this tablet\") or with the "
                + "Fast Wi-Fi tile: swipe down twice from the top of the screen, press the pencil and drag the tile in.");
        Ui.Toggle quic = new Ui.Toggle(act, "Steer apps to their faster way (recommended)",
                "Chrome, YouTube and other apps try QUIC first, a way that LinkMeter has to pass on packet by packet. When it is "
                + "turned away at once they use their usual TCP way straight away, which costs both devices far less work: more "
                + "speed on this tablet and less battery. Switch it off only if an app does not connect.",
                Cfg.fastBlockQuic(act), (b, on) -> {
                    Cfg.setFastBlockQuic(act, on);
                    TunStack e = FastVpn.engine;
                    if (e != null) {
                        e.blockQuic(on);
                    }
                });
        card.addView(quic.view, Ui.lp(act, 6));
        Ui.Toggle early = new Ui.Toggle(act, "Open known servers at once (recommended)",
                "A page opens many connections, most of them to servers that were reached a moment ago. For those, LinkMeter answers the "
                + "app right away and lets the phone finish reaching the server meanwhile, which saves a round trip on every connection: "
                + "pages start sooner. A server that then fails ends the connection with a reset, as a server that drops it would. "
                + "Switch it off only if an app misbehaves.",
                Cfg.fastEarly(act), (b, on) -> {
                    Cfg.setFastEarly(act, on);
                    TunStack e = FastVpn.engine;
                    if (e != null) {
                        e.early(on);
                    }
                });
        card.addView(early.view, Ui.lp(act, 6));
        card.addView(Ui.text(act, "Fast Wi-Fi's Wi-Fi", 14.5f, Ui.FG, false), Ui.lp(act, 10));
        Ui.Choice link = new Ui.Choice(act, new String[] {"The phone's hotspot", "Its own Wi-Fi"},
                FastRules.LINK_DIRECT.equals(Cfg.fastLink(act)) ? 1 : 0,
                i -> Cfg.setFastLink(act, i == 1 ? FastRules.LINK_DIRECT : FastRules.LINK_HOTSPOT));
        card.addView(link.view, Ui.lp(act, 6));
        card.addView(Ui.hint(act, "The phone's hotspot: the tablet stays on the hotspot it knows; switching is instant. Its own Wi-Fi: "
                + "the phone switches its hotspot (and with it the carrier's tethering) completely off and opens its own Wi-Fi Direct "
                + "network on 2.4 GHz (" + FastRules.FAST_NET + "), which the tablet joins by itself; Hotspot on Home switches back. "
                + "Try this one if Fast Wi-Fi is still slow over the hotspot. The phone needs Shizuku for it."), Ui.lp(act, 4));
        String lately = Cfg.fastLog(act);
        if (!lately.isEmpty()) {
            // Fast Wi-Fi stays on until you switch it off; if it ever stops, this says who or what did it
            card.addView(Ui.text(act, "What changed it lately", 14.5f, Ui.FG, false), Ui.lp(act, 10));
            card.addView(Ui.hint(act, lately), Ui.lp(act, 4));
        }
        col.addView(card, Ui.lp(act, 12));
    }

    // ------------------------------------------------------------------------------------------------ Activity Log

    /** docs/plan/progress/network-activity-log.md: this tablet's own card, independent of the phone's. */
    private void buildActivityLog(LinearLayout col) {
        activityLog = new ActivityLogCard(act);
        col.addView(activityLog.view, Ui.lp(act, 12));
    }

    // ------------------------------------------------------------------------------------------------ pairing and app

    private void buildPairing(LinearLayout col) {
        LinearLayout card = Ui.card(act, "Pairing and app", null);
        card.addView(Ui.hint(act, "Tablet app " + version() + ". The phone's version and the button that updates the phone are in "
                + "the " + PHONE + " tab."), Ui.lp(act, 2));
        card.addView(Ui.row(act,
                Ui.button(act, "App info and permissions", v -> act.openAppInfo()),
                Ui.button(act, "Switch role", v -> confirmRole())), Ui.lp(act, 8));
        card.addView(Ui.danger(act, "Pair again (new secret)", v -> confirmPair()), Ui.lp(act, 2));
        card.addView(Ui.hint(act, "Only if the phone was paired with something it should not trust: the tablet makes a new secret, "
                + "and the phone must pair again (on the phone: Forget all tablets, then Pair tablet)."), Ui.lp(act, 2));
        col.addView(card, Ui.lp(act, 12));
    }

    private String version() {
        try {
            return act.getPackageManager().getPackageInfo(act.getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return "?";
        }
    }

    private void confirmPair() {
        new AlertDialog.Builder(act)
                .setTitle("Make a new secret?")
                .setMessage("The phone will no longer know this tablet until they are paired again: on the phone tap Pair tablet "
                        + "(with the tablet on the phone's hotspot), then open " + HOME + " here. The saved copy of the phone's texts on "
                        + "this tablet is erased too (it may be another phone next).")
                .setPositiveButton("New secret", (d, w) -> {
                    Cfg.resetToken(act);
                    TextsVault.wipe(act);
                    BtLink.closeSoon(); // its connection was made with the old secret
                    paintLink(); // and so was its "Ready"
                    Toast.makeText(act, "Done. On the phone tap Pair tablet, then open " + HOME + ".", Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmRole() {
        new AlertDialog.Builder(act)
                .setTitle("Switch this device's role?")
                .setMessage("This device is set up as the TABLET. Switching shows the first screen again, where it can be made the "
                        + "phone. Its pairing and settings are kept.")
                .setPositiveButton("Switch role", (d, w) -> act.chooseRole(""))
                .setNegativeButton("Cancel", null)
                .show();
    }
}
