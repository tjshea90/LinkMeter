package com.tj.linkmeter;

import java.util.Locale;

/**
 * No Android in here (tested in tools/test/RunStatsTextTest.java). The Run app's numbers (round 47, Tj: "Sometimes the run app feature is
 * really fast and smooth, right now it is laggy"): what the tablet sees of the video and of its Wi-Fi, what the phone says about its side
 * (/screen/vstat), and ONE line that names the likeliest reason when something is off. The words only say what the numbers show.
 */
final class RunStatsText {
    private RunStatsText() {}

    /** The tablet's side, read on the tablet every two seconds. */
    static final class Tablet {
        int fps = -1;
        int kbps = -1;
        /** Pictures fed to the decoder and not shown yet. */
        int behind = -1;
        /** Bytes of video that arrived and were not read yet. */
        int waiting = -1;
        /** Older pictures the decoder had ready that were skipped for a newer one, since the last look. */
        int skipped = -1;
        /** The tablet's Wi-Fi: frequency in MHz, signal in dBm, link speed in Mbit/s (-1 / 0: not known). */
        int freq = -1;
        int rssi = 0;
        int link = -1;
        /** The tablet runs a Wi-Fi network of its own as well (its own hotspot or Wi-Fi Direct group). */
        boolean ownNet;
    }

    /** The phone's side, as /screen/vstat answered (null fields: it did not say). */
    static final class Phone {
        boolean run;
        int kbps = -1;
        int cap = -1;
        boolean smart = true;
        int busy = -1;
        int skips = -1;
        int drop = -1;
        int waitMs = -1;
        boolean saver;
        int heat = -1;
        boolean direct;
    }

    /** "2.4 GHz", "5 GHz", "6 GHz" or "" from a frequency in MHz. */
    static String band(int mhz) {
        if (mhz >= 2400 && mhz < 2500) {
            return "2.4 GHz";
        }
        if (mhz >= 4900 && mhz < 5900) {
            return "5 GHz";
        }
        if (mhz >= 5925 && mhz < 7125) {
            return "6 GHz";
        }
        return "";
    }

    /** A word for the signal: strong, good, weak, very weak ("" when not known). */
    static String signal(int rssi) {
        if (rssi >= 0 || rssi < -110) {
            return "";
        }
        return rssi >= -55 ? "strong" : rssi >= -67 ? "good" : rssi >= -75 ? "weak" : "very weak";
    }

    /** The lines shown on the picture. p may be null (the phone did not answer, or its app is too old to say). */
    static String text(Tablet t, Phone p) {
        StringBuilder sb = new StringBuilder();
        sb.append("Tablet: ").append(t.fps >= 0 ? t.fps + " fps" : "? fps");
        if (t.kbps >= 0) {
            sb.append(", ").append(rate(t.kbps));
        }
        if (t.behind > 0 || t.waiting > 32 * 1024) {
            sb.append(", ").append(t.behind > 0 ? t.behind + " pictures behind" : "").append(t.behind > 0 && t.waiting > 32 * 1024 ? ", " : "")
                    .append(t.waiting > 32 * 1024 ? (t.waiting / 1024) + " KB waiting" : "");
        }
        if (t.skipped > 0) {
            sb.append(", ").append(t.skipped).append(" late pictures skipped");
        }
        sb.append('\n').append("Tablet Wi-Fi: ");
        String b = band(t.freq);
        String s = signal(t.rssi);
        if (b.isEmpty() && s.isEmpty() && t.link <= 0) {
            sb.append("not known");
        } else {
            sb.append(b.isEmpty() ? "" : b);
            if (!s.isEmpty()) {
                sb.append(b.isEmpty() ? "" : ", ").append(s).append(" signal (").append(t.rssi).append(" dBm)");
            }
            if (t.link > 0) {
                sb.append(b.isEmpty() && s.isEmpty() ? "" : ", ").append("link ").append(t.link).append(" Mbit/s");
            }
        }
        if (t.ownNet) {
            sb.append(", its own Wi-Fi network is on too");
        }
        sb.append('\n');
        if (p == null) {
            sb.append("Phone: no numbers (the phone did not answer, or its LinkMeter is older)");
        } else if (!p.run) {
            sb.append("Phone: no Run app video right now");
        } else {
            sb.append("Phone: sends ").append(p.kbps >= 0 ? rate(p.kbps) : "?");
            if (p.cap > 0) {
                sb.append(" of ").append(rate(p.cap)).append(p.smart ? "" : " (Smart bitrate off)");
            }
            if (p.busy >= 0) {
                sb.append(", link busy ").append(p.busy).append('%');
            }
            if (p.waitMs > 0) {
                sb.append(", longest wait ").append(p.waitMs).append(" ms");
            }
            if (p.skips > 0) {
                sb.append(", ").append(p.skips).append(" jumps to a fresh picture");
            }
        }
        String why = why(t, p);
        if (!why.isEmpty()) {
            sb.append('\n').append(why);
        }
        return sb.toString();
    }

    /** The one likeliest reason, in order of how much it hurts; "" when nothing stands out. */
    static String why(Tablet t, Phone p) {
        if (t.ownNet) {
            return "The tablet's own Wi-Fi network shares its radio with the hotspot link. Stopping it should help.";
        }
        if (p != null && p.direct) {
            return "The phone's Fast Wi-Fi network is up: the phone's radio is shared.";
        }
        if (p != null && p.heat >= 3) {
            return "The phone is hot and slows itself down.";
        }
        if (t.rssi < 0 && t.rssi < -75 && t.rssi > -110) {
            return "The Wi-Fi signal is very weak. Bringing the phone and tablet closer should help.";
        }
        if (p != null && p.saver) {
            return "The phone's Android Battery saver is on, which can slow the phone.";
        }
        if (p != null && p.run && p.busy >= 80) {
            return p.smart ? "The link is full, so the phone lowered the picture's rate."
                    : "The link is full. Smart bitrate is off, so the picture's rate stays as chosen.";
        }
        if (t.rssi < 0 && t.rssi < -67 && t.rssi > -110) {
            return "The Wi-Fi signal is weak.";
        }
        if (p != null && p.heat == 2) {
            return "The phone is warm and may slow itself down.";
        }
        if (t.behind >= 4) {
            return "The tablet's decoder is behind.";
        }
        return "";
    }

    /** 850 kbit/s, 3.2 Mbit/s. */
    static String rate(int kbps) {
        return kbps < 1000 ? kbps + " kbit/s" : String.format(Locale.US, "%.1f Mbit/s", kbps / 1000f);
    }
}
