package com.tj.linkmeter;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * "LinkMeter's power use": where this device's processor time went, in words. No Android imports ({@link PowerNow} reads the facts), so it
 * is tested offline ({@code tools/test/PowerReportTest.java}). The only thing that runs all the time is {@link #request}: two clock reads and one
 * map update for every request answered.
 */
final class PowerReport {
    private PowerReport() {}

    static final int MAX_KEYS = 60;
    static final int MAX_KEY_LENGTH = 40;
    static final String OTHER = "(other)";

    /** A name and the processor time it used. */
    static final class Use {
        final String name;
        long ms;

        Use(String name, long ms) {
            this.name = name;
            this.ms = ms;
        }
    }

    /** One request path: how often it was answered and the processor time of answering it. */
    static final class Route {
        final String path;
        long count;
        long cpuMs;

        Route(String path) {
            this.path = path;
        }
    }

    private static final Map<String, Route> ROUTES = new LinkedHashMap<>();

    static synchronized void request(String path, long cpuMs) {
        String key = path == null ? "" : path.length() > MAX_KEY_LENGTH ? path.substring(0, MAX_KEY_LENGTH) : path;
        Route r = ROUTES.get(key);
        if (r == null) {
            if (ROUTES.size() >= MAX_KEYS) {
                key = OTHER;
                r = ROUTES.get(key);
            }
            if (r == null) {
                r = new Route(key);
                ROUTES.put(key, r);
            }
        }
        r.count++;
        r.cpuMs += Math.max(0, cpuMs);
    }

    /** A copy of the counts. */
    static synchronized List<Route> routes() {
        List<Route> out = new ArrayList<>();
        for (Route r : ROUTES.values()) {
            Route c = new Route(r.path);
            c.count = r.count;
            c.cpuMs = r.cpuMs;
            out.add(c);
        }
        return out;
    }

    /** One line of /proc/self/task/N/stat: the thread's name and its processor time, or null when the line is not one. */
    static Use parseStat(String line, long ticksPerSecond) {
        if (line == null || ticksPerSecond <= 0) {
            return null;
        }
        int open = line.indexOf('(');
        int close = line.lastIndexOf(')'); // the name may hold spaces and ")" itself
        if (open < 0 || close < open) {
            return null;
        }
        String[] f = line.substring(close + 1).trim().split(" +");
        if (f.length < 13) {
            return null;
        }
        try {
            long ticks = Long.parseLong(f[11]) + Long.parseLong(f[12]); // user and system time
            return new Use(line.substring(open + 1, close), ticks * 1000 / ticksPerSecond);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The threads under /proc/self/task, equal names added up, busiest first. A folder that cannot be read gives an empty list. */
    static List<Use> threads(File dir, long ticksPerSecond) {
        Map<String, Use> by = new LinkedHashMap<>();
        File[] tasks = dir.listFiles();
        if (tasks != null) {
            for (File t : tasks) {
                try (BufferedReader in = new BufferedReader(new FileReader(new File(t, "stat")))) {
                    Use u = parseStat(in.readLine(), ticksPerSecond);
                    if (u == null) {
                        continue;
                    }
                    Use had = by.get(u.name);
                    if (had == null) {
                        by.put(u.name, u);
                    } else {
                        had.ms += u.ms;
                    }
                } catch (IOException e) {
                    // a thread that ended while being listed, or one this phone will not let us read
                }
            }
        }
        List<Use> out = new ArrayList<>(by.values());
        Collections.sort(out, Comparator.comparingLong((Use u) -> u.ms).reversed());
        return out;
    }

    /** "45 s", "3 min 05 s", "2 h 07 min". */
    static String span(long ms) {
        long s = Math.max(0, ms) / 1000;
        if (s < 60) {
            return s + " s";
        }
        if (s < 3600) {
            return String.format(Locale.US, "%d min %02d s", s / 60, s % 60);
        }
        return String.format(Locale.US, "%d h %02d min", s / 3600, s % 3600 / 60);
    }

    /** "1.2 GB", "34 MB", "12 KB". */
    static String size(long bytes) {
        if (bytes >= 1L << 30) {
            return String.format(Locale.US, "%.1f GB", bytes / (double) (1L << 30));
        }
        if (bytes >= 1L << 20) {
            return (bytes >> 20) + " MB";
        }
        return (bytes >> 10) + " KB";
    }

    /** How often Fast Wi-Fi's relay woke, and how often for nothing: a relay that spins shows here (round 65). t: {all, idle, set aside}. */
    static String relayTurns(long[] t) {
        return String.format(Locale.US, "The relay woke %,d times, %,d of them for nothing, and set aside %,d unused connection ends.",
                t[0], t[1], t[2]);
    }

    private static String percent(long cpuMs, long ofMs) {
        return String.format(Locale.US, "%.1f", ofMs <= 0 ? 0 : 100.0 * cpuMs / ofMs);
    }

    /** What the report is written from. {@code lastUpMs} 0: no earlier report. */
    static final class In {
        long upMs;
        long cpuMs;
        long lastUpMs;
        long lastCpuMs;
        List<Use> threads = new ArrayList<>();
        List<Route> routes = new ArrayList<>();
        String fast = "";
        String log = "";
        String held = "";
    }

    static String text(In in) {
        StringBuilder sb = new StringBuilder();
        sb.append("Running for ").append(span(in.upMs)).append(" (since LinkMeter last started).\n");
        sb.append("Processor time used: ").append(span(in.cpuMs)).append(", ").append(percent(in.cpuMs, in.upMs))
                .append(" % of one processor core on average.\n");
        long since = in.upMs - in.lastUpMs;
        if (in.lastUpMs > 0 && since >= 1000) {
            long cpu = in.cpuMs - in.lastCpuMs;
            sb.append("Since the last report, ").append(span(since)).append(" ago: ").append(span(cpu)).append(", ")
                    .append(percent(cpu, since)).append(" %.\n");
        }

        sb.append("\nBusiest parts, processor time since start:\n");
        if (in.threads.isEmpty()) {
            sb.append("  (this phone does not let the app read its own parts)\n");
        } else {
            long shown = 0;
            for (int i = 0; i < in.threads.size() && i < 8; i++) {
                Use u = in.threads.get(i);
                shown += u.ms;
                sb.append("  ").append(u.name).append("  ").append(span(u.ms)).append('\n');
            }
            sb.append("  everything else, including parts that have ended  ").append(span(in.cpuMs - shown)).append('\n');
        }

        sb.append("\nRequests from the tablet since start (number, processor time answering):\n");
        if (in.routes.isEmpty()) {
            sb.append("  none yet\n");
        } else {
            List<Route> by = new ArrayList<>(in.routes);
            Collections.sort(by, (a, b) -> a.cpuMs != b.cpuMs ? Long.compare(b.cpuMs, a.cpuMs) : Long.compare(b.count, a.count));
            for (int i = 0; i < by.size() && i < 10; i++) {
                Route r = by.get(i);
                sb.append("  ").append(r.path).append("  ").append(r.count).append("  ").append(span(r.cpuMs)).append('\n');
            }
        }

        sb.append('\n').append(in.fast).append('\n').append(in.log).append('\n');
        sb.append("Held for the tablet now: ").append(in.held.isEmpty() ? "nothing" : in.held).append(".\n");
        sb.append("\nNot counted here: the picture for Screen and Run app is made by helper programs that Shizuku runs as Android's"
                + " \"shell\" user, so their processor time is not LinkMeter's.");
        return sb.toString();
    }
}
