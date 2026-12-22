package com.tj.linkmeter;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Starts the service after a reboot or an app update, so the phone is ready
 * for the tablet without opening anything. The receiver itself does no work
 * except that one start, and on the tablet after an update the compile before it ({@link SpeedUp}).
 */
public class BootReceiver extends BroadcastReceiver {
    /** Round 66: the services wait at most this long for the compile of a new version; then they start as they always did. */
    private static final long WAIT_MS = 40_000L;

    @Override
    public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) {
            return;
        }
        boolean updated = Intent.ACTION_MY_PACKAGE_REPLACED.equals(a);
        if (updated && SpeedUp.needed(c)) {
            compileFirst(c.getApplicationContext());
            return;
        }
        start(c, updated);
    }

    /**
     * Round 66, the tablet (Android 10): a new version is installed without machine code. It is compiled now, before the services start, and they
     * start in a new process that has the fast code. When somebody opened the app meanwhile, or the compile takes too long, they start here.
     */
    private void compileFirst(Context c) {
        AtomicBoolean started = new AtomicBoolean();
        Handler main = new Handler(Looper.getMainLooper());
        Runnable here = () -> {
            if (!started.getAndSet(true)) {
                start(c, true);
            }
        };
        main.postDelayed(here, WAIT_MS);
        SpeedUp.afterUpdate(c, goAsync(), compiled -> {
            if (compiled && SpeedUp.unused() && !started.getAndSet(true)) {
                try {
                    AlarmManager am = c.getSystemService(AlarmManager.class);
                    am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 1_000L, PendingIntent.getBroadcast(
                            c, 66, new Intent(c, Fresh.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
                    Process.killProcess(Process.myPid());
                    return;
                } catch (RuntimeException e) {
                    started.set(false); // no alarm, no new process
                }
            }
            main.post(here);
        });
    }

    /** The new process after {@link #compileFirst}. Not exported: only our own alarm reaches it. */
    public static class Fresh extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            start(c, true);
        }
    }

    private static void start(Context c, boolean updated) {
        FloatingPhone.lookAtAccess(c); // Accessibility is off by default: after an update or a restart a service that is not on settles it (A11yOffRules)
        String mode = Cfg.mode(c);
        // After an update the phone side always restarts, so a tablet-driven update never leaves it off.
        boolean start = (Cfg.PHONE.equals(mode) && (updated || Cfg.autoStart(c)))
                || (Cfg.TABLET.equals(mode) && Cfg.shareFiles(c));
        if (start) {
            try {
                c.startForegroundService(new Intent(c, SenderService.class));
            } catch (RuntimeException ignored) {
                // Android refused a background start; the user can start it from the app.
            }
        }
        if (Cfg.TABLET.equals(mode) && Cfg.headsetMic(c)) {
            HeadsetMicService.sync(c); // the headset mic switch survives a restart and an update
        }
        // Tablet: the floating phone comes back by itself if it is on and Android allows it (it draws nothing until a call rings)
        if (Cfg.TABLET.equals(mode)) {
            FloatingPhone.sync(c);
        }
        // Tablet: Fast Wi-Fi comes back by itself if it was on (an update or a restart stopped it), once Android's VPN OK is given
        if (Cfg.TABLET.equals(mode) && Cfg.fastWanted(c)) {
            try {
                if (android.net.VpnService.prepare(c) == null) {
                    FastVpn.start(c);
                }
            } catch (RuntimeException ignored) {
                // the Home card shows it as off; one tap there starts it
            }
        }
    }
}
