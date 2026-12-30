package com.tj.linkmeter;

import android.content.Context;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Tablet side: puts the phone's PIN (kept in Settings of the Screen options, see {@link ScreenPrefs#phonePin}) on the phone
 * ({@code PUT /screen/pinsave}, see {@link PhonePin}) so the phone types it by itself after every Wake and before every Run app.
 * Sent over the hotspot only, never put in a web address. {@link #ensure} repeats it once per run of the tablet app, in case the
 * phone app was reinstalled or its data cleared.
 */
final class PinSync {
    private PinSync() {}

    interface Done {
        /** Called on a background thread. */
        void done(boolean ok, String text);
    }

    private static volatile boolean sent;

    /** Sends pin (empty = forget it) to the phone now, on a background thread. */
    static void push(final Context c, final String pin, final Done done) {
        push(c, pin, false, done);
    }

    /** again: the PIN of before is only sent once more ({@link #ensure}), so the phone keeps its count of wrong tries if it has this very PIN (round 76, F2). */
    private static void push(final Context c, final String pin, final boolean again, final Done done) {
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            boolean ok = false;
            String msg;
            byte[] bytes = pin.getBytes(StandardCharsets.UTF_8);
            try {
                String host = Net.phoneHost(app);
                if (host.isEmpty()) {
                    throw new IOException("the tablet is not on the phone's hotspot");
                }
                try (ByteArrayInputStream in = new ByteArrayInputStream(bytes)) {
                    Client.Resp r = Client.put(host, again ? "/screen/pinsave?sync=1" : "/screen/pinsave", Cfg.token(app), in, bytes.length, null);
                    ok = r.code == 200;
                    msg = ok ? (pin.isEmpty() ? "The phone forgot the PIN." : "The phone has the PIN.") : r.body;
                }
            } catch (IOException e) {
                msg = "Could not reach the phone: " + e.getMessage();
            }
            if (ok) {
                sent = true;
            }
            if (done != null) {
                done.done(ok, msg);
            }
        }, "linkmeter-pinsync").start();
    }

    /**
     * Once per run of the app: gives the phone the saved PIN again, then runs {@code then} (on the thread that finished, or at once).
     * Without a saved PIN, or when it was already sent, {@code then} runs at once.
     */
    static void ensure(Context c, Runnable then) {
        String pin = sent ? "" : new ScreenPrefs(c).phonePin();
        if (pin.isEmpty()) {
            if (then != null) {
                then.run();
            }
            return;
        }
        push(c, pin, true, (ok, text) -> {
            if (then != null) {
                then.run();
            }
        });
    }
}
