package com.tj.linkmeter;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Round 43 (Tj said yes): the phone's screen runs at 60 Hz while the Screen tab shares it, so the video moves as evenly as Run app
 * (MirrorRatePlan says why and how). Phone side only, asked for by the tablet with {@code &hz=60} on a video of the phone's own screen
 * (never for Run app, never for an app kept on the phone's own screen such as Novig).
 *
 * Counted: a reconnect (the newest request ends the old one) keeps 60 Hz, and the panel goes back 15 s after the last share ended
 * (review R5: a Wi-Fi drop and its reconnect take longer than 4 s, and the panel flipped 60, 90, 60 on each). What was there before is
 * written down (commit) before anything is changed, so a crash, a phone restart or a killed service still puts it back: {@link #recover}
 * at the service's start, tried again every 15 s for five minutes and then every 5 minutes for as long as it takes (review R1), and on
 * every new share's end. A setting the user changed meanwhile, or Samsung's own rate choice changed meanwhile, is left as the user set
 * it (review R6). All shell work runs on one thread, in order.
 */
final class MirrorRate {
    private MirrorRate() {
    }

    private static final ScheduledExecutorService ONE = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "linkmeter-mirror-rate");
        t.setDaemon(true);
        return t;
    });

    private static final Object LOCK = new Object();
    private static int users; // guarded by LOCK
    private static int gen; // guarded by LOCK: bumped by every begin and end
    private static volatile String status = "not asked for yet";
    static final int END_DELAY_S = 15;

    static String status() {
        return status;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("linkmeter_mirror_rate", Context.MODE_PRIVATE);
    }

    static void begin(Context c) {
        final Context app = c.getApplicationContext();
        boolean first;
        synchronized (LOCK) {
            users++;
            gen++;
            first = users == 1;
        }
        if (first) {
            ONE.execute(() -> apply(app));
        }
    }

    static void end(Context c) {
        final Context app = c.getApplicationContext();
        final int g;
        synchronized (LOCK) {
            if (users > 0) {
                users--;
            }
            if (users > 0) {
                return;
            }
            g = ++gen;
        }
        ONE.schedule(() -> {
            synchronized (LOCK) {
                if (users > 0 || gen != g) {
                    return; // shared again meanwhile (a reconnect): 60 Hz stays
                }
            }
            if (!restore(app)) {
                retry(app, 0);
            }
        }, END_DELAY_S, TimeUnit.SECONDS);
    }

    /** At the service's start: anything left at 60 Hz by a share that was cut off is put back. */
    static void recover(Context c) {
        final Context app = c.getApplicationContext();
        if (!prefs(app).getBoolean("on", false)) {
            return;
        }
        ONE.execute(() -> {
            if (idle() && !restore(app)) {
                retry(app, 0);
            }
        });
    }

    private static boolean idle() {
        synchronized (LOCK) {
            return users == 0;
        }
    }

    private static void retry(final Context app, final int n) {
        if (n == 20) {
            HotspotJournal.note("60 Hz share: the phone's refresh setting could not be put back yet; trying every 5 minutes");
        }
        status = "waiting to put the phone's refresh setting back (the shell helper is not ready)";
        ONE.schedule(() -> {
            if (!idle() || !prefs(app).getBoolean("on", false)) {
                return; // shared again (it is put back when that share ends), or done meanwhile
            }
            if (!restore(app)) {
                retry(app, n + 1);
            }
        }, n < 20 ? 15 : 300, TimeUnit.SECONDS);
    }

    private static MirrorRatePlan.Panel panel() throws IOException {
        return MirrorRatePlan.parse(Priv.run(MirrorRatePlan.READ, 8).out);
    }

    private static void apply(Context app) {
        try {
            if (!Priv.ready()) {
                status = "not changed: the phone's shell helper is not ready";
                return;
            }
            MirrorRatePlan.Panel p = panel();
            if (!p.known()) {
                status = "not changed: the screen's refresh rate could not be read";
                return;
            }
            SharedPreferences sp = prefs(app);
            if (!MirrorRatePlan.aboveTarget(p)) {
                status = sp.getBoolean("on", false) ? "the phone's screen runs at " + Math.round(p.renderFps) + " Hz while it is shared"
                        : "the phone's screen already runs at " + Math.round(p.renderFps) + " Hz";
                return;
            }
            if (!sp.getBoolean("on", false)) {
                String orig = MirrorRatePlan.original(Priv.run(MirrorRatePlan.peakRead(), 8).out);
                if (orig == null) {
                    status = "not changed: the phone's refresh setting could not be read";
                    return; // not knowing what is there means not changing it
                }
                String own = MirrorRatePlan.own(Priv.run(MirrorRatePlan.OWN, 8).out);
                sp.edit().putBoolean("on", true).putString("peakOrig", orig).putString("own", own == null ? "" : own)
                        .putBoolean("peakWrote", true).putBoolean("modeWrote", false).commit();
            } else if (!sp.getBoolean("peakWrote", false)) {
                sp.edit().putBoolean("peakWrote", true).commit(); // review R2: a journal kept from before is marked before the cap is written again
            }
            if (!stillWanted()) {
                return; // the share ended while this was starting: its end puts things back
            }
            Priv.run(MirrorRatePlan.peakWrite(), 8);
            p = settle();
            if (MirrorRatePlan.aboveTarget(p) && p.has60 && (p.userPreferredModeId == -1 || (p.userPreferredModeId >= 0 && p.preferredFps > 0)) && !sp.getBoolean("modeWrote", false) && stillWanted()) {
                // the cap alone did not do it (a phone maker's own rate setting): the display mode itself, 60 Hz at the same size
                sp.edit().putBoolean("modeWrote", true).putInt("modeOrigId", p.userPreferredModeId).putInt("modeW", p.width)
                        .putInt("modeH", p.height).putFloat("modeOrigFps", p.preferredFps).commit();
                Priv.run(MirrorRatePlan.modeWrite(p), 8);
                p = settle();
            }
            if (MirrorRatePlan.aboveTarget(p)) {
                status = "the phone kept " + Math.round(p.renderFps) + " Hz (its settings are put back)";
                restore(app); // nothing gained: nothing stays changed
                return;
            }
            status = "the phone's screen runs at " + Math.round(p.renderFps) + " Hz while it is shared";
        } catch (IOException e) {
            status = "not changed: " + e.getMessage();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            status = "not changed: " + e;
        }
    }

    /** Review R9: the panel read for up to about 2 s after a change, until it runs at 60 or no faster. */
    private static MirrorRatePlan.Panel settle() throws IOException, InterruptedException {
        MirrorRatePlan.Panel p = null;
        for (int i = 0; i < 5; i++) {
            Thread.sleep(400);
            p = panel();
            if (!MirrorRatePlan.aboveTarget(p)) {
                break;
            }
        }
        return p;
    }

    private static boolean stillWanted() {
        synchronized (LOCK) {
            return users > 0;
        }
    }

    /** Puts back what the journal says was changed. True when nothing is left to put back. */
    private static boolean restore(Context app) {
        SharedPreferences sp = prefs(app);
        if (!sp.getBoolean("on", false)) {
            return true;
        }
        if (!Priv.ready()) {
            return false;
        }
        try {
            String ownThen = sp.getString("own", "");
            if (!ownThen.isEmpty()) {
                String ownNow = MirrorRatePlan.own(Priv.run(MirrorRatePlan.OWN, 8).out);
                if (ownNow != null && !ownNow.equals(ownThen)) {
                    // review R6: the phone's own rate choice changed meanwhile (the user, or a power mode): theirs, left as it is
                    sp.edit().clear().commit();
                    status = "left as the phone's own rate setting was changed during the share";
                    return true;
                }
            }
            boolean ok = true;
            if (sp.getBoolean("modeWrote", false)) {
                MirrorRatePlan.Panel now = panel();
                if (now.userPreferredModeId == -2) {
                    ok = false; // could not read: try again later
                } else if (MirrorRatePlan.modeIsOurs(now) || (now.userPreferredModeId == -1 && sp.getInt("modeOrigId", -2) == -1)) {
                    // review R7: none chosen before and none now: clearing again also clears a stored preference that matched no mode
                    String cmd = MirrorRatePlan.modeRestore(sp.getInt("modeOrigId", -2), sp.getInt("modeW", -1), sp.getInt("modeH", -1),
                            sp.getFloat("modeOrigFps", -1f));
                    if (cmd != null && !Priv.run(cmd, 8).ok()) {
                        ok = false;
                    }
                }
            }
            boolean modeOk = ok;
            boolean peakOk = true;
            if (sp.getBoolean("peakWrote", false)) { // review R3: the cap is put back even while the mode cannot be yet
                Priv.Result now = Priv.run(MirrorRatePlan.peakRead(), 8);
                if (!now.ok()) {
                    peakOk = false;
                } else if (MirrorRatePlan.peakIsOurs(now.out)) {
                    peakOk = Priv.run(MirrorRatePlan.peakRestore(sp.getString("peakOrig", "null")), 8).ok();
                }
            }
            if (modeOk && peakOk) {
                // review R2: one save at the end; a step done twice after a kill does nothing, because each checks it is still ours
                sp.edit().clear().commit();
                status = status.contains("while it is shared") || status.startsWith("waiting") ? "put back after the share" : status;
                return true;
            }
            // one of the two is done: only the other is tried again
            sp.edit().putBoolean("modeWrote", sp.getBoolean("modeWrote", false) && !modeOk)
                    .putBoolean("peakWrote", sp.getBoolean("peakWrote", false) && !peakOk).commit();
            return false;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
