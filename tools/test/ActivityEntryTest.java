package com.tj.linkmeter;

import java.io.IOException;

/**
 * Tests ActivityEntry (docs/plan/progress/network-activity-log.md): encode/decode round-trips, a stray tab or newline in the app
 * name is cleaned rather than breaking the line format, and decode never throws without wrapping it in its own IOException.
 * Not part of the app.
 */
public final class ActivityEntryTest {
    private static int checks;
    private static int fails;

    private ActivityEntryTest() {}

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] args) throws Exception {
        roundTrip(1_700_000_000_000L, 443, "com.android.chrome", "example.com");
        roundTrip(0L, 80, "", "");
        roundTrip(-1L, 443, "unknown", "a.b.c.example.org");

        // a stray tab or newline in the app name must not break the format or leak into the host field
        ActivityEntry dirty = new ActivityEntry(5L, 443, "weird\tapp\nname", "example.com");
        ActivityEntry back = ActivityEntry.decode(dirty.encode());
        yes(!back.app.contains("\t") && !back.app.contains("\n"), "a stray tab/newline in the app name is cleaned, not left in");
        yes("example.com".equals(back.host), "and the host field is not corrupted by the app field's own tab/newline");

        yes(fails(() -> ActivityEntry.decode("not,enough,fields".getBytes())), "too few fields: an IOException, not a crash");
        yes(fails(() -> ActivityEntry.decode("abc\t443\tapp\thost".getBytes())), "a non-numeric 'when': an IOException, not a crash");
        yes(fails(() -> ActivityEntry.decode("1\tabc\tapp\thost".getBytes())), "a non-numeric port: an IOException, not a crash");
        yes(fails(() -> ActivityEntry.decode(new byte[0])), "an empty record: an IOException, not a crash");
        yes(fails(() -> ActivityEntry.decode(new byte[]{(byte) 0xFF, (byte) 0xFE, 0x00, 0x01})), "random binary bytes: an IOException, not a crash");

        System.out.println(checks + " checks, " + fails + " failed");
        if (fails > 0) {
            System.exit(1);
        }
    }

    private static void roundTrip(long whenMs, int port, String app, String host) {
        ActivityEntry e = new ActivityEntry(whenMs, port, app, host);
        ActivityEntry back;
        try {
            back = ActivityEntry.decode(e.encode());
        } catch (IOException ex) {
            yes(false, "round trip of " + e + " threw: " + ex);
            return;
        }
        yes(e.equals(back), "round trip preserves " + e + " (" + back + ")");
    }

    private interface Throws {
        void run() throws IOException;
    }

    private static boolean fails(Throws t) {
        try {
            t.run();
            return false;
        } catch (IOException expected) {
            return true;
        }
    }
}
