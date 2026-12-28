package com.tj.linkmeter;

import android.content.Context;
import android.os.SystemClock;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.json.JSONObject;

/** Every request the service answers, on either device, comes through here. */
final class Api {
    /** For the phone screen: what has reached this device, so a pairing problem can be seen. */
    static volatile int hits;
    static volatile long lastAt;
    static volatile String lastNote = "";

    private Api() {}

    private static void note(Http.Req r, String result) {
        hits++;
        lastAt = System.currentTimeMillis();
        lastNote = (r.peer != null ? r.peer.getHostAddress() : Http.VIA_BT.equals(r.via) ? "Bluetooth" : "?") + " " + r.path + ": " + result;
    }

    static boolean authorized(Context c, String token) {
        if (token.length() != 32) {
            return false;
        }
        byte[] t = token.getBytes(StandardCharsets.UTF_8);
        if (Cfg.PHONE.equals(Cfg.mode(c))) {
            boolean ok = false;
            for (String s : Cfg.trusted(c)) {
                ok |= MessageDigest.isEqual(t, s.getBytes(StandardCharsets.UTF_8));
            }
            return ok;
        }
        return MessageDigest.isEqual(t, Cfg.token(c).getBytes(StandardCharsets.UTF_8));
    }

    static void handle(Context c, Http.Req r, OutputStream out) throws IOException {
        long cpu = SystemClock.currentThreadTimeMillis();
        try {
            dispatch(c, r, out);
        } finally {
            PowerReport.request(r.path, SystemClock.currentThreadTimeMillis() - cpu); // "LinkMeter's power use"
        }
    }

    private static void dispatch(Context c, Http.Req r, OutputStream out) throws IOException {
        boolean phone = Cfg.PHONE.equals(Cfg.mode(c));
        if ("/pair".equals(r.path)) {
            pair(c, r, out, phone);
            return;
        }
        if (!authorized(c, r.token)) {
            note(r, "refused, this tablet is not paired");
            Http.err(out, 401, "not paired");
            return;
        }
        note(r, "ok");
        if (phone && r.peer != null) {
            Cfg.setTablet(c, r.peer.getHostAddress(), r.token);
            Eco.touch(c, r.peer.isSiteLocalAddress());
        }
        if (phone) {
            Presence.touch(); // the tablet is there: StreamGuard keeps its streams, AppDark keeps the panel off (AppDark.PANEL_GRACE_MS)
        }
        switch (r.path) {
            case "/s":
                if (phone) {
                    Http.json(out, 200, Status.json(c));
                } else {
                    Http.err(out, 404, "not a phone");
                }
                break;
            case "/sig":
                if (phone) {
                    Http.json(out, 200, Status.sigJson(c)); // the placement helper's readings
                } else {
                    Http.err(out, 404, "not a phone");
                }
                break;
            case "/boot":
                if (phone) {
                    Http.json(out, 200, Boot.statusJson(c)); // "start the phone after a restart": Shizuku, Wi-Fi, wireless debugging, hotspot
                } else {
                    Http.err(out, 404, "not a phone");
                }
                break;
            case "/act":
                if (phone) {
                    act(c, r, out);
                } else {
                    Http.err(out, 404, "not a phone");
                }
                break;
            case "/probe":
                if (phone) {
                    probe(c, out);
                } else {
                    Http.err(out, 404, "not a phone");
                }
                break;
            case "/screen/state":
            case "/screen/frame":
            case "/screen/apps":
            case "/screen/appclose":
            case "/screen/appicon":
            case "/screen/launch":
            case "/screen/top":
            case "/screen/appdark":
            case "/screen/audio":
            case "/screen/vstat":
            case "/screen/video":
            case "/screen/ctl":
            case "/screen/clip":
            case "/screen/shot":
            case "/screen/profile":
            case "/screen/tap":
            case "/screen/swipe":
            case "/screen/key":
            case "/screen/on":
            case "/screen/off":
            case "/screen/text":
            case "/screen/pin":
            case "/screen/pinsave":
            case "/screen/location":
            case "/screen/pinstate":
                if (phone) {
                    Screen.serve(c, r, out);
                } else {
                    Http.err(out, 404, "not a phone");
                }
                break;
            case "/apk":
                if (phone) {
                    try {
                        Updater.receive(c, r, out);
                    } catch (IOException e) {
                        Http.err(out, 500, String.valueOf(e.getMessage()));
                    }
                } else {
                    Http.err(out, 404, "not a phone");
                }
                break;
            case "/cells":
                if (phone) {
                    cells(out);
                } else {
                    Http.err(out, 404, "not a phone");
                }
                break;
            case "/speed/start":
            case "/speed/stop":
            case "/speed/status":
                if (phone) {
                    speed(c, r, out);
                } else {
                    Http.err(out, 404, "not a phone");
                }
                break;
            default:
                if (r.path.startsWith("/fs/")) {
                    Files.serve(c, r, out); // every file request (the list is in FsApi)
                } else if (r.path.startsWith("/call/")) {
                    if (phone) {
                        CallService.serve(c, r, out); // calls: private, off unless the user switched it on (see CallApi)
                    } else {
                        Http.err(out, 404, "not a phone");
                    }
                } else if (r.path.startsWith("/sms/")) {
                    if (phone) {
                        SmsService.serve(c, r, out); // texts: private, off unless the user switched it on (see SmsApi)
                    } else {
                        Http.err(out, 404, "not a phone");
                    }
                } else if (r.path.startsWith("/activity/")) {
                    ActivityService.serve(c, r, out); // activity log: symmetric, both devices (see ActivityApi)
                } else {
                    Http.err(out, 404, "unknown request");
                }
                break;
        }
    }

    private static void act(Context c, Http.Req r, OutputStream out) throws IOException {
        String name = r.q("name");
        if (!"POST".equals(r.method) || name.isEmpty()) {
            Http.err(out, 400, "bad request");
            return;
        }
        boolean bluetooth = Http.VIA_BT.equals(r.via);
        if (RemoteRoutes.cutsLink(name, bluetooth, Radios.hotspot(c), Radios.airplane(c))) {
            // the answer could not be delivered afterwards: answer first, act a moment later
            if (!Priv.ready()) {
                Http.err(out, 409, Priv.stateText(Priv.state()));
                return;
            }
            Actions.prepareDelayed(name);
            Http.json(out, 200, "{\"ok\":true,\"later\":true,\"out\":\"Sent. The phone will do it in a moment.\"}");
            Actions.later(c, name, bluetooth);
            return;
        }
        try {
            String res = Actions.run(c, name, r.q("arg"), bluetooth);
            Http.json(out, 200, "{\"ok\":true,\"out\":" + JSONObject.quote(res) + "}");
        } catch (IOException e) {
            Http.err(out, 409, String.valueOf(e.getMessage()));
        }
    }

    private static void cells(OutputStream out) throws IOException {
        try {
            Http.json(out, 200, Cells.survey());
        } catch (IOException e) {
            Http.err(out, 409, String.valueOf(e.getMessage()));
        }
    }

    private static void speed(Context c, Http.Req r, OutputStream out) throws IOException {
        switch (r.path) {
            case "/speed/start":
                SpeedTest.start(c, "up".equals(r.q("only")));
                Http.json(out, 200, "{\"ok\":true}");
                break;
            case "/speed/stop":
                SpeedTest.stop();
                Http.json(out, 200, "{\"ok\":true}");
                break;
            default:
                Http.json(out, 200, SpeedTest.json((int) r.qLong("from", 0)));
                break;
        }
    }

    private static void probe(Context c, OutputStream out) throws IOException {
        try {
            Http.text(out, 200, Actions.probe(c));
        } catch (IOException e) {
            Http.err(out, 409, String.valueOf(e.getMessage()));
        }
    }

    /** The phone trusts a tablet only while its Pair button's two-minute window is open. */
    private static void pair(Context c, Http.Req r, OutputStream out, boolean phone)
            throws IOException {
        if (!phone) {
            Http.err(out, 404, "not a phone");
            return;
        }
        boolean open;
        synchronized (PAIR) {
            // looked at and closed in one step: two requests at the same moment (one press of Pair) cannot both be let in
            open = SystemClock.elapsedRealtime() < SenderService.pairUntil && r.token.length() == 32;
            if (open) {
                SenderService.pairUntil = 0;
            }
        }
        if (!open) {
            note(r, "pair refused, the Pair window is closed");
            Http.err(out, 403, "pairing is closed");
            return;
        }
        note(r, "pair accepted");
        Cfg.addTrusted(c, r.token);
        if (r.peer != null) {
            Cfg.setTablet(c, r.peer.getHostAddress(), r.token);
        }
        Http.json(out, 200, "{\"ok\":1}");
    }

    private static final Object PAIR = new Object();
}
