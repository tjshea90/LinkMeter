package com.tj.linkmeter;

import android.content.Context;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Phone (round 77, docs/OWN_SCREEN_R77.md): the phone's screen is shared (the Screen tab) and an app that stays on the phone's own screen
 * (RealScreenRules: Novig, Polymarket, ProphetX, Kalshi and the user's own words) was opened there by hand. It is then shown as Run app
 * shows such an app: by the plain screen recorder, with no display of LinkMeter's on the phone. The built-in engine's helper finds the app
 * (FrontWatch) and lets its display go; the tablet asks for the video again, and gets the recorder's until the app has been left.
 */
final class OwnScreen {
    /** The helper's word for it, in place of a reason why the built-in engine failed. */
    static final String WHY = "own-screen";
    /** What the video ends with, for the tablet: it asks again at once. An older tablet shows the words and asks again after a moment. */
    static final String OPENED = "An app that stays on the phone's own screen was opened.";
    /** The engine's name in the answer's head, for the tablet's words. */
    static final String ENGINE = "screenrecord (an app that stays on the phone's own screen is in front)";
    static final String LEFT = "The app that stays on the phone's own screen was left.";
    /** A tablet that asks again within this time (the change itself, or a link that dropped) gets the recorder without trying the engine first. */
    private static final long AGAIN_MS = 10_000;

    private static final String HELD = "an app that stays on the phone's own screen is in front";

    private static final Object LOCK = new Object();
    private static int shown; // guarded by LOCK: videos that show such an app now
    private static long until; // guarded by LOCK

    private OwnScreen() {
    }

    /** Whether the next video of the phone's screen is to begin with the recorder. */
    static boolean now() {
        synchronized (LOCK) {
            return shown > 0 || SystemClock.elapsedRealtime() < until;
        }
    }

    /** Such an app is in front: a display that an app of Run app waits on goes too, as when Run app opens one of them. */
    static void came() {
        synchronized (LOCK) {
            until = SystemClock.elapsedRealtime() + AGAIN_MS;
        }
        HeldApp.end(HELD);
    }

    /** The recorder's video of such an app; {@code left} runs once when the app was left. Always {@link #close} it. */
    static final class Watch {
        private final Runnable left;
        private final String cmd;
        private Process proc; // guarded by this
        private boolean closed; // guarded by this
        private boolean counted = true; // guarded by LOCK

        Watch(Context c, String words, Runnable left) {
            this.left = left;
            this.cmd = Cells.mainCommandExec(c, "own-watch " + words) + " 2>&1";
            synchronized (LOCK) {
                shown++;
            }
            Thread t = new Thread(this::run, "linkmeter-own-watch");
            t.setDaemon(true);
            t.start();
        }

        private void run() {
            SystemClock.sleep(1500); // the first picture goes first: starting a helper takes a moment of the processor
            String said = null;
            try {
                Process p;
                synchronized (this) {
                    if (closed) {
                        return;
                    }
                    proc = p = Priv.spawn(cmd);
                }
                BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
                String line;
                while ((line = r.readLine()) != null) {
                    said = line;
                    if (line.equals(FrontWatch.IN_FRONT)) {
                        HeldApp.end(HELD); // one that only began to wait while this was starting
                    } else if (line.equals("OK left")) {
                        break;
                    }
                }
            } catch (IOException | RuntimeException e) {
                said = String.valueOf(e);
            }
            synchronized (this) {
                if (closed) {
                    return;
                }
            }
            if ("OK left".equals(said)) {
                over(0); // before the tablet hears of it: its next video begins as always
                left.run();
            } else {
                HotspotJournal.note("nobody watches when the app on the phone's own screen is left: " + said); // the recorder stays until the next video
            }
        }

        void close() {
            Process p;
            synchronized (this) {
                if (closed) {
                    return;
                }
                closed = true;
                p = proc;
            }
            over(AGAIN_MS); // the app is still in front: a tablet that comes back soon goes on as it was
            Priv.destroy(p); // nothing when it never started
        }

        private void over(long again) {
            synchronized (LOCK) {
                if (counted) {
                    counted = false;
                    shown--;
                    until = SystemClock.elapsedRealtime() + again;
                }
            }
        }
    }
}
