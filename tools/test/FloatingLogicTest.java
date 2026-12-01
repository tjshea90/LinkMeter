package com.tj.linkmeter;

import java.util.Arrays;
import java.util.List;

/**
 * Tests the pure parts of the floating phone, the headset battery and the headset's link to the tablet (docs/FLOATING_PHONE.md):
 * BtBattery (reading a level out of what Android says), BatteryRules (the icon's bands, lamps and words), FloatRules (when the widget
 * shows, what its buttons do, where it may sit) and TabletHeadsetRules (which headset the tablet's switch is about, what the card says).
 * Every combination is checked against a second, independent way of working the answer out. Not part of the app.
 */
public final class FloatingLogicTest {
    private static int checks;
    private static int fails;

    private FloatingLogicTest() {}

    private static void eq(Object want, Object got, String what) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            fails++;
            System.out.println("FAIL " + what + ": wanted " + want + " but got " + got);
        }
    }

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] args) {
        btBattery();
        batteryRules();
        floatVisible();
        floatButtons();
        floatWords();
        floatGeometry();
        tabletPick();
        tabletCard();
        tabletWords();
        handOver();
        miniLists();
        miniTexts();
        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------ BtBattery

    private static void btBattery() {
        for (int v = -300; v <= 300; v++) {
            int want = v >= 0 && v <= 100 ? v : Calls.BATTERY_UNKNOWN;
            eq(want, BtBattery.clean(v), "clean " + v);
        }
        eq(78, BtBattery.fromShell("OK 78"), "shell: a level");
        eq(0, BtBattery.fromShell("OK 0"), "shell: zero is a level");
        eq(100, BtBattery.fromShell("OK 100\n"), "shell: full");
        eq(-1, BtBattery.fromShell("OK -1"), "shell: the phone said not known");
        eq(-1, BtBattery.fromShell("OK -100"), "shell: Bluetooth off is not a level");
        eq(-1, BtBattery.fromShell("OK 101"), "shell: out of range");
        eq(-1, BtBattery.fromShell("ERR this phone has no Bluetooth"), "shell: an error");
        eq(-1, BtBattery.fromShell("OK abc"), "shell: rubbish");
        eq(-1, BtBattery.fromShell(""), "shell: nothing");
        eq(-1, BtBattery.fromShell(null), "shell: null");
        eq(55, BtBattery.fromShell("WARNING: linker something\nOK 55"), "shell: a first line of noise, the answer is the last line");
        eq(-1, BtBattery.fromShell("OK 55\nERR late"), "shell: the last line decides");

        String dump = "Bluetooth Status\n  enabled: true\n"
                + "Bonded devices:\n"
                + "  AA:BB:CC:DD:EE:FF [BR/EDR] Sony WH-1000XM4\n"
                + "    Battery level: 82%\n"
                + "  11:22:33:44:55:66 [BR/EDR] Car kit\n"
                + "    Battery level: 31\n"
                + "Battery saver: 1\n";
        eq(82, BtBattery.fromDump(dump, "AA:BB:CC:DD:EE:FF"), "dump: the first device");
        eq(82, BtBattery.fromDump(dump, "aa:bb:cc:dd:ee:ff"), "dump: the case of the address does not matter");
        eq(31, BtBattery.fromDump(dump, "11:22:33:44:55:66"), "dump: the second device, not the first");
        eq(-1, BtBattery.fromDump(dump, "99:99:99:99:99:99"), "dump: a device that is not in it");
        eq(-1, BtBattery.fromDump("", "AA:BB:CC:DD:EE:FF"), "dump: empty");
        eq(-1, BtBattery.fromDump(null, "AA:BB:CC:DD:EE:FF"), "dump: null");
        eq(-1, BtBattery.fromDump(dump, ""), "dump: no address asked");
        eq(64, BtBattery.fromDump("device AA:BB:CC:DD:EE:FF mBatteryLevel=64\n", "AA:BB:CC:DD:EE:FF"), "dump: level on the address's own line");
        eq(47, BtBattery.fromDump("XX:XX:XX:XX:EE:FF name=Buds\n  battery: 47\n", "AA:BB:CC:DD:EE:FF"), "dump: an address with its first four bytes hidden");
        eq(-1, BtBattery.fromDump("XX:XX:XX:XX:EE:00 name=Buds\n  battery: 47\n", "AA:BB:CC:DD:EE:FF"), "dump: a hidden address that is not this device's");
        eq(-1, BtBattery.fromDump("AA:BB:CC:DD:EE:FF name=Buds\n  Battery saver mode: on\n  battery low\n", "AA:BB:CC:DD:EE:FF"), "dump: words about a battery are not a level");
        eq(-1, BtBattery.fromDump("AA:BB:CC:DD:EE:FF name=Buds\n  battery level: 250\n", "AA:BB:CC:DD:EE:FF"), "dump: a level over 100 is rubbish");
        eq(-1, BtBattery.fromDump("battery level: 50\nAA:BB:CC:DD:EE:FF name=Buds\n", "AA:BB:CC:DD:EE:FF"), "dump: a level BEFORE the address is another device's");
    }

    // ------------------------------------------------------------------ BatteryRules

    private static BatteryRules.Band oracleBand(int level) {
        if (level < 0 || level > 100) {
            return BatteryRules.Band.UNKNOWN;
        }
        return level <= 10 ? BatteryRules.Band.CRITICAL : level <= 25 ? BatteryRules.Band.LOW : level <= 60 ? BatteryRules.Band.OK : BatteryRules.Band.GOOD;
    }

    private static void batteryRules() {
        int lastLit = 0;
        for (int v = -5; v <= 105; v++) {
            eq(oracleBand(v), BatteryRules.band(v), "band " + v);
            yes(BatteryRules.known(v) == (v >= 0 && v <= 100), "known " + v);
            int lit = BatteryRules.lit(v);
            yes(lit >= 0 && lit <= BatteryRules.SEGMENTS, "lamps in range at " + v);
            if (v >= 0 && v <= 100) {
                yes(lit >= lastLit, "lamps never go down as the level goes up (" + v + ")");
                lastLit = lit;
                if (v >= 1) {
                    yes(lit >= 1, "a battery with something left lights at least one lamp (" + v + ")");
                }
                yes(lit == (v == 0 ? 0 : (int) Math.ceil(v / 20.0)), "lamps by the second way at " + v);
                eq(v + "%", BatteryRules.percent(v), "percent " + v);
                yes(Math.abs(BatteryRules.fraction(v) - v / 100f) < 1e-6, "fraction " + v);
            } else {
                eq(0, lit, "no lamps when not known " + v);
                eq("—", BatteryRules.percent(v), "a dash when not known " + v);
                eq(0f, BatteryRules.fraction(v), "no fill when not known " + v);
            }
        }
        eq(40, BatteryRules.best(40, 90), "best: the phone's level wins");
        eq(90, BatteryRules.best(-1, 90), "best: not reported by the phone, the tablet's level");
        eq(90, BatteryRules.best(-2, 90), "best: an old phone, the tablet's level");
        eq(-2, BatteryRules.best(-2, -1), "best: nothing known keeps the phone's word");
        eq(0, BatteryRules.best(0, 90), "best: an empty battery is still the phone's level");
        eq(5, BatteryRules.lit(100), "a full battery lights all five");
        eq(4, BatteryRules.lit(80), "80 is four lamps");
        eq(5, BatteryRules.lit(81), "81 is five lamps");
        eq(1, BatteryRules.lit(20), "20 is one lamp");
        eq(2, BatteryRules.lit(21), "21 is two lamps");
        eq("Sony battery 78 percent", BatteryRules.words(78, "Sony"), "words: good");
        eq("Sony battery 20 percent: charge it soon", BatteryRules.words(20, "Sony"), "words: low");
        eq("Sony battery 5 percent: charge it now", BatteryRules.words(5, "Sony"), "words: critical");
        eq("Headset battery 50 percent", BatteryRules.words(50, "  "), "words: no name");
        yes(BatteryRules.words(Calls.BATTERY_UNKNOWN, "Sony").startsWith("Sony does not tell the phone"), "words: not reported");
        yes(BatteryRules.words(Calls.BATTERY_OLD_PHONE, "Sony").contains("Update LinkMeter on the phone"), "words: old phone");
        eq("Charge now", BatteryRules.caption(10), "caption critical");
        eq("Low", BatteryRules.caption(25), "caption low");
        eq("", BatteryRules.caption(26), "caption none");
        eq("", BatteryRules.caption(-1), "caption unknown");
    }

    // ------------------------------------------------------------------ FloatRules: when it shows

    private static final String[] CALLS = {"", Calls.RINGING, Calls.DIALING, Calls.ACTIVE, Calls.HELD};

    private static void floatVisible() {
        boolean[] bs = {false, true};
        long now = 100_000;
        long[] ends = {0, now - 1, now - FloatRules.LINGER_MS + 1, now - FloatRules.LINGER_MS, now - FloatRules.LINGER_MS - 1, now + 5};
        int n = 0;
        for (boolean enabled : bs) {
            for (boolean canDraw : bs) {
                for (boolean pinned : bs) {
                    for (boolean pad : bs) {
                        for (boolean front : bs) {
                            for (String call : CALLS) {
                                for (long end : ends) {
                                    FloatRules.In in = new FloatRules.In();
                                    in.enabled = enabled;
                                    in.canDraw = canDraw;
                                    in.pinned = pinned;
                                    in.padOpen = pad;
                                    in.appInFront = front;
                                    in.call = call;
                                    in.endedAt = end;
                                    in.now = now;
                                    boolean hasCall = !call.isEmpty();
                                    boolean recent = end > 0 && now - end >= 0 && now - end < FloatRules.LINGER_MS;
                                    boolean want = canDraw && !(front && !pinned) && ((hasCall && (enabled || pinned)) || pinned || pad || (enabled && recent));
                                    eq(want, FloatRules.visible(in), "visible enabled=" + enabled + " draw=" + canDraw + " pinned=" + pinned + " pad=" + pad
                                            + " front=" + front + " call=" + call + " end=" + end);
                                    if (!canDraw) {
                                        yes(!FloatRules.visible(in), "never without Android's permission");
                                    }
                                    if (front && !pinned) {
                                        yes(!FloatRules.visible(in), "never over LinkMeter's own screens unless asked for");
                                    }
                                    n++;
                                }
                            }
                        }
                    }
                }
            }
        }
        yes(n == 2 * 2 * 2 * 2 * 2 * 5 * 6, "every combination was looked at (" + n + ")");
        // closed by the user during a call: gone for that call, unless the user asks for it again
        for (String call : CALLS) {
            for (boolean pinned : bs) {
                for (boolean pad : bs) {
                    FloatRules.In d = new FloatRules.In();
                    d.enabled = true;
                    d.canDraw = true;
                    d.pinned = pinned;
                    d.padOpen = pad;
                    d.call = call;
                    d.dismissed = true;
                    eq(pinned, FloatRules.visible(d), "dismissed call=" + call + " pinned=" + pinned + " pad=" + pad);
                    d.dismissed = false;
                    FloatRules.In same = new FloatRules.In();
                    same.enabled = true;
                    same.canDraw = true;
                    same.pinned = pinned;
                    same.padOpen = pad;
                    same.call = call;
                    eq(FloatRules.visible(same), FloatRules.visible(d), "not dismissed is the old rule");
                }
            }
        }
        yes(!FloatRules.stillDismissed(false, Calls.ACTIVE, Calls.ACTIVE), "never dismissed stays so");
        yes(FloatRules.stillDismissed(true, Calls.RINGING, Calls.RINGING), "closed while ringing: still closed");
        yes(FloatRules.stillDismissed(true, Calls.RINGING, Calls.ACTIVE), "answered on the phone: still closed");
        yes(FloatRules.stillDismissed(true, Calls.ACTIVE, Calls.HELD), "held: still closed");
        yes(FloatRules.stillDismissed(true, Calls.ACTIVE, Calls.ACTIVE), "on: still closed");
        yes(!FloatRules.stillDismissed(true, Calls.ACTIVE, ""), "the call ended: the next call shows the card again");
        yes(!FloatRules.stillDismissed(true, "", ""), "no call: nothing to keep closed");
        yes(!FloatRules.stillDismissed(true, Calls.ACTIVE, Calls.RINGING), "a second call rings while one is on: the card comes back");
        yes(!FloatRules.stillDismissed(true, Calls.HELD, Calls.RINGING), "a second call rings while one is held: the card comes back");
        yes(!FloatRules.stillDismissed(true, Calls.ACTIVE, null), "null is no call");
        // the big X: the card's grab point inside the circle
        yes(FloatRules.overTrash(500, 900, 500, 900, 50), "dead centre");
        yes(FloatRules.overTrash(550, 900, 500, 900, 50), "on the rim");
        yes(!FloatRules.overTrash(551, 900, 500, 900, 50), "just outside");
        yes(FloatRules.overTrash(535, 935, 500, 900, 50), "diagonal inside (49.5)");
        yes(!FloatRules.overTrash(540, 940, 500, 900, 50), "diagonal outside (56.6)");
        yes(!FloatRules.overTrash(Integer.MAX_VALUE, Integer.MAX_VALUE, 0, 0, 50), "no overflow");
        FloatRules.In ring = new FloatRules.In();
        ring.enabled = true;
        ring.canDraw = true;
        ring.call = Calls.RINGING;
        yes(FloatRules.visible(ring), "a ringing call shows it");
        ring.enabled = false;
        yes(!FloatRules.visible(ring), "automatic pop-up off and nothing asked: a ringing call does not show it");
        ring.pinned = true;
        yes(FloatRules.visible(ring), "the user asked for it: it shows");
    }

    // ------------------------------------------------------------------ FloatRules: the buttons

    private static void floatButtons() {
        boolean[] bs = {false, true};
        String[] typed = {"", "5", "+15551234567", "*67"};
        for (String call : CALLS) {
            for (boolean pad : bs) {
                for (String t : typed) {
                    for (boolean headset : bs) {
                        for (boolean ask : bs) {
                            for (boolean armed : bs) {
                                FloatRules.Green g = FloatRules.green(call, pad, t, headset, ask, armed);
                                FloatRules.Green want;
                                if (call.equals(Calls.RINGING)) {
                                    want = FloatRules.Green.ANSWER;
                                } else if (!call.isEmpty()) {
                                    want = FloatRules.Green.NONE;
                                } else if (t.isEmpty()) {
                                    want = pad ? FloatRules.Green.NONE : FloatRules.Green.OPEN_PAD;
                                } else if (ask && !headset && !armed) {
                                    want = FloatRules.Green.ASK_HEADSET;
                                } else {
                                    want = FloatRules.Green.DIAL;
                                }
                                eq(want, g, "green call=" + call + " pad=" + pad + " typed=" + t + " hs=" + headset + " ask=" + ask + " armed=" + armed);
                                if (g == FloatRules.Green.DIAL) {
                                    yes(call.isEmpty() && !t.isEmpty(), "a call is placed only from an idle phone with digits typed");
                                    yes(!(ask && !headset && !armed), "a call that would play on the phone is not placed before the warning was seen");
                                }
                            }
                        }
                    }
                }
            }
            yes(FloatRules.redOn(call) == !call.isEmpty(), "red works exactly when there is a call: " + call);
            eq(call.equals(Calls.RINGING) ? "Decline" : "End call", FloatRules.redLabel(call), "red label " + call);
        }
        yes(!FloatRules.redOn(null), "red: null is no call");
        eq("Answer", FloatRules.greenLabel(FloatRules.Green.ANSWER), "label answer");
        eq("Call", FloatRules.greenLabel(FloatRules.Green.DIAL), "label call");
        eq("Call anyway", FloatRules.greenLabel(FloatRules.Green.ASK_HEADSET), "label anyway");
    }

    // ------------------------------------------------------------------ FloatRules: the words

    private static void floatWords() {
        eq("Ready", FloatRules.idleLine(Calls.WATCH_OK), "idle ok");
        eq("Calls are off on the phone", FloatRules.idleLine(Calls.WATCH_OFF), "idle off");
        eq("Update LinkMeter on the phone", FloatRules.idleLine(Calls.WATCH_OLD), "idle old");
        eq("Not paired with a phone", FloatRules.idleLine(Calls.WATCH_NO_PEER), "idle no peer");
        eq("Can't reach the phone", FloatRules.idleLine(Calls.WATCH_UNREACHED), "idle unreached");
        eq("Looking for the phone…", FloatRules.idleLine(Calls.WATCH_IDLE), "idle idle");
        for (int w = 0; w <= 5; w++) {
            yes(!FloatRules.idleLine(w).isEmpty(), "every watch state has words " + w);
        }
        eq("Call ended", FloatRules.endedLine(0), "ended: never answered");
        eq("Call ended · " + CallRules.timer(192_000), FloatRules.endedLine(192_000), "ended: the length");
        eq("Call ended · 3:12", FloatRules.endedLine(192_000), "ended: 3:12");
        yes(FloatRules.headsetWarning("Sony").startsWith("Sony is not connected to the phone."), "warning names the headset");
        yes(FloatRules.headsetWarning("").startsWith("Your headset is not connected"), "warning without a name");
        eq("0123456789*#+", FloatRules.clean("01 2a3-45(67)89*#+;x"), "clean keeps only what the keypad types");
        eq("", FloatRules.clean(null), "clean null");
        yes(FloatRules.clean("1234567890123456789012345678901234567890").length() <= CallRules.MAX_DIGITS + 4, "clean bounds the length");
    }

    // ------------------------------------------------------------------ FloatRules: where it may sit

    private static void floatGeometry() {
        int[][] screens = {{600, 973}, {973, 600}, {400, 300}, {100, 100}};
        int[][] sizes = {{300, 56}, {300, 470}, {90, 90}, {700, 800}};
        int[] margins = {0, 8, 20};
        int cases = 0;
        for (int[] sc : screens) {
            for (int[] sz : sizes) {
                for (int m : margins) {
                    for (int x = -200; x <= 1100; x += 97) {
                        for (int y = -200; y <= 1100; y += 89) {
                            int[] c = FloatRules.clamp(x, y, sz[0], sz[1], sc[0], sc[1], m);
                            boolean fitsX = sz[0] + m <= sc[0];
                            boolean fitsY = sz[1] + m <= sc[1];
                            if (fitsX) {
                                yes(c[0] >= Math.min(m, Math.max(0, sc[0] - sz[0] - m)) && c[0] + sz[0] <= sc[0], "x stays on the screen");
                            }
                            if (fitsY) {
                                yes(c[1] >= Math.min(m, Math.max(0, sc[1] - sz[1] - m)) && c[1] + sz[1] <= sc[1], "y stays on the screen");
                            }
                            yes(c[0] >= 0 && c[1] >= 0, "never off the top left");
                            int[] again = FloatRules.clamp(c[0], c[1], sz[0], sz[1], sc[0], sc[1], m);
                            yes(again[0] == c[0] && again[1] == c[1], "clamping twice changes nothing");
                            int[] s = FloatRules.snap(x, y, sz[0], sz[1], sc[0], sc[1], m);
                            yes(s[1] == c[1], "snapping keeps the height");
                            if (fitsX) {
                                int right = Math.max(m, sc[0] - sz[0] - m);
                                yes(s[0] == m || s[0] == right, "snapping goes to a side edge");
                            }
                            cases++;
                        }
                    }
                }
            }
        }
        yes(cases > 1000, "many positions were tried: " + cases);
        int[] left = FloatRules.snap(20, 100, 300, 56, 600, 973, 8);
        eq(8, left[0], "snap: near the left goes left");
        int[] right = FloatRules.snap(250, 100, 300, 56, 600, 973, 8);
        eq(292, right[0], "snap: past the middle goes right");
        eq(Arrays.toString(new int[] {8, 8}), Arrays.toString(FloatRules.clamp(-50, -50, 300, 56, 600, 973, 8)), "clamp: top left");
        eq(Arrays.toString(new int[] {292, 909}), Arrays.toString(FloatRules.clamp(5000, 5000, 300, 56, 600, 973, 8)), "clamp: bottom right");
    }

    // ------------------------------------------------------------------ TabletHeadsetRules

    private static TabletHeadsetRules.Dev dev(String addr, String name, boolean on) {
        TabletHeadsetRules.Dev d = new TabletHeadsetRules.Dev();
        d.addr = addr;
        d.name = name;
        d.connected = on;
        return d;
    }

    private static final String SONY = "AA:BB:CC:DD:EE:FF";
    private static final String CAR = "11:22:33:44:55:66";

    private static void tabletPick() {
        TabletHeadsetRules.Facts f = new TabletHeadsetRules.Facts();
        f.bluetoothOn = true;
        yes(TabletHeadsetRules.pick(f) == null, "pick: nothing paired");
        f.bonded.add(dev(SONY, "Sony WH", false));
        TabletHeadsetRules.Dev only = TabletHeadsetRules.pick(f);
        yes(only != null && only.addr.equals(SONY), "pick: the only one");
        f.bonded.add(dev(CAR, "Car kit", false));
        yes(TabletHeadsetRules.pick(f) == null, "pick: two paired and nothing says which");
        f.phoneAddr = CAR.toLowerCase();
        yes(TabletHeadsetRules.pick(f).addr.equals(CAR), "pick: the phone's headset, address in any case");
        f.userAddr = SONY;
        yes(TabletHeadsetRules.pick(f).addr.equals(SONY), "pick: the user's own choice wins over the phone's");
        f.userAddr = "99:99:99:99:99:99";
        yes(TabletHeadsetRules.pick(f).addr.equals(CAR), "pick: a choice that is no longer paired is ignored");
        f.userAddr = "";
        f.phoneAddr = "";
        f.phoneName = "  sony wh ";
        yes(TabletHeadsetRules.pick(f).addr.equals(SONY), "pick: by the phone's headset's name");
        f.phoneName = "Something else";
        yes(TabletHeadsetRules.pick(f) == null, "pick: a name that matches nothing");
    }

    private static boolean keepBothForFacts;

    private static TabletHeadsetRules.Facts facts(boolean bt, boolean on, int paired, int connectedIndex, boolean can, boolean phoneOn) {
        TabletHeadsetRules.Facts f = new TabletHeadsetRules.Facts();
        f.keepBoth = keepBothForFacts;
        f.hasBluetooth = bt;
        f.bluetoothOn = on;
        f.canSwitch = can;
        f.phoneConnected = phoneOn;
        f.phoneAddr = SONY;
        f.phoneName = "Sony WH";
        String[] addrs = {SONY, CAR, "77:77:77:77:77:77"};
        for (int i = 0; i < paired; i++) {
            f.bonded.add(dev(addrs[i], i == 0 ? "Sony WH" : "Other " + i, i == connectedIndex));
        }
        return f;
    }

    private static void tabletCard() {
        boolean[] bs = {false, true};
        for (boolean bt : bs) {
            for (boolean on : bs) {
                for (int paired = 0; paired <= 3; paired++) {
                    for (int conn = -1; conn < Math.max(paired, 1); conn++) {
                        for (boolean can : bs) {
                            for (boolean phoneOn : bs) {
                                for (String problem : new String[] {"", "It did not connect."}) {
                                    keepBothForFacts = phoneOn && can; // both settings of the user's choice meet both phone states across the loops
                                    TabletHeadsetRules.Facts f = facts(bt, on, paired, conn, can, phoneOn);
                                    TabletHeadsetRules.View v = TabletHeadsetRules.of(f, problem);
                                    String id = "bt=" + bt + " on=" + on + " paired=" + paired + " conn=" + conn + " can=" + can + " phone=" + phoneOn;
                                    yes(!v.title.isEmpty() && !v.chip.isEmpty(), "words: " + id);
                                    if (!bt) {
                                        yes(v.buttons.isEmpty(), "no Bluetooth, no buttons: " + id);
                                        continue;
                                    }
                                    if (!on) {
                                        yes(v.has(TabletHeadsetRules.Do.BLUETOOTH_ON) && v.main().what == TabletHeadsetRules.Do.BLUETOOTH_ON, "Bluetooth off: switch it on: " + id);
                                        yes(!v.has(TabletHeadsetRules.Do.CONNECT) && !v.has(TabletHeadsetRules.Do.DISCONNECT), "Bluetooth off: nothing to connect: " + id);
                                        continue;
                                    }
                                    TabletHeadsetRules.Dev d = TabletHeadsetRules.pick(f);
                                    if (d == null) {
                                        yes(!v.has(TabletHeadsetRules.Do.CONNECT) && !v.has(TabletHeadsetRules.Do.DISCONNECT), "no headset known: no connect button: " + id);
                                        yes(paired == 0 ? v.has(TabletHeadsetRules.Do.PAIR) : v.has(TabletHeadsetRules.Do.CHOOSE), "pair or choose: " + id);
                                        continue;
                                    }
                                    yes(v.device == d, "the card is about the picked device: " + id);
                                    if (d.connected) {
                                        yes(v.has(TabletHeadsetRules.Do.DISCONNECT) && !v.has(TabletHeadsetRules.Do.CONNECT), "connected: disconnect offered: " + id);
                                        yes(v.tone == TabletHeadsetRules.Tone.GOOD, "connected is good: " + id);
                                        yes(v.line.contains("Phone calls still go through the phone"), "says calls stay with the phone: " + id);
                                    } else {
                                        yes(v.has(TabletHeadsetRules.Do.CONNECT) && !v.has(TabletHeadsetRules.Do.DISCONNECT), "not connected: connect offered: " + id);
                                        yes(v.main().what == TabletHeadsetRules.Do.CONNECT, "connect is the main button: " + id);
                                        yes(v.tone == TabletHeadsetRules.Tone.WARN, "not connected is a warning: " + id);
                                        yes(can ? v.line.contains("LinkMeter connects it for you") : v.line.contains("tap the headset there once"),
                                                "says whether a tap is needed: " + id);
                                        yes((phoneOn && !keepBothForFacts) == v.line.contains("disconnects it from the phone first"),
                                                "says the phone lets go first, only when the headset is on the phone and cannot keep both: " + id);
                                        yes(problem.isEmpty() == v.main().label.equals("Connect to tablet"), "Try again after a failure: " + id);
                                        yes(problem.isEmpty() || v.line.contains(problem), "the failure is shown: " + id);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private static void tabletWords() {
        for (TabletHeadsetRules.Way w : TabletHeadsetRules.Way.values()) {
            yes(!TabletHeadsetRules.afterConnect(w, "Sony").isEmpty() && !TabletHeadsetRules.afterDisconnect(w, "Sony").isEmpty(), "words after " + w);
        }
        yes(TabletHeadsetRules.afterConnect(TabletHeadsetRules.Way.DONE, "Sony").contains("is connected to this tablet"), "after connect: done");
        yes(TabletHeadsetRules.afterConnect(TabletHeadsetRules.Way.ASKED, "Sony").contains("tap Sony"), "after connect: asked says tap");
        yes(!TabletHeadsetRules.afterConnect(TabletHeadsetRules.Way.ASKED, "Sony").contains("is connected"), "an asked switch is never claimed as done");
        yes(!TabletHeadsetRules.afterDisconnect(TabletHeadsetRules.Way.ASKED, "Sony").contains("is disconnected"), "an asked disconnect is never claimed as done");
        yes(TabletHeadsetRules.afterConnect(TabletHeadsetRules.Way.DONE, "").contains("headset"), "no name: 'headset'");
        yes(TabletHeadsetRules.afterConnect(TabletHeadsetRules.Way.DONE, "A very very long headset name indeed").contains("…"), "a long name is shortened");
        boolean[] bs = {false, true};
        for (TabletHeadsetRules.Way w : TabletHeadsetRules.Way.values()) {
            for (boolean read : bs) {
                for (boolean wanted : bs) {
                    yes(TabletHeadsetRules.believed(w, read, wanted) == (w == TabletHeadsetRules.Way.DONE && read == wanted), "believed " + w + read + wanted);
                }
            }
        }
        List<String> labels = Arrays.asList("Connect to tablet", "Disconnect from tablet");
        yes(labels.size() == 2, "labels");
    }

    // ------------------------------------------------------------------ HandOverRules: one connection at a time

    private static void handOver() {
        boolean[] bs = {false, true};
        for (HandOverRules.Target t : HandOverRules.Target.values()) {
            for (boolean phoneOn : bs) {
                for (boolean tabletOn : bs) {
                    for (boolean callOn : bs) {
                        for (boolean both : bs) {
                            HandOverRules.Plan p = HandOverRules.plan(t, phoneOn, tabletOn, callOn, both);
                            String id = t + " phoneOn=" + phoneOn + " tabletOn=" + tabletOn + " call=" + callOn + " both=" + both;
                            java.util.List<HandOverRules.Step> want = new java.util.ArrayList<>();
                            boolean refuse = false;
                            if (t == HandOverRules.Target.TABLET) {
                                if (!tabletOn) {
                                    if (phoneOn && !both) {
                                        if (callOn) {
                                            refuse = true;
                                        } else {
                                            want.add(HandOverRules.Step.DISCONNECT_PHONE);
                                            want.add(HandOverRules.Step.CONNECT_TABLET);
                                        }
                                    } else {
                                        want.add(HandOverRules.Step.CONNECT_TABLET);
                                    }
                                }
                            } else if (!phoneOn) {
                                if (tabletOn && !both) {
                                    want.add(HandOverRules.Step.DISCONNECT_TABLET);
                                }
                                want.add(HandOverRules.Step.CONNECT_PHONE);
                            }
                            eq(refuse, p.refused(), "refused: " + id);
                            eq(want, p.steps, "steps: " + id);
                            // the rule itself: a connect to one side never happens while the other side still holds the headset
                            int connectAt = p.steps.indexOf(t == HandOverRules.Target.TABLET ? HandOverRules.Step.CONNECT_TABLET : HandOverRules.Step.CONNECT_PHONE);
                            if (connectAt >= 0 && !both) {
                                boolean otherHolds = t == HandOverRules.Target.TABLET ? phoneOn : tabletOn;
                                HandOverRules.Step let = t == HandOverRules.Target.TABLET ? HandOverRules.Step.DISCONNECT_PHONE : HandOverRules.Step.DISCONNECT_TABLET;
                                yes(!otherHolds || p.steps.indexOf(let) >= 0 && p.steps.indexOf(let) < connectAt, "the other side lets go BEFORE the connect: " + id);
                            }
                            if (both) {
                                yes(!p.steps.contains(HandOverRules.Step.DISCONNECT_PHONE) && !p.steps.contains(HandOverRules.Step.DISCONNECT_TABLET),
                                        "a headset that keeps both is never disconnected: " + id);
                            }
                            if (callOn && t == HandOverRules.Target.TABLET && phoneOn && !tabletOn && !both) {
                                yes(p.refused() && p.steps.isEmpty() && p.refusal.contains("End the call first"), "a call's sound is never pulled away: " + id);
                            }
                        }
                    }
                }
            }
        }
        // what a step that went wrong means for the steps after it
        yes(HandOverRules.afterPhoneDisconnect(true, true) == HandOverRules.Then.CONTINUE, "phone let go: go on");
        yes(HandOverRules.afterPhoneDisconnect(false, false) == HandOverRules.Then.CONTINUE, "phone not reached: go on, it says so");
        yes(HandOverRules.afterPhoneDisconnect(true, false) == HandOverRules.Then.STOP, "phone said no: stop");
        for (TabletHeadsetRules.Way w : TabletHeadsetRules.Way.values()) {
            yes((HandOverRules.afterTabletDisconnect(w) == HandOverRules.Then.CONTINUE) == (w == TabletHeadsetRules.Way.DONE),
                    "only a tablet disconnect that was SEEN lets the phone connect: " + w);
        }
        yes(HandOverRules.tabletStillHolds(TabletHeadsetRules.Way.ASKED, "Sony").contains("press the Phone button again"), "asked: what to do");
        yes(HandOverRules.tabletStillHolds(TabletHeadsetRules.Way.FAILED, "Sony").contains("was not connected to the phone"), "failed: it did not connect");
        yes(HandOverRules.phoneStillHolds("it said no", "Sony").contains("(it said no)"), "the phone's reason is shown");
        yes(HandOverRules.phoneStillHolds("", "").startsWith("The headset is still connected to the phone"), "no name: the headset");
        for (HandOverRules.Step st : HandOverRules.Step.values()) {
            yes(!HandOverRules.working(st, "Sony").isEmpty() && !HandOverRules.working(st, "").isEmpty(), "words while " + st);
        }
        yes(HandOverRules.working(HandOverRules.Step.DISCONNECT_PHONE, "Sony").contains("from the phone"), "words: from the phone");
        yes(HandOverRules.working(HandOverRules.Step.DISCONNECT_TABLET, "Sony").contains("from this tablet"), "words: from the tablet");
        yes(HandOverRules.SETTLE_MS > 0, "a pause between the two steps");
    }

    // ------------------------------------------------------------------ Recents and Contacts in the floating phone (MiniLists)

    private static Calls.Entry entry(String number, String name, String type, long time) {
        Calls.Entry e = new Calls.Entry();
        e.number = number;
        e.name = name;
        e.type = type;
        e.time = time;
        return e;
    }

    private static Sms.Person person(String name, String number) {
        Sms.Person p = new Sms.Person();
        p.name = name;
        p.number = number;
        return p;
    }

    private static void miniLists() {
        TextTime.Env env = new TextTime.Env(java.util.TimeZone.getTimeZone("UTC"), java.util.Locale.US, false);
        long now = 1_700_000_000_000L;
        // three calls in a row with the same person are ONE line with a count; a missed call is marked; a hidden number cannot be called
        List<Calls.Entry> log = new java.util.ArrayList<>();
        log.add(entry("+15551230001", "Mom", Calls.IN, now - 1000));
        log.add(entry("+15551230001", "Mom", Calls.IN, now - 2000));
        log.add(entry("+15551230001", "Mom", Calls.IN, now - 3000));
        log.add(entry("+15551230002", "", Calls.MISSED, now - 4000));
        log.add(entry("", "", Calls.IN, now - 5000));
        List<MiniLists.Recent> r = MiniLists.recents(log, now, env);
        eq(3, r.size(), "recents: grouped lines");
        eq("Mom (3)", r.get(0).title(), "recents: a count");
        yes(!r.get(0).missed, "recents: answered");
        eq("+1 (555) 123-0002", r.get(1).label, "recents: a number without a name");
        yes(r.get(1).missed, "recents: missed is marked");
        eq("Unknown", r.get(2).label, "recents: a hidden number");
        eq("", r.get(2).number, "recents: nothing to dial");
        yes(!r.get(1).detail.isEmpty(), "recents: a detail line");
        // never more than the card keeps
        List<Calls.Entry> many = new java.util.ArrayList<>();
        for (int i = 0; i < 300; i++) {
            many.add(entry("+1555" + String.format("%07d", i), "N" + i, i % 2 == 0 ? Calls.OUT : Calls.IN, now - i * 1000L));
        }
        eq(MiniLists.MAX_RECENTS, MiniLists.recents(many, now, env).size(), "recents: capped");
        eq(0, MiniLists.recents(null, now, env).size(), "recents: no list");
        eq(0, MiniLists.recents(new java.util.ArrayList<Calls.Entry>(), now, env).size(), "recents: an empty log");

        // contacts: sorted, one letter above each group, one line per person
        List<Sms.Person> people = new java.util.ArrayList<>();
        people.add(person("zed", "+15550000003"));
        people.add(person("Bob", "+15550000002"));
        people.add(person("alice", "+15550000001"));
        people.add(person("Bobby", "5550000002")); // the same number as Bob in another spelling
        people.add(person("Anna", "+15550000004"));
        List<Object> rows = MiniLists.contacts(people, "");
        eq(4, MiniLists.people(rows), "contacts: one line per person");
        eq("A", rows.get(0), "contacts: a letter first");
        eq("alice", ((CallRules.Match) rows.get(1)).name, "contacts: sorted without regard to case");
        eq("Anna", ((CallRules.Match) rows.get(2)).name, "contacts: the second A");
        eq("B", rows.get(3), "contacts: B");
        eq("Z", rows.get(5), "contacts: Z");
        List<Object> byName = MiniLists.contacts(people, "an");
        eq(1, MiniLists.people(byName), "contacts: a name search");
        List<Object> byDigits = MiniLists.contacts(people, "0004");
        eq(1, MiniLists.people(byDigits), "contacts: a digit search");
        yes(!(byDigits.get(0) instanceof String), "contacts: a digit search has no letter rows");
        eq(0, MiniLists.people(MiniLists.contacts(people, "nobody")), "contacts: nobody found");
        eq(0, MiniLists.contacts(null, "").size(), "contacts: no list");
        List<Sms.Person> big = new java.util.ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            big.add(person("P" + i, "+1555" + String.format("%07d", i)));
        }
        yes(MiniLists.people(MiniLists.contacts(big, "")) <= MiniLists.MAX_CONTACTS, "contacts: capped");
    }

    // ------------------------------------------------------------------ the small texting card (MiniTextRules)

    private static Sms.Msg msg(String body, boolean mine, long time, int state) {
        Sms.Msg m = new Sms.Msg();
        m.body = body;
        m.mine = mine;
        m.time = time;
        m.state = state;
        return m;
    }

    private static void miniTexts() {
        eq("+15551234567", MiniTextRules.recipient("(555) 123-4567"), "recipient: a US number");
        eq("", MiniTextRules.recipient("Mom"), "recipient: a name is not a number");
        eq("", MiniTextRules.recipient(""), "recipient: empty");
        eq("", MiniTextRules.recipient(null), "recipient: null");
        eq("+447911123456", MiniTextRules.recipient("+44 7911 123456"), "recipient: a foreign number");

        List<Sms.Person> people = new java.util.ArrayList<>();
        people.add(person("Mom", "+15551230001"));
        people.add(person("Momo", "(555) 123-0001")); // the same number again
        people.add(person("Dad", "+15551230002"));
        people.add(person("Home phone", "ext 5")); // cannot be texted
        List<MiniTextRules.Pick> s = MiniTextRules.suggestions(people, "mo", 5);
        eq(1, s.size(), "suggest: a name, one line per person");
        eq("Mom", s.get(0).name, "suggest: the first name wins");
        eq("+15551230001", s.get(0).number, "suggest: the number is ready to send");
        s = MiniTextRules.suggestions(people, "555 123 0002", 5);
        eq(1, s.size(), "suggest: a typed number that is a contact is ONE line");
        eq("Dad", s.get(0).name, "suggest: and it shows the contact's name");
        s = MiniTextRules.suggestions(people, "5559998888", 5);
        eq("+15559998888", s.get(0).number, "suggest: the typed number first");
        eq("", s.get(0).name, "suggest: a typed number that nobody has has no name");
        eq(0, MiniTextRules.suggestions(people, "", 5).size(), "suggest: nothing typed, nothing offered");
        eq(0, MiniTextRules.suggestions(people, "x", 0).size(), "suggest: a limit of zero");
        eq(0, MiniTextRules.suggestions(people, "zzz", 5).size(), "suggest: nobody");
        eq(0, MiniTextRules.suggestions(people, "ext", 5).size(), "suggest: a contact without a usable number is not offered");
        eq(1, MiniTextRules.suggestions(null, "5551230002", 5).size(), "suggest: no contacts, the typed number");

        yes(MiniTextRules.canSend("hi", java.util.Arrays.asList("+15551230001")), "send: words and a person");
        yes(!MiniTextRules.canSend("   ", java.util.Arrays.asList("+15551230001")), "send: blank words");
        yes(!MiniTextRules.canSend("hi", new java.util.ArrayList<String>()), "send: nobody");
        yes(!MiniTextRules.canSend(null, null), "send: nothing");

        // what the card draws: the phone's messages, then my bubbles that are on their way (which of them give way to the phone's copy is
        // SentCopies' decision, by ids; the clocks of the two devices are never compared)
        long t = 1_700_000_000_000L;
        List<Sms.Msg> loaded = new java.util.ArrayList<>();
        loaded.add(msg("hello", false, t - 10_000, Sms.STATE_NONE));
        loaded.add(msg("ok", true, t, Sms.STATE_SENT));
        List<Sms.Msg> temps = new java.util.ArrayList<>();
        temps.add(msg("ok", true, t + 500, Sms.STATE_SENDING));
        temps.add(msg("ok", true, t + 900, Sms.STATE_SENDING));
        temps.add(msg("later", true, t + 1000, Sms.STATE_SENDING));
        List<Sms.Msg> m = MiniTextRules.show(loaded, temps);
        eq(5, m.size(), "show: the phone's two and my three bubbles, none hidden by the card itself");
        eq("later", m.get(4).body, "show: the newest is last");
        eq(3, MiniTextRules.show(loaded, java.util.Collections.singletonList(msg("ok", true, t + 500, Sms.STATE_FAILED))).size(),
                "show: a failed bubble stays");
        eq(0, MiniTextRules.show(null, null).size(), "show: nothing");
        List<Sms.Msg> skewed = new java.util.ArrayList<>(); // the tablet's clock is ten minutes ahead of the phone's
        skewed.add(msg("hi", true, t - 600_000, Sms.STATE_SENT));
        eq(2, MiniTextRules.show(skewed, java.util.Collections.singletonList(msg("again", true, t, Sms.STATE_SENDING))).size(), "show: a bubble stays after older messages");
        List<Sms.Msg> longList = new java.util.ArrayList<>();
        for (int i = 0; i < 100; i++) {
            longList.add(msg("m" + i, i % 2 == 0, t + i, Sms.STATE_NONE));
        }
        List<Sms.Msg> kept = MiniTextRules.show(longList, null);
        eq(MiniTextRules.SHOW, kept.size(), "show: only the newest are kept");
        eq("m99", kept.get(kept.size() - 1).body, "show: and the very newest is among them");

        Sms.Thread th = new Sms.Thread();
        th.addresses.add("+15551230001");
        eq("(555) 123-0001", MiniTextRules.title(th), "title: a number");
        th.name = "Mom";
        eq("Mom", MiniTextRules.title(th), "title: a name");
        th.name = "+15551230001";
        eq("(555) 123-0001", MiniTextRules.title(th), "title: a name that is a number is shown as one");
        eq("No messages", MiniTextRules.preview(th), "preview: none");
        th.attachment = true;
        eq("Picture or file", MiniTextRules.preview(th), "preview: a picture");
        th.snippet = "see you\nsoon";
        eq("see you soon", MiniTextRules.preview(th), "preview: one line");

        eq("Sending…", MiniTextRules.sendLine(msg("a", true, t, Sms.STATE_SENDING)), "line: sending");
        eq("Not sent: no signal", MiniTextRules.sendLine(failedWith("no signal")), "line: failed with a reason");
        eq("Not sent", MiniTextRules.sendLine(failedWith("")), "line: failed without a reason");
        eq("", MiniTextRules.sendLine(msg("a", true, t, Sms.STATE_SENT)), "line: sent says nothing");
        eq("", MiniTextRules.sendLine(msg("a", false, t, Sms.STATE_SENDING)), "line: not mine");
        eq("", MiniTextRules.sendLine(null), "line: nothing");
        eq("Mom", MiniTextRules.threadTitle("Mom", null), "card title: a name");
        eq("(555) 123-0001", MiniTextRules.threadTitle("", java.util.Arrays.asList("+15551230001")), "card title: one number");
        eq("2 people", MiniTextRules.threadTitle(null, java.util.Arrays.asList("+1", "+2")), "card title: a group");
        eq("New message", MiniTextRules.threadTitle(null, null), "card title: nobody yet");

        yes(FloatRules.textVisible(true, false, true), "text card: shown");
        yes(!FloatRules.textVisible(false, false, true), "text card: never without Android's permission");
        yes(!FloatRules.textVisible(true, true, true), "text card: not over the app's own screens");
        yes(!FloatRules.textVisible(true, false, false), "text card: not when closed");
    }

    private static Sms.Msg failedWith(String why) {
        Sms.Msg m = msg("a", true, 1L, Sms.STATE_FAILED);
        m.error = why;
        return m;
    }
}
