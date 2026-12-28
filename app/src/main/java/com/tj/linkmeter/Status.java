package com.tj.linkmeter;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.os.SystemClock;
import android.telephony.CellSignalStrength;
import android.telephony.CellSignalStrengthLte;
import android.telephony.CellSignalStrengthNr;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;
import java.io.IOException;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Phone side: reads battery and cell signal, only when the tablet asks.
 * Nothing here runs on a timer, so between requests the phone does no work.
 */
final class Status {
    private Status() {}

    static String json(Context c) {
        JSONObject o = new JSONObject();
        try {
            // Sticky broadcast: a plain read, no receiver is registered.
            Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            boolean charging = false;
            if (b != null) {
                int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int temp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
                charging = isCharging(b);
                o.put("bat", (level >= 0 && scale > 0) ? Math.round(level * 100f / scale) : -1);
                o.put("chg", charging);
                if (temp != Integer.MIN_VALUE) {
                    o.put("tmp", temp / 10.0);
                }
            }
            // the battery's present current in milliamps (negative while discharging): the first field evidence of what the saver
            // and Standby save. Left out when the phone does not say.
            Integer cur = SaverPlan.milliamps(rawCurrent(c), charging);
            if (cur != null) {
                o.put("cur", cur.intValue());
            }
            String crash = CrashNote.text(c);
            if (!crash.isEmpty()) {
                o.put("crash", crash);
            }
            int outside = SenderService.OUTSIDE_REFUSED.get();
            if (outside > 0) {
                o.put("outside", outside); // callers from outside every local network that the server closed (PeerRules)
            }
            o.put("holds", holds(c)); // always present (also when empty), so the tablet can tell "nothing held" from an older phone app
            String hlog = HotspotJournal.text(c, 6);
            if (!hlog.isEmpty()) {
                o.put("hlog", hlog);
            }
            String upd = Updater.lastResult(c);
            if (!upd.isEmpty()) {
                o.put("upd", upd.length() > 200 ? upd.substring(0, 200) : upd);
            }
            o.put("vc", Updater.versionCode(c));
            o.put("vn", Updater.versionName(c));
            o.put("priv", Priv.state());
            o.put("eco", Eco.isOn(c));
            o.put("ecoAuto", Cfg.ecoAuto(c));
            // Android's OWN Battery saver, which LinkMeter's saver is not: what Android says ("psm"; left out when this phone does
            // not say), whether the saver is asked to switch it on ("ecoSys"), and whether LinkMeter did switch it on ("esys")
            Boolean psm = Radios.powerSave(c);
            if (psm != null) {
                o.put("psm", psm.booleanValue());
            }
            o.put("ecoSys", Cfg.ecoSystem(c));
            o.put("esys", Eco.systemOn(c));
            // the switches the tablet can move (docs/REMOTE_LINK.md), read the cheap way
            Boolean hotspot = Radios.hotspot(c);
            if (hotspot != null) {
                o.put("hs", hotspot.booleanValue()); // left out when the phone cannot tell: "not known" must not read as "off"
            }
            // round 48: Android's own Battery saver is switched off while the hotspot is on; the rule's word for the screens ("" = not at work)
            HotspotSaverOff.poll(c, hotspot, psm);
            o.put("psmHs", HotspotSaverOff.word(hotspot));
            o.put("wifi", Radios.wifiOn(c));
            o.put("scr", Radios.screenOn(c));
            boolean air = Radios.airplane(c);
            o.put("air", air);
            // round 54: whether that airplane mode is LinkMeter's own (deep sleep, or the timed airplane mode from the tablet); seen off = forgotten
            if (!air) {
                Saved.setAirplaneByUs(c, false);
            }
            o.put("airlm", air && (Saved.airplaneByUs(c) || Saved.airplaneUntil(c) > 0));
            Boolean location = Radios.location(c);
            if (location != null) {
                o.put("loc", location.booleanValue()); // left out when the phone cannot tell
            }
            o.put("deep", 1); // this phone app knows "Hotspot off" in its deep form (hotspot, location, airplane mode, screen)
            String deepResult = DeepSleep.last;
            if (!deepResult.isEmpty()) {
                o.put("dres", deepResult.length() > 240 ? deepResult.substring(0, 240) : deepResult); // what the last deep sleep did
            }
            o.put("fast", FastRelay.status(c)); // Fast Wi-Fi's relay: a tablet sees from this that the phone can relay (docs/FAST_WIFI.md)
            JSONObject warp = Warp.status(c); // the 1.1.1.1 app's VPN; left out when that app is not on the phone (docs/WARP.md)
            if (warp != null) {
                o.put("warp", warp);
            }
            BtServer.poke(); // a Bluetooth door that failed to open is tried again while the tablet is here to see the result
            o.put("bt", BtServer.state());
            String mac = Cfg.btMac(c);
            if (!mac.isEmpty()) {
                o.put("btmac", mac);
            }
            String btName = BtServer.name(c);
            if (!btName.isEmpty()) {
                o.put("btname", btName);
            }
            cell(c, o, air);
        } catch (JSONException ignored) {
            // Nothing to do: the tablet just gets whatever was filled in so far.
        }
        return o.toString();
    }

    private static boolean isCharging(Intent battery) {
        int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        return status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
    }

    /** The number BatteryManager gives for the present current (the maker decides its unit and sign), or Long.MIN_VALUE when it says nothing. */
    private static long rawCurrent(Context c) {
        try {
            BatteryManager bm = (BatteryManager) c.getSystemService(Context.BATTERY_SERVICE);
            return bm == null ? Long.MIN_VALUE : bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        } catch (RuntimeException e) {
            return Long.MIN_VALUE;
        }
    }

    /** For Probe: the raw number, how it is read, and whether the phone is charging, so the first reading shows this maker's unit. */
    static String currentText(Context c) {
        long raw = rawCurrent(c);
        Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        boolean charging = b != null && isCharging(b);
        Integer ma = SaverPlan.milliamps(raw, charging);
        return "raw " + (raw == Long.MIN_VALUE ? "not supported" : String.valueOf(raw)) + ", charging " + charging + ", read as "
                + (ma == null ? "not reported" : ma + " mA (the number looks like " + (Math.abs(raw) > 20000 ? "microamps" : "milliamps") + ")");
    }

    /**
     * The 4G and 5G signal readings for the tablet's placement helper (SignalHunt reads them): power, quality and signal-to-noise
     * of the 4G cell that carries the upload, and of the 5G cell. Whole numbers as Android reports them; a value the phone does not
     * know is Integer.MAX_VALUE, which SignalHunt turns into "not reported". No Shizuku needed.
     */
    static String sigJson(Context c) {
        JSONObject o = new JSONObject();
        try {
            o.put("t", SystemClock.elapsedRealtime());
            if (c.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                TelephonyManager tm = c.getSystemService(TelephonyManager.class);
                SignalStrength ss = tm == null ? null : tm.getSignalStrength();
                if (ss != null) {
                    for (CellSignalStrength s : ss.getCellSignalStrengths()) {
                        if (s instanceof CellSignalStrengthLte) {
                            CellSignalStrengthLte l = (CellSignalStrengthLte) s;
                            o.put("lteRsrp", l.getRsrp());
                            o.put("lteRsrq", l.getRsrq());
                            o.put("lteSinr", l.getRssnr());
                            o.put("lteCqi", l.getCqi());
                        } else if (s instanceof CellSignalStrengthNr) {
                            CellSignalStrengthNr n = (CellSignalStrengthNr) s;
                            o.put("nrRsrp", n.getSsRsrp());
                            o.put("nrRsrq", n.getSsRsrq());
                            o.put("nrSinr", n.getSsSinr());
                        }
                    }
                }
                if (tm != null) {
                    o.put("net", netName(tm.getDataNetworkType()));
                }
            } else {
                o.put("err", "the phone app has no phone permission");
            }
        } catch (JSONException | RuntimeException e) {
            // the tablet gets whatever was filled in so far
        }
        return o.toString();
    }

    private static void cell(Context c, JSONObject o, boolean airplane) throws JSONException {
        o.put("lvl", -1);
        boolean allowed = c.checkSelfPermission(Manifest.permission.READ_PHONE_STATE)
                == PackageManager.PERMISSION_GRANTED;
        boolean answered = false; // Android gave a signal record (with or without a reading in it)
        String net = "?";
        if (allowed) {
            TelephonyManager tm = c.getSystemService(TelephonyManager.class);
            if (tm != null) {
                try {
                    net = netName(tm.getDataNetworkType());
                    SignalStrength ss = tm.getSignalStrength();
                    if (ss != null) {
                        answered = true;
                        CellSignalStrength best = null;
                        List<CellSignalStrength> all = ss.getCellSignalStrengths();
                        for (CellSignalStrength s : all) {
                            int d = s.getDbm();
                            if (d == Integer.MAX_VALUE || d == 0) {
                                continue; // not reported
                            }
                            boolean nr = s instanceof CellSignalStrengthNr;
                            if (best == null || (nr && !(best instanceof CellSignalStrengthNr))) {
                                best = s;
                            }
                        }
                        if (best != null) {
                            o.put("dbm", best.getDbm());
                            o.put("lvl", best.getLevel());
                            if (best instanceof CellSignalStrengthNr && "LTE".equals(net)) {
                                net = "5G (NSA)";
                            }
                        } else {
                            // round 55 (CellRead): no cell with a power reading (airplane mode, no service): Android's own level is the
                            // answer (0 = "None" on the tablet), the same record the system's dump would have been asked for
                            o.put("lvl", CellRead.levelWithoutCell(true, ss.getLevel()));
                        }
                    }
                } catch (SecurityException e) {
                    allowed = false;
                    answered = false; // a question Android refused is no answer, whatever came before it
                }
            }
        }
        o.put("net", net);
        if (!answered) {
            // No permission, or Android gave no answer at all: the system's own dump through Shizuku may know more. Never in airplane
            // mode (round 55, CellRead.askDump): the radio is off, and a resting phone must not start a shell at every look of the tablet.
            if (CellRead.askDump(allowed, false, airplane)) {
                fromRegistry(o);
            }
            if (!o.has("dbm") && o.optInt("lvl", -1) < 0 && !allowed) {
                o.put("net", "no phone permission");
            }
        }
    }

    private static volatile String registry = "";
    private static volatile long registryAt;

    /** The phone's own signal and network lines, read at most every 15 seconds. */
    private static void fromRegistry(JSONObject o) throws JSONException {
        if (!Priv.ready()) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - registryAt > 15000L) {
            registryAt = now;
            try {
                registry = Priv.run("dumpsys telephony.registry 2>&1 | grep -E 'mSignalStrength|mServiceState' "
                        + "| cut -c1-1500 | head -4", 10).out;
            } catch (IOException e) {
                registry = "";
            }
        }
        String dump = registry;
        Matcher r = Pattern.compile("(?<![A-Za-z])rsrp=(-?\\d+)").matcher(dump);
        Matcher l = Pattern.compile("(?<![A-Za-z])level=(\\d)").matcher(dump);
        Matcher t = Pattern.compile("getRilDataRadioTechnology=\\d+\\((\\w+)\\)").matcher(dump);
        if (r.find()) {
            long v = Long.parseLong(r.group(1));
            if (v < 0 && v > -200) {
                o.put("dbm", v);
            }
        }
        if (l.find()) {
            o.put("lvl", Integer.parseInt(l.group(1)));
        }
        if (t.find()) {
            o.put("net", t.group(1));
        }
    }

    private static String netName(int type) {
        switch (type) {
            case TelephonyManager.NETWORK_TYPE_NR:
                return "5G";
            case TelephonyManager.NETWORK_TYPE_LTE:
                return "LTE";
            case TelephonyManager.NETWORK_TYPE_HSPAP:
            case TelephonyManager.NETWORK_TYPE_HSPA:
            case TelephonyManager.NETWORK_TYPE_HSDPA:
            case TelephonyManager.NETWORK_TYPE_HSUPA:
            case TelephonyManager.NETWORK_TYPE_UMTS:
                return "3G";
            case TelephonyManager.NETWORK_TYPE_EDGE:
            case TelephonyManager.NETWORK_TYPE_GPRS:
                return "2G";
            case TelephonyManager.NETWORK_TYPE_UNKNOWN:
                return "no data";
            default:
                return "other";
        }
    }

    /** Everything LinkMeter keeps on the phone for the tablet, in words; "" when nothing: then the phone can sleep. */
    static String holds(Context c) {
        StringBuilder sb = new StringBuilder();
        for (String part : new String[] {StreamGuard.holding(), HeldApp.holding(), AppDark.holding(c), AppSession.holding(c), OpenedApps.holding(c)}) {
            if (!part.isEmpty()) {
                sb.append(sb.length() > 0 ? "; " : "").append(part);
            }
        }
        return sb.toString();
    }
}
