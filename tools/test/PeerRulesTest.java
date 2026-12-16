package com.tj.linkmeter;

import java.net.Inet6Address;
import java.net.InetAddress;

/** Checks of PeerRules: only callers from a local network may talk to the phone's server. */
public final class PeerRulesTest {
    private static int checks;
    private static int failed;

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    private static InetAddress ip(String s) throws Exception {
        return InetAddress.getByName(s); // literals only: no lookup happens
    }

    /** ::ffff:a.b.c.d kept as an IPv6 address (getByName would turn it into IPv4 by itself). */
    private static InetAddress mapped(int a, int b, int c, int d) throws Exception {
        byte[] x = new byte[16];
        x[10] = (byte) 0xff;
        x[11] = (byte) 0xff;
        x[12] = (byte) a;
        x[13] = (byte) b;
        x[14] = (byte) c;
        x[15] = (byte) d;
        return Inet6Address.getByAddress(null, x, -1);
    }

    public static void main(String[] args) throws Exception {
        // where the tablet really comes from
        String[] local = {
            "192.168.43.5", "192.168.49.2", "192.168.44.7", "192.168.42.9", "192.168.0.1", "192.168.255.255",
            "10.0.0.2", "10.255.255.254", "172.16.0.1", "172.20.10.3", "172.31.255.255",
            "169.254.10.20", "127.0.0.1", "127.5.6.7", "::1",
            "fe80::1", "fe80::a00:27ff:fe4e:66a1", "febf::1", "fd12:3456:789a::1", "fc00::5",
        };
        for (String s : local) {
            yes(PeerRules.local(ip(s)), "local: " + s);
        }
        // the internet and the carrier's side
        String[] outside = {
            "8.8.8.8", "1.1.1.1", "172.15.255.255", "172.32.0.1", "192.167.1.1", "192.169.1.1", "11.0.0.1", "9.255.255.255",
            "100.64.0.1", "100.127.255.254", "169.253.1.1", "169.255.1.1", "0.0.0.0", "255.255.255.255", "224.0.0.1",
            "2600:1700::1", "2001:4860:4860::8888", "fec0::1", "fe00::1", "fb00::1", "fe:80::1", "::", "64:ff9b::808:808",
        };
        for (String s : outside) {
            yes(!PeerRules.local(ip(s)), "outside: " + s);
        }
        yes(!PeerRules.local(null), "an unknown caller is refused");
        // a dual-stack socket may show an IPv4 caller as ::ffff:a.b.c.d
        yes(PeerRules.local(mapped(192, 168, 43, 5)), "mapped 192.168.43.5 is local");
        yes(PeerRules.local(mapped(10, 1, 2, 3)), "mapped 10.1.2.3 is local");
        yes(PeerRules.local(mapped(127, 0, 0, 1)), "mapped loopback is local");
        yes(!PeerRules.local(mapped(8, 8, 8, 8)), "mapped 8.8.8.8 is outside");
        yes(!PeerRules.local(mapped(100, 64, 1, 1)), "mapped carrier space is outside");
        // all ten leading bytes must be zero for the IPv4-in-IPv6 form (pre-release review R2): ::1:ffff:c0a8:2b05 is not 192.168.43.5
        byte[] near = new byte[16];
        near[9] = 1;
        near[10] = (byte) 0xff;
        near[11] = (byte) 0xff;
        near[12] = (byte) 192;
        near[13] = (byte) 168;
        near[14] = 43;
        near[15] = 5;
        yes(!PeerRules.local(Inet6Address.getByAddress(null, near, -1)), "::1:ffff:c0a8:2b05 is not a mapped address");
        System.out.println(checks + " checks, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
