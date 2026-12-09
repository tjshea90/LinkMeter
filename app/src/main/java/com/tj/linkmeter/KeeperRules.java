package com.tj.linkmeter;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * No Android in here (tested in tools/test/KeeperRulesTest.java). The "keeper": a tiny helper process on the phone that outlives the
 * LinkMeter app and listens on its own port on the hotspot. When the app has died (a crash, a kill, a stop by the system) the tablet
 * can still reach the keeper and ask it to start the app again, with nothing but the hotspot (docs/APP_REFERENCE.md, "The keeper").
 *
 * One request is one line: {@code LMK <token> <command>}. The token is the tablet's pairing token, or the word {@code local} for the
 * app itself (accepted only from the phone's own loopback address). One answer is one line starting with OK or ERR.
 */
final class KeeperRules {
    /** The keeper's port (the app's own port is 8765). */
    static final int PORT = 8766;
    /** Changes when the keeper's protocol or code changes: the app then replaces a keeper that is still running an older one. */
    static final int VERSION = 1;
    /** The tablet asks again by itself no sooner than this after the last try. */
    static final long RETRY_MS = 60_000L;
    /** The tablet restarts the phone's app by itself only if the phone answered this recently (so a phone that was never there is left alone). */
    static final long RECENT_MS = 5 * 60_000L;

    private KeeperRules() {}

    static final class Req {
        final String token;
        final String cmd;

        Req(String token, String cmd) {
            this.token = token;
            this.cmd = cmd;
        }

        boolean local() {
            return "local".equals(token);
        }
    }

    /** A request line, or null when it is not one. */
    static Req parse(String line) {
        if (line == null || line.length() > 120) {
            return null;
        }
        String[] p = line.trim().split(" ");
        if (p.length != 3 || !p[0].equals("LMK")) {
            return null;
        }
        boolean tokenOk = p[1].equals("local") || p[1].matches("[0-9A-Za-z]{32}");
        boolean cmdOk = p[2].matches("[a-z-]{1,16}");
        return tokenOk && cmdOk ? new Req(p[1], p[2]) : null;
    }

    static String line(String token, String cmd) {
        return "LMK " + token + " " + cmd;
    }

    /** Same length and same bytes, whatever the time it takes to find out. */
    static boolean sameToken(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    static boolean paired(String token, Collection<String> tokens) {
        boolean ok = false;
        for (String t : tokens) {
            ok |= sameToken(token, t);
        }
        return ok;
    }

    /** What a keeper started for these tokens (and this version) calls itself: the app compares, and replaces a keeper that differs. */
    static String signature(Collection<String> tokens) {
        List<String> s = new ArrayList<>(tokens);
        Collections.sort(s);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(("v" + VERSION + ":" + String.join(",", s)).getBytes(StandardCharsets.UTF_8));
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                sb.append(String.format("%02x", d[i] & 0xff));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Should the tablet ask the keeper to restart the app now, by itself? */
    static boolean autoRestart(boolean enabled, boolean refused, long now, long lastSeenAt, long lastTryAt) {
        if (!enabled || !refused) {
            return false;
        }
        boolean seenRecently = lastSeenAt > 0 && now - lastSeenAt <= RECENT_MS;
        boolean notJustTried = lastTryAt == 0 || now - lastTryAt >= RETRY_MS;
        return seenRecently && notJustTried;
    }

    /** The keeper's answer in words for the tablet's screen. */
    static String words(String reply) {
        if (reply == null || reply.isEmpty()) {
            return "The phone's safety net gave no answer.";
        }
        String r = reply.trim();
        if (r.startsWith("OK")) {
            String rest = r.substring(2).trim();
            return rest.isEmpty() ? "Done." : rest;
        }
        return r.replaceFirst("^ERR\\s*", "");
    }
}
