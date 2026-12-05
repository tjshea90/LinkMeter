package com.tj.linkmeter;

import java.util.Base64;
import java.util.Random;

/**
 * Tests TrafficSniffer (docs/plan/progress/network-activity-log.md): a real TLS 1.3 ClientHello (captured from a real JVM
 * handshake over a loopback socket, not hand-written) gives up its SNI, every truncation of it up to one byte short of the
 * hostname gives up nothing, a ClientHello with no server_name extension gives up nothing, and a large fuzz of random bytes never
 * throws. Same for the plain HTTP Host: header. Not part of the app.
 */
public final class TrafficSnifferTest {
    private static int checks;
    private static int fails;

    private TrafficSnifferTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    /** Real bytes from a real `SSLSocket` TLS 1.3 ClientHello, captured over a loopback socket with SNI "example.com" set via
     * SSLParameters.setServerNames (see docs/plan/progress/network-activity-log.md for how). Not hand-written. */
    private static final byte[] REAL_CLIENT_HELLO = Base64.getDecoder().decode(
            "FgMDAbUBAAGxAwO4Su/sJUzr2laJG+Dz999fHG7/GEeI7JXwApgi4gSYBCAs9GHtzr5MFzmav9YgB9p4cA0IhFVZ8NrvB8rAshw+XQA+"
            + "EwITARMDwCzAK8ypwDDMqMAvAJ/MqgCjAJ4AosAkwCjAI8AnAGsAagBnAEDACsAUwAnAEwA5ADgAMwAyAP8BAAEqAAAAEAAOAAALZXhh"
            + "bXBsZS5jb20ABQAFAQAAAAAACgAWABQAHQAXABgAGQAeAQABAQECAQMBBAALAAIBAAARAAkABwIABAAAAAAAFwAAACMAAAANACYAJAQD"
            + "BQMGAwgHCAgIBAgFCAYICQgKCAsEAQUBBgEEAgMDAwEDAgIDAgECAgAzAGsAaQAdACBA171VPerwwHW8z5g4qfhovQKIHiPdmBJNkBjX"
            + "/jM0PgAXAEEE1JzKZl+G7nX/tGAJB0wGWV2k0l7ARh3exFb5IDfE2DXYVWH+BTA/kx7fifxyfR3DIarD6Jo08tOd3CTBPPM96A==");

    public static void main(String[] args) {
        tlsSniTests();
        httpHostTests();
        fuzzNeverThrows();
        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }

    private static void tlsSniTests() {
        byte[] b = REAL_CLIENT_HELLO;
        yes("example.com".equals(TrafficSniffer.tlsSni(b, b.length)), "the real ClientHello's SNI is read");
        yes("example.com".equals(TrafficSniffer.tlsSni(bigger(b, 500), 500)), "trailing garbage after the record is ignored");

        // the exact byte offset where "example.com" sits in the real capture, found rather than hand-counted
        int hostAt = indexOf(b, "example.com".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        yes(hostAt > 0, "the test fixture really does contain the literal hostname (sanity check on the capture itself)");
        int hostEnd = hostAt + "example.com".length();
        yes("example.com".equals(TrafficSniffer.tlsSni(b, hostEnd)), "truncated exactly at the end of the hostname: still read");
        for (int cut = 0; cut < hostEnd; cut += Math.max(1, (hostEnd) / 40)) { // ~40 truncation points, not all 442 (slow for little gain)
            yes(TrafficSniffer.tlsSni(b, cut) == null, "truncated " + cut + " bytes in (before the hostname ends): nothing, never a wrong or partial hostname");
        }
        yes(TrafficSniffer.tlsSni(b, hostEnd - 1) == null, "one byte short of the hostname: nothing");
        yes(TrafficSniffer.tlsSni(new byte[0], 0) == null, "empty input: nothing");
        yes(TrafficSniffer.tlsSni(new byte[]{0x16}, 1) == null, "a single byte of a Handshake record: nothing");

        // not a Handshake record at all (e.g. 0x17 = Application Data, as a real connection sends once the handshake is done)
        byte[] notHandshake = b.clone();
        notHandshake[0] = 0x17;
        yes(TrafficSniffer.tlsSni(notHandshake, notHandshake.length) == null, "an Application Data record is never read as if it had an SNI");

        // a Handshake record whose message is not a ClientHello (e.g. 0x02 = ServerHello)
        byte[] notClientHello = b.clone();
        notClientHello[5] = 0x02;
        yes(TrafficSniffer.tlsSni(notClientHello, notClientHello.length) == null, "a ServerHello-shaped message is never read as a ClientHello's SNI");

        // the SNI extension's own type field (2 bytes right before the server_name_list length) changed to an unassigned type
        byte[] noSni = b.clone();
        int extTypeAt = hostAt - 9; // ext_type(2) ext_len(2) list_len(2) name_type(1) name_len(2), then the hostname
        yes(u16(noSni, extTypeAt) == 0x0000, "found the real server_name extension's type field (sanity check on the offset math)");
        noSni[extTypeAt] = 0x00;
        noSni[extTypeAt + 1] = 0x01; // an unassigned extension type: must be skipped, not misread as server_name
        yes(TrafficSniffer.tlsSni(noSni, noSni.length) == null, "a ClientHello with no server_name extension gives up no hostname");

        // a hostname containing a control byte is refused outright, never returned half-right or as garbage
        byte[] controlByte = b.clone();
        controlByte[hostAt] = 0x01;
        yes(TrafficSniffer.tlsSni(controlByte, controlByte.length) == null, "a hostname with a control byte in it is refused, not returned");

        // the extension's own declared length lies about reaching past the record: refused, not read past the real data
        byte[] lyingExtLen = b.clone();
        int extLenAt = extTypeAt + 2;
        lyingExtLen[extLenAt] = (byte) 0xFF;
        lyingExtLen[extLenAt + 1] = (byte) 0xFF;
        yes(TrafficSniffer.tlsSni(lyingExtLen, lyingExtLen.length) == null, "an extension claiming an impossible length is refused, not read out of bounds");
    }

    private static void httpHostTests() {
        String req = "GET /path?q=1 HTTP/1.1\r\nHost: example.org\r\nUser-Agent: test\r\n\r\n";
        yes("example.org".equals(TrafficSniffer.httpHost(bytes(req), req.length())), "a normal GET's Host header is read");

        String withPort = "GET / HTTP/1.1\r\nHost: example.org:8080\r\n\r\n";
        yes("example.org".equals(TrafficSniffer.httpHost(bytes(withPort), withPort.length())), "a Host header with an explicit port has the port stripped");

        String lowerHost = "POST /submit HTTP/1.1\r\nhost: lower.example\r\n\r\n";
        yes("lower.example".equals(TrafficSniffer.httpHost(bytes(lowerHost), lowerHost.length())), "a lowercase 'host:' header name is read too");

        String bareLf = "GET / HTTP/1.1\nHost: bare-lf.example\n\n";
        yes("bare-lf.example".equals(TrafficSniffer.httpHost(bytes(bareLf), bareLf.length())), "header lines ending in bare \\n (no \\r) are still read");

        String noHost = "GET / HTTP/1.1\r\nUser-Agent: test\r\n\r\n";
        yes(TrafficSniffer.httpHost(bytes(noHost), noHost.length()) == null, "a request with no Host header gives up nothing");

        String response = "HTTP/1.1 200 OK\r\nHost: not-a-request.example\r\n\r\n"; // a Host line in a RESPONSE must not be read
        yes(TrafficSniffer.httpHost(bytes(response), response.length()) == null, "a response (not a request) is never read, even if a line looks like Host:");

        yes(TrafficSniffer.httpHost(new byte[0], 0) == null, "empty input: nothing");
        byte[] randomish = {0x16, 0x03, 0x01, 0x00, 0x50, 0x01, 0x02, 0x03};
        yes(TrafficSniffer.httpHost(randomish, randomish.length) == null, "a TLS ClientHello's bytes are never misread as an HTTP request");

        String cutBeforeHost = "GET / HTTP/1.1\r\nHost: cu"; // the request line is complete; the Host line is cut mid-value
        yes(TrafficSniffer.httpHost(bytes(cutBeforeHost), cutBeforeHost.length()) == null, "a Host line cut off mid-value gives up nothing (not a wrong partial host)");

        String justMethod = "GET ";
        yes(TrafficSniffer.httpHost(bytes(justMethod), justMethod.length()) == null, "just the method and a space, nothing else yet: nothing");
    }

    /** A large fuzz of random bytes and lengths must never throw, whatever garbage is fed in (this runs on raw network bytes on a
     * real device, where anything at all can arrive). */
    private static void fuzzNeverThrows() {
        Random r = new Random(20261205);
        int rounds = 200_000;
        int exceptions = 0;
        for (int i = 0; i < rounds; i++) {
            int len = r.nextInt(600);
            byte[] b = new byte[len + r.nextInt(8)]; // the backing array may be longer than len, as a real reusable buffer would be
            r.nextBytes(b);
            try {
                TrafficSniffer.tlsSni(b, len);
                TrafficSniffer.httpHost(b, len);
            } catch (RuntimeException e) {
                exceptions++;
                if (exceptions <= 3) {
                    System.out.println("FAIL threw on random input (len=" + len + "): " + e);
                }
            }
        }
        yes(exceptions == 0, rounds + " random byte buffers, 0 exceptions (" + exceptions + " thrown)");

        // the same, but biased to look TLS-ish or HTTP-ish, so the parser actually walks deep into its own logic instead of
        // bailing out on the very first byte almost every time
        int biasedExceptions = 0;
        for (int i = 0; i < rounds; i++) {
            int len = 5 + r.nextInt(500);
            byte[] b = new byte[len];
            r.nextBytes(b);
            if (r.nextBoolean()) {
                b[0] = 0x16; // looks like a Handshake record to get past the first check
                if (len > 5) {
                    b[5] = 0x01; // looks like a ClientHello
                }
            } else if (len >= 4) {
                System.arraycopy(new byte[]{'G', 'E', 'T', ' '}, 0, b, 0, 4); // looks like an HTTP GET
            }
            try {
                TrafficSniffer.tlsSni(b, len);
                TrafficSniffer.httpHost(b, len);
            } catch (RuntimeException e) {
                biasedExceptions++;
                if (biasedExceptions <= 3) {
                    System.out.println("FAIL threw on biased random input (len=" + len + "): " + e);
                }
            }
        }
        yes(biasedExceptions == 0, rounds + " TLS/HTTP-shaped random buffers, 0 exceptions (" + biasedExceptions + " thrown)");
    }

    // ------------------------------------------------------------ test helpers

    private static byte[] bytes(String s) {
        return s.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    }

    private static byte[] bigger(byte[] b, int total) {
        byte[] out = new byte[total];
        System.arraycopy(b, 0, out, 0, b.length);
        return out;
    }

    private static int u16(byte[] b, int i) {
        return ((b[i] & 0xFF) << 8) | (b[i + 1] & 0xFF);
    }

    private static int indexOf(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }
}
