package com.tj.linkmeter;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;

/**
 * No Android in here (tested in tools/test/PeerRulesTest.java). Who may even talk to the phone's server (SenderService), before a
 * single byte of the request is read.
 *
 * The server listens on every network the phone has, the mobile network included, and over IPv6 a carrier may let callers from the
 * internet reach a phone directly. The tablet only ever comes from a local network: the hotspot, Wi-Fi Direct, a shared Wi-Fi, USB or
 * Bluetooth tethering. So a caller from anywhere else is closed at once, without an answer: it never reaches the request reader, never
 * takes one of the few worker threads, and cannot try its luck at the two minutes in which Pair is open. The relay (FastRelayCore)
 * already refused such callers; this is the same rule for the main server, a little wider (link-local and the private IPv6 ranges also
 * count as local, because they cannot come from the internet either).
 *
 * Local here: 10/8, 172.16/12, 192.168/16 (where the hotspot, Wi-Fi Direct and tethering live), 169.254/16 and fe80::/10 (link-local),
 * fc00::/7 (private IPv6), loopback, and the IPv4-in-IPv6 forms of the IPv4 ones. NOT local: everything else, including 100.64/10,
 * the carrier's own shared address space.
 */
final class PeerRules {
    private PeerRules() {}

    /** May a caller from this address talk to the phone's server? A null address (not known) is refused. */
    static boolean local(InetAddress a) {
        if (a == null) {
            return false;
        }
        if (a.isLoopbackAddress()) {
            return true;
        }
        byte[] b = a.getAddress();
        if (a instanceof Inet4Address && b.length == 4) {
            return local4(b, 0);
        }
        if (a instanceof Inet6Address && b.length == 16) {
            int b0 = b[0] & 0xff;
            int b1 = b[1] & 0xff;
            if (b0 == 0xfe && (b1 & 0xc0) == 0x80) {
                return true; // fe80::/10, link-local: never routed beyond the one link
            }
            if ((b0 & 0xfe) == 0xfc) {
                return true; // fc00::/7, unique local: private, like 192.168
            }
            if (mapped4(b)) {
                return local4(b, 12); // ::ffff:a.b.c.d, a dual-stack socket's way of showing an IPv4 caller
            }
            return false;
        }
        return false;
    }

    private static boolean local4(byte[] b, int at) {
        int a0 = b[at] & 0xff;
        int a1 = b[at + 1] & 0xff;
        if (a0 == 127) {
            return true; // loopback
        }
        if (a0 == 10) {
            return true;
        }
        if (a0 == 172 && a1 >= 16 && a1 <= 31) {
            return true;
        }
        if (a0 == 192 && a1 == 168) {
            return true;
        }
        return a0 == 169 && a1 == 254; // link-local
    }

    private static boolean mapped4(byte[] b) {
        for (int i = 0; i < 10; i++) {
            if (b[i] != 0) {
                return false;
            }
        }
        return (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff;
    }
}
