package com.tj.linkmeter;

import java.nio.charset.StandardCharsets;

/**
 * No Android in here (tested in tools/test/TrafficSnifferTest.java). What the Activity Log's capture engine (not yet built, see
 * docs/plan/progress/network-activity-log.md) will read a hostname out of: the SNI of a TLS ClientHello (RFC 6066), or the
 * {@code Host:} header of a plain HTTP request. Both are read from whatever bytes of a TCP connection's first segment(s) have been
 * seen so far; neither ever throws on short, truncated or unrelated bytes, they just return null (the caller's own policy decides
 * how many more bytes, if any, are worth waiting for before giving up on that connection).
 *
 * <p>Known limits, by design: a ClientHello split across more than one TLS record (uncommon; real clients send it as one),
 * TLS 1.3's encrypted ClientHello extension (ECH, where even the SNI is hidden from everyone but the server), and an HTTP request
 * whose Host header arrives in a later TCP segment than the request line all fall back to null, the same as truly unrelated bytes.
 */
final class TrafficSniffer {
    private static final int MAX_HOST_LEN = 253; // RFC 1035

    private TrafficSniffer() {}

    // ------------------------------------------------------------ TLS ClientHello SNI (RFC 6066)

    /**
     * The SNI hostname in a TLS ClientHello, reading {@code buf[0..len)} as the start of a TCP connection. {@code buf[0]} must be a
     * TLS record header (0x16 = Handshake); returns null for anything else, for a ClientHello with no server_name extension, or for
     * bytes that are too short, truncated or malformed in a way that cannot be a real one.
     */
    static String tlsSni(byte[] buf, int len) {
        if (len < 5 || u8(buf, 0) != 0x16) { // not a Handshake record
            return null;
        }
        int recLen = u16(buf, 1 + 2);
        int recEnd = Math.min(5 + recLen, len);
        int p = 5;
        if (p + 4 > recEnd || u8(buf, p) != 0x01) { // not a ClientHello handshake message
            return null;
        }
        p += 4; // the handshake message's own 1-byte type + 3-byte length: the TLS record's length (above) is trusted instead
        p += 2 + 32; // client_version, random
        if (p + 1 > recEnd) {
            return null;
        }
        p += 1 + u8(buf, p); // session_id
        if (p + 2 > recEnd) {
            return null;
        }
        p += 2 + u16(buf, p); // cipher_suites
        if (p + 1 > recEnd) {
            return null;
        }
        p += 1 + u8(buf, p); // compression_methods
        if (p + 2 > recEnd) {
            return null;
        }
        int extTotalLen = u16(buf, p);
        p += 2;
        int extEnd = Math.min(p + extTotalLen, recEnd);
        while (p + 4 <= extEnd) {
            int extType = u16(buf, p);
            int extLen = u16(buf, p + 2);
            int dataStart = p + 4;
            long dataEnd = (long) dataStart + extLen; // extLen is at most 0xFFFF; a long avoids any chance of an int overflow wrapping negative
            if (dataEnd > extEnd) {
                return null; // a truncated extension: nothing past this point can be trusted either
            }
            if (extType == 0x0000) {
                String host = serverNameFromExtension(buf, dataStart, (int) dataEnd);
                if (host != null) {
                    return host;
                }
            }
            p = (int) dataEnd;
        }
        return null;
    }

    private static String serverNameFromExtension(byte[] buf, int start, int end) {
        int p = start;
        if (p + 2 > end) {
            return null;
        }
        int listLen = u16(buf, p);
        p += 2;
        int listEnd = Math.min(p + listLen, end);
        while (p + 3 <= listEnd) {
            int nameType = u8(buf, p);
            int nameLen = u16(buf, p + 1);
            int nameStart = p + 3;
            long nameEnd = (long) nameStart + nameLen;
            if (nameEnd > listEnd) {
                return null;
            }
            if (nameType == 0) { // host_name; other types (none are defined) are skipped
                return asciiHostname(buf, nameStart, (int) nameEnd);
            }
            p = (int) nameEnd;
        }
        return null;
    }

    // ------------------------------------------------------------ plain HTTP Host: header

    private static final String[] METHODS = {"GET ", "POST ", "HEAD ", "PUT ", "DELETE ", "OPTIONS ", "PATCH ", "CONNECT ", "TRACE "};

    /** The {@code Host:} header of a plain (unencrypted) HTTP request, reading {@code buf[0..len)} as the start of a TCP connection.
     * A trailing {@code :port} is stripped, to match what {@link #tlsSni} returns. Null for anything that is not clearly the start
     * of an HTTP/1.x request, or that has no Host header among the lines seen so far. */
    static String httpHost(byte[] buf, int len) {
        if (!looksLikeRequestLine(buf, len)) {
            return null;
        }
        int lineStart = 0;
        while (lineStart < len) {
            int lineEnd = indexOf(buf, len, (byte) '\n', lineStart);
            if (lineEnd < 0) {
                return null; // this line (Host or not) might still grow with more bytes: nothing can be trusted yet
            }
            int contentEnd = lineEnd;
            while (contentEnd > lineStart && (buf[contentEnd - 1] == '\r' || buf[contentEnd - 1] == '\n')) {
                contentEnd--;
            }
            if (contentEnd == lineStart) { // the blank line that ends the headers: no Host seen above it
                return null;
            }
            if (contentEnd - lineStart > 5 && startsWithIgnoreCase(buf, lineStart, "host:")) {
                int vStart = lineStart + 5;
                while (vStart < contentEnd && buf[vStart] == ' ') {
                    vStart++;
                }
                int vEnd = contentEnd;
                int colon = indexOf(buf, vEnd, (byte) ':', vStart); // strip an explicit :port
                if (colon >= 0) {
                    vEnd = colon;
                }
                return vEnd > vStart ? asciiHostname(buf, vStart, vEnd) : null;
            }
            lineStart = lineEnd + 1;
        }
        return null;
    }

    private static boolean looksLikeRequestLine(byte[] buf, int len) {
        for (String m : METHODS) {
            if (len >= m.length() && startsWithIgnoreCase(buf, 0, m)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------ small helpers

    private static int u8(byte[] b, int i) {
        return b[i] & 0xFF;
    }

    private static int u16(byte[] b, int i) {
        return ((b[i] & 0xFF) << 8) | (b[i + 1] & 0xFF);
    }

    private static int indexOf(byte[] b, int len, byte target, int from) {
        for (int i = from; i < len; i++) {
            if (b[i] == target) {
                return i;
            }
        }
        return -1;
    }

    private static boolean startsWithIgnoreCase(byte[] b, int off, String s) {
        if (off + s.length() > b.length) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            int c = b[off + i] & 0xFF;
            if (Character.toLowerCase(c) != Character.toLowerCase(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /** A hostname made only of ordinary, printable, non-space ASCII, within DNS's own length limit; anything else is not trusted
     * enough to log, and null (never garbage, never binary, never something absurdly long) is always the safe answer instead. */
    private static String asciiHostname(byte[] buf, int start, int end) {
        int len = end - start;
        if (len <= 0 || len > MAX_HOST_LEN) {
            return null;
        }
        for (int i = start; i < end; i++) {
            int c = buf[i] & 0xFF;
            if (c <= 0x20 || c >= 0x7F) { // outside printable, non-space ASCII
                return null;
            }
        }
        return new String(buf, start, len, StandardCharsets.US_ASCII);
    }
}
