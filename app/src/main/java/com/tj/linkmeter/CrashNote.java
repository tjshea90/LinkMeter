package com.tj.linkmeter;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Why the app stopped, so that "the phone stopped answering" is no longer a guess. Two sources:
 * - an uncaught exception on any thread (written to a file just before the process dies: the thread and the top of the stack);
 * - Android's own record of how the last process ended (ApplicationExitInfo: crash, killed for memory, frozen, stopped by the user,
 *   killed by the battery manager ...), which also covers kills that no code of ours sees.
 * The phone sends {@link #text} with its status and the tablet shows it; the phone's own screen can show it too.
 */
final class CrashNote {
    private static final String FILE = "last-crash.txt";
    private static volatile boolean installed;

    private CrashNote() {}

    /** Once per process: remember an uncaught exception, then let Android's own handler end the process as before. */
    static void install(Context c) {
        if (installed) {
            return;
        }
        installed = true;
        final File f = new File(c.getApplicationContext().getFilesDir(), FILE);
        final Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                String st = sw.toString();
                if (st.length() > 1800) {
                    st = st.substring(0, 1800);
                }
                String s = stamp(System.currentTimeMillis()) + " thread " + t.getName() + ":\n" + st;
                try (FileOutputStream o = new FileOutputStream(f)) {
                    o.write(s.getBytes(StandardCharsets.UTF_8));
                }
            } catch (IOException | RuntimeException ignored) {
                // nothing more can be done while dying
            }
            if (old != null) {
                old.uncaughtException(t, e);
            }
        });
    }

    private static String stamp(long ms) {
        return new SimpleDateFormat("MMM d, h:mm a", Locale.US).format(new Date(ms));
    }

    /** The saved uncaught exception ("" when none). */
    static String lastException(Context c) {
        File f = new File(c.getApplicationContext().getFilesDir(), FILE);
        if (!f.isFile() || f.length() == 0 || f.length() > 8192) {
            return "";
        }
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int n = 0;
            while (n < b.length) {
                int k = in.read(b, n, b.length - n);
                if (k < 0) {
                    break;
                }
                n += k;
            }
            return new String(b, 0, n, StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return "";
        }
    }

    /** How the last earlier process of this app ended, as Android recorded it ("" when it says nothing useful). */
    static String lastExit(Context c) {
        if (Build.VERSION.SDK_INT < 30) {
            return ""; // the tablet (Android 10) has no such record
        }
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            List<ApplicationExitInfo> l = am.getHistoricalProcessExitReasons(c.getPackageName(), 0, 4);
            for (ApplicationExitInfo i : l) {
                if (i.getProcessName() != null && !i.getProcessName().equals(c.getPackageName())) {
                    continue; // a helper process of ours: only the app itself matters here
                }
                String d = i.getDescription();
                return stamp(i.getTimestamp()) + ": " + reason(i.getReason()) + (d == null || d.isEmpty() ? "" : " (" + d + ")");
            }
        } catch (RuntimeException ignored) {
            // an Android that does not keep it
        }
        return "";
    }

    private static String reason(int r) {
        switch (r) {
            case ApplicationExitInfo.REASON_CRASH:
                return "crashed (an error in the app)";
            case ApplicationExitInfo.REASON_CRASH_NATIVE:
                return "crashed (native)";
            case ApplicationExitInfo.REASON_ANR:
                return "did not answer (ANR)";
            case ApplicationExitInfo.REASON_LOW_MEMORY:
                return "killed for memory";
            case ApplicationExitInfo.REASON_USER_REQUESTED:
                return "stopped by the user";
            case ApplicationExitInfo.REASON_USER_STOPPED:
                return "force-stopped by the user";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE:
                return "killed for using too much";
            case ApplicationExitInfo.REASON_FREEZER:
                return "frozen by Android";
            case ApplicationExitInfo.REASON_PERMISSION_CHANGE:
                return "ended by a permission change";
            case ApplicationExitInfo.REASON_DEPENDENCY_DIED:
                return "ended because something it needs died";
            case ApplicationExitInfo.REASON_SIGNALED:
                return "killed by a signal";
            case ApplicationExitInfo.REASON_EXIT_SELF:
                return "exited by itself";
            case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE:
                return "failed to start";
            default:
                return "ended (reason " + r + ")";
        }
    }

    /** One text for the status: the exit record, and the error that went with it when it was a crash. */
    static String text(Context c) {
        String t = cached;
        if (t == null) {
            t = build(c); // both sources only change when the process ends, so once per process is enough
            cached = t;
        }
        return t;
    }

    private static volatile String cached;

    private static String build(Context c) {
        String exit = lastExit(c);
        String ex = lastException(c);
        if (exit.isEmpty() && ex.isEmpty()) {
            return "";
        }
        StringBuilder s = new StringBuilder();
        if (!exit.isEmpty()) {
            s.append("Last time the app ended: ").append(exit);
        }
        if (!ex.isEmpty() && (exit.isEmpty() || exit.contains("crash"))) {
            if (s.length() > 0) {
                s.append('\n');
            }
            s.append("Last error: ").append(ex.length() > 700 ? ex.substring(0, 700) : ex);
        }
        return s.toString();
    }
}
