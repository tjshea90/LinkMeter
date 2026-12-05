package com.tj.linkmeter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * No Android in here (tested in tools/test/ActivityEntryTest.java). One line of the Activity Log: when, which app, which domain,
 * which port (always 80 or 443 for now: docs/plan/progress/network-activity-log.md), and optionally the page's own title and
 * full URL ({@link #title}/{@link #path}, "" when not known — true for every row the network-level capture engine makes, since
 * HTTPS hides those from it; filled in only by the browser-reading {@link ActivityTitleAccess}, a later round, see
 * docs/plan/progress/network-activity-log.md "THE GAP"). Encoded as one UTF-8 text line (tab-separated) before it is sealed by
 * {@link ActivityLog}; {@link #encode} never produces a line that could be misread as more than one entry (a stray tab or
 * newline inside any field is replaced, never left to break the format), and {@link #decode} never throws on anything that was
 * not made by {@link #encode} without saying so in its own IOException. Reads a 4-field line (no title/path: written before this
 * round existed) the same as a 6-field one, so an older on-disk log keeps opening.
 */
final class ActivityEntry {
    final long whenMs;
    final int port;
    final String app;
    final String host;
    final String title;
    final String path;

    ActivityEntry(long whenMs, int port, String app, String host) {
        this(whenMs, port, app, host, "", "");
    }

    ActivityEntry(long whenMs, int port, String app, String host, String title, String path) {
        this.whenMs = whenMs;
        this.port = port;
        this.app = app == null ? "" : app;
        this.host = host == null ? "" : host;
        this.title = title == null ? "" : title;
        this.path = path == null ? "" : path;
    }

    byte[] encode() {
        String line = whenMs + "\t" + port + "\t" + clean(app) + "\t" + clean(host) + "\t" + clean(title) + "\t" + clean(path);
        return line.getBytes(StandardCharsets.UTF_8);
    }

    private static String clean(String s) {
        return s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    static ActivityEntry decode(byte[] line) throws IOException {
        String s = new String(line, StandardCharsets.UTF_8);
        String[] parts = s.split("\t", 6);
        if (parts.length != 4 && parts.length != 6) {
            throw new IOException("not an Activity Log entry: wrong number of fields");
        }
        try {
            long whenMs = Long.parseLong(parts[0]);
            int port = Integer.parseInt(parts[1]);
            String title = parts.length == 6 ? parts[4] : "";
            String path = parts.length == 6 ? parts[5] : "";
            return new ActivityEntry(whenMs, port, parts[2], parts[3], title, path);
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
        return whenMs == e.whenMs && port == e.port && app.equals(e.app) && host.equals(e.host)
                && title.equals(e.title) && path.equals(e.path);
    }

    @Override
    public int hashCode() {
        return (int) (whenMs * 31 + port * 31 + app.hashCode() * 31 + host.hashCode() * 31 + title.hashCode() * 31 + path.hashCode());
    }

    @Override
    public String toString() {
        return whenMs + " " + app + " -> " + host + ":" + port + (title.isEmpty() ? "" : " \"" + title + "\"") + (path.isEmpty() ? "" : " " + path);
    }
}
