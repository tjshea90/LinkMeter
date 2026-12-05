package com.tj.linkmeter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * No Android in here (tested in tools/test/ActivityEntryTest.java). One line of the Activity Log: when, which app, which domain,
 * which port (always 80 or 443 for now: docs/plan/progress/network-activity-log.md). Encoded as one UTF-8 text line (tab-
 * separated) before it is sealed by {@link ActivityLog}; {@link #encode} never produces a line that could be misread as more
 * than one entry (a stray tab or newline inside {@code app} is replaced, never left to break the format), and {@link #decode}
 * never throws on anything that was not made by {@link #encode} without saying so in its own IOException.
 */
final class ActivityEntry {
    final long whenMs;
    final int port;
    final String app;
    final String host;

    ActivityEntry(long whenMs, int port, String app, String host) {
        this.whenMs = whenMs;
        this.port = port;
        this.app = app == null ? "" : app;
        this.host = host == null ? "" : host;
    }

    byte[] encode() {
        String line = whenMs + "\t" + port + "\t" + clean(app) + "\t" + clean(host);
        return line.getBytes(StandardCharsets.UTF_8);
    }

    private static String clean(String s) {
        return s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    static ActivityEntry decode(byte[] line) throws IOException {
        String s = new String(line, StandardCharsets.UTF_8);
        String[] parts = s.split("\t", 4);
        if (parts.length != 4) {
            throw new IOException("not an Activity Log entry: wrong number of fields");
        }
        try {
            long whenMs = Long.parseLong(parts[0]);
            int port = Integer.parseInt(parts[1]);
            return new ActivityEntry(whenMs, port, parts[2], parts[3]);
        } catch (NumberFormatException e) {
            throw new IOException("not an Activity Log entry: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof ActivityEntry)) {
            return false;
        }
        ActivityEntry e = (ActivityEntry) o;
        return whenMs == e.whenMs && port == e.port && app.equals(e.app) && host.equals(e.host);
    }

    @Override
    public int hashCode() {
        return (int) (whenMs * 31 + port * 31 + app.hashCode() * 31 + host.hashCode());
    }

    @Override
    public String toString() {
        return whenMs + " " + app + " -> " + host + ":" + port;
    }
}
