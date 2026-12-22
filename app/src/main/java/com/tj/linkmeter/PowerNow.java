package com.tj.linkmeter;

import android.content.Context;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;
import java.io.File;

/**
 * Reads the facts for {@link PowerReport} from this process: its own processor time and threads need no Shizuku. Nothing runs unless the
 * report is asked for (the button on the phone's Phone tab, or the tablet's Probe phone). Call off the main thread.
 */
final class PowerNow {
    private PowerNow() {}

    private static long lastUpMs;
    private static long lastCpuMs;

    static synchronized String report(Context c) {
        PowerReport.In in = new PowerReport.In();
        in.cpuMs = android.os.Process.getElapsedCpuTime();
        in.upMs = SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime();
        long ticks = 100;
        try {
            long t = Os.sysconf(OsConstants._SC_CLK_TCK);
            if (t > 0) {
                ticks = t;
            }
        } catch (RuntimeException e) {
            // 100 a second is what Linux on these phones uses
        }
        in.threads = PowerReport.threads(new File("/proc/self/task"), ticks);
        in.routes = PowerReport.routes();
        in.lastUpMs = lastUpMs;
        in.lastCpuMs = lastCpuMs;
        in.held = Status.holds(c);

        if (!Cfg.fastAllowed(c)) {
            in.fast = "Fast Wi-Fi: switched off on this phone.";
        } else if (!FastRelay.running()) {
            in.fast = "Fast Wi-Fi: the relay is not running.";
        } else {
            in.fast = "Fast Wi-Fi: carried " + PowerReport.size(FastRelay.carried()) + " since its relay started; has kept this phone's processor"
                    + " awake " + PowerReport.span(FastRelay.awakeMs()) + " since LinkMeter started. " + PowerReport.relayTurns(FastRelay.turns());
        }

        if (!Cfg.activityLogOn(c)) {
            in.log = "Activity Log on this phone: off.";
        } else if (ActivityVpn.state == ActivityVpn.State.ON) {
            in.log = "Activity Log on this phone: on." + (!FastRelay.running() ? ""
                    : ActivityVpn.skipping ? " LinkMeter's own traffic, including the tablet's Fast Wi-Fi, is left out of it."
                    : " Fast Wi-Fi's traffic passes through it a second time, which costs processor time.");
        } else {
            in.log = "Activity Log on this phone: switched on but not recording just now.";
        }

        String text = PowerReport.text(in);
        lastUpMs = in.upMs;
        lastCpuMs = in.cpuMs;
        return text;
    }
}
