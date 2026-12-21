package com.tj.linkmeter;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import rikka.shizuku.Shizuku;

/**
 * Phone only. Runs shell commands as the "shell" user through Shizuku, which is
 * what lets the app do things a normal app cannot (airplane mode, power off,
 * network type, system settings). Nothing here runs unless the tablet asks.
 */
final class Priv {
    static final int OFF = 0;      // Shizuku is not running
    static final int NO_PERM = 1;  // Shizuku is running, this app is not allowed yet
    static final int READY = 2;

    private static final Pattern RC = Pattern.compile("\\[rc=(\\d+)]\\s*$");

    private Priv() {}

    static final class Result {
        int rc = -1;
        String out = "";
        boolean timedOut;

        boolean ok() {
            return rc == 0 && !timedOut;
        }
    }

    static int state() {
        try {
            if (!Shizuku.pingBinder()) {
                return OFF;
            }
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
                    ? READY : NO_PERM;
        } catch (Throwable t) {
            return OFF;
        }
    }

    /** The version name of the installed Shizuku app, "" when it has none, null when it is not installed (or this app may not see it). */
    static String managerVersionName(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(ShizukuRules.PACKAGE, 0);
            return pi.versionName == null ? "" : pi.versionName;
        } catch (Throwable notInstalled) {
            return null;
        }
    }

    /** What the Probe prints about Shizuku (ShizukuRules.describe): the app's version, the server's, the user it runs as. No IDs. Never throws. */
    static String facts(Context c) {
        String vn = managerVersionName(c);
        long code = 0;
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(ShizukuRules.PACKAGE, 0);
            code = pi.getLongVersionCode();
        } catch (Throwable ignored) {
            // not installed: the line says so
        }
        boolean binder = false;
        int version = -1;
        int patch = -1;
        int uid = -1;
        String context = null;
        try {
            binder = Shizuku.pingBinder();
            if (binder) {
                version = Shizuku.getVersion();
                uid = Shizuku.getUid();
                try {
                    patch = Shizuku.getServerPatchVersion();
                } catch (Throwable older) {
                    // a server that is too old to say
                }
                try {
                    context = Shizuku.getSELinuxContext();
                } catch (Throwable older) {
                    // the same
                }
            }
        } catch (Throwable t) {
            // the server went away between the questions: what was read stays, the rest says "not reached"
        }
        return ShizukuRules.describe(Build.VERSION.SDK_INT, "", vn, code, binder, version, patch, uid, context);
    }

    static boolean ready() {
        return state() == READY;
    }

    static String stateText(int s) {
        switch (s) {
            case READY:
                return "Shizuku is ready";
            case NO_PERM:
                return "Shizuku is running but LinkMeter is not allowed yet";
            default:
                return "Shizuku is not running";
        }
    }

    /** Shows Shizuku's own permission prompt. Must be called from the app screen. */
    static void requestPermission(int code) {
        try {
            Shizuku.requestPermission(code);
        } catch (Throwable ignored) {
            // Shizuku not running: the screen already says so.
        }
    }

    /** Runs one shell command line. Output includes errors. Blocks up to timeoutSec. */
    static Result run(String cmd, int timeoutSec) throws IOException {
        if (state() != READY) {
            throw new IOException(stateText(state()));
        }
        final Process p = start(new String[] {"sh", "-c", "(" + cmd + ") 2>&1; echo \"[rc=$?]\""});
        final ByteArrayOutputStream bo = new ByteArrayOutputStream();
        Thread t = new Thread(() -> {
            try (InputStream in = p.getInputStream()) {
                byte[] buf = new byte[2048];
                int r;
                while ((r = in.read(buf)) > 0) {
                    synchronized (bo) {
                        if (bo.size() < 200000) {
                            bo.write(buf, 0, r);
                        }
                    }
                }
            } catch (IOException | RuntimeException ignored) {
                // process ended or was destroyed. RuntimeException too (round 55): Shizuku's process turns a dead binder into one (its
                // getInputStream, when Shizuku stopped just after the command started), and one that escaped this thread would end the
                // whole phone app; the caller then sees an empty answer without "[rc=0]", i.e. a command that did not work
            }
        }, "linkmeter-priv-read");
        t.start();
        try {
            t.join(timeoutSec * 1000L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        Result res = new Result();
        if (t.isAlive()) {
            res.timedOut = true;
            destroy(p); // round 57: also lets Shizuku's list forget it
        } else {
            release(p); // round 57 (S4): the command is over (its output was read to the end and closed)
        }
        String out;
        synchronized (bo) {
            out = bo.toString("UTF-8");
        }
        Matcher m = RC.matcher(out);
        if (m.find()) {
            try {
                res.rc = Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
                res.rc = -1;
            }
            out = out.substring(0, m.start());
        }
        res.out = out.trim();
        return res;
    }

    /**
     * Round 57: stops a process without ever throwing. Shizuku's process turns a dead binder into a RuntimeException in destroy(), and once
     * the Shizuku server has died its death handler clears the process's binder, so every later destroy() throws (a NullPointerException).
     * A destroy() that threw on a watcher thread ended the whole phone app, and one that threw while a field was being cleared left the
     * field set for good (the touch helper then never started again until the app restarted).
     */
    static void destroy(Process p) {
        if (p == null) {
            return;
        }
        try {
            p.destroy();
        } catch (RuntimeException ignored) {
            // gone already: nothing is left to stop
        }
        try {
            p.getInputStream().close(); // round 57 (S5): its read end of the pipe (a file descriptor of this app) goes with it
        } catch (IOException | RuntimeException ignored) {
            // closed already, or Shizuku is gone (and with it the pipe)
        }
        release(p);
    }

    /** Round 57 (S4): Shizuku's own list of every process it ever made (a library field, kept from R8 by proguard-rules.pro). */
    private static volatile java.util.Set<?> shizukuCache;
    private static volatile boolean shizukuCacheLooked;

    /**
     * Round 57 (S4, S5): lets Shizuku's library forget a process that is over. Its ShizukuRemoteProcess puts every process in a static
     * set when it is made and takes it out only when the Shizuku server dies (read in the library's source and with javap), so every
     * command the phone ever ran kept its object, its binder proxy and, where nothing closed it, the
     * read end of its output pipe, for as long as Shizuku ran: one per picture in the Screen tab's pictures mode (about 3,000 an hour),
     * plus every status command, all day. (The Shizuku server keeps a small record of its own per process until
     * LinkMeter's phone app or Shizuku restarts; that half is Shizuku's and is not changed here.) Only for a process that has ended or was stopped. If the field cannot be found (another Shizuku
     * version) nothing happens, as before.
     */
    static void release(Process p) {
        if (p == null) {
            return;
        }
        try {
            java.util.Set<?> set = shizukuCache;
            if (set == null && !shizukuCacheLooked) {
                shizukuCacheLooked = true;
                java.lang.reflect.Field f = Class.forName("rikka.shizuku.ShizukuRemoteProcess").getDeclaredField("CACHE");
                f.setAccessible(true);
                Object v = f.get(null);
                if (v instanceof java.util.Set) {
                    set = (java.util.Set<?>) v;
                    shizukuCache = set;
                }
            }
            if (set != null) {
                set.remove(p);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // not this library version: the process stays in its list, as before round 57
        }
    }

    /**
     * Is this process still running? Process.isAlive() asks exitValue() and reads "has not exited" as a IllegalThreadStateException;
     * a Shizuku process carries that answer over Binder, which turns it into a plain IllegalArgumentException ("process hasn't exited"):
     * that means RUNNING here, not a failure. Any other error (the binder is dead) means it is gone.
     */
    static boolean alive(Process p) {
        if (p == null) {
            return false;
        }
        try {
            p.exitValue();
            return false;
        } catch (IllegalArgumentException e) { // includes IllegalThreadStateException
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Starts a long-running shell command and returns it. The caller must destroy the process. */
    static Process spawn(String shellCmd) throws IOException {
        if (state() != READY) {
            throw new IOException(stateText(state()));
        }
        return start(new String[] {"sh", "-c", shellCmd});
    }

    /** Shizuku's newProcess, looked up once (round 35, LM-12: every command listed all of Shizuku's methods again). */
    private static volatile Method newProcess;

    /** Shizuku keeps newProcess private in current versions, so it is called by reflection. */
    private static Process start(String[] cmd) throws IOException {
        try {
            Method found = newProcess;
            if (found == null) {
                for (Method m : Shizuku.class.getDeclaredMethods()) {
                    if (m.getName().equals("newProcess") && m.getParameterTypes().length == 3) {
                        found = m;
                        break;
                    }
                }
                if (found == null) {
                    throw new NoSuchMethodException("Shizuku.newProcess(cmd, env, dir)");
                }
                found.setAccessible(true);
                newProcess = found;
            }
            return (Process) found.invoke(null, cmd, null, null);
        } catch (ReflectiveOperationException e) {
            throw new IOException("Shizuku could not start the command: " + e);
        }
    }
}
