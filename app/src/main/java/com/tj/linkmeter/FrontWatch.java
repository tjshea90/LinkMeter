package com.tj.linkmeter;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Phone, as the shell user (round 77, docs/OWN_SCREEN_R77.md): is an app that stays on the phone's own screen (RealScreenRules: Novig,
 * Polymarket, ProphetX, Kalshi and the user's own words) in front there? Used in two places, each only while the phone's screen is shared:
 *   - inside the built-in engine's helper (ScreenEncoder, mirror only): such an app comes to the front, and the mirror display goes at once;
 *   - as a small helper of its own ("own-watch") while the plain screen recorder shows such an app: it says when the app was left.
 *
 * Android says when the apps in front change (its list of listeners for that, the one its own launcher uses), and only then one question is
 * asked, and three times more until it has settled. Nothing runs on a clock after that, so a shared screen on which nothing is opened costs
 * nothing more than before. An Android that does not take the listener is asked once a second instead.
 */
final class FrontWatch {
    /** An app counts as left when none of them was in front for this long: a sign-in code fetched from the mail app is no leaving. */
    static final long GONE_MS = 30_000;
    private static final long ASK_MS = 1000;
    /** Android reports an app's start in several steps: between two looks at least this much. */
    private static final long GAP_MS = 50;
    /**
     * And it says so before it is done: an app that is being left can still be seen for a moment after Android's last word (found on the
     * simulated phone: the app then counted as in front for good). So it is looked at again this long after that word.
     */
    private static final long[] SETTLE_MS = {300, 1000, 2500};
    /** While such an app is in front ("own-watch" only) it is looked at this often in any case. */
    private static final long IN_FRONT_MS = 5000;

    private final Context ctx;
    private final String words;
    private final Object lock = new Object();
    private boolean changed;
    private long lastWord = SystemClock.elapsedRealtime();
    private boolean looked;
    private boolean found;
    /** Android tells; else it is asked every {@link #ASK_MS}. */
    private boolean told;
    /** Whether a package is on the list: its name is read once. Used by the watching thread only. */
    private final Map<String, Boolean> known = new HashMap<>();

    private FrontWatch(Context ctx, String words) {
        this.ctx = ctx;
        this.words = words;
    }

    /** Watches on a thread of its own until one of the apps is in front, runs {@code came} then, and ends. */
    static FrontWatch until(Context ctx, String words, Runnable came) {
        final FrontWatch w = new FrontWatch(ctx, words);
        Thread t = new Thread(() -> {
            w.listen();
            while (true) {
                boolean f = w.look();
                synchronized (w.lock) {
                    w.looked = true;
                    w.found = f;
                    w.lock.notifyAll();
                }
                if (f) {
                    came.run();
                    return;
                }
                w.await(0);
            }
        }, "linkmeter-front");
        t.setDaemon(true);
        t.start();
        return w;
    }

    /** What the first look said; false when it takes longer than that (the watching goes on). */
    boolean found(long ms) {
        long end = SystemClock.elapsedRealtime() + ms;
        synchronized (lock) {
            long left;
            while (!looked && (left = end - SystemClock.elapsedRealtime()) > 0) {
                try {
                    lock.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return found;
        }
    }

    /** What "own-watch" prints once, when it first sees one of the apps in front. */
    static final String IN_FRONT = "in front";

    /** "own-watch WORDS": returns when none of the apps has been in front for {@link #GONE_MS}. The end of the input ends the process. */
    static String untilLeft(String words) throws Exception {
        Thread in = new Thread(() -> {
            try {
                while (System.in.read() >= 0) {
                    // nothing is ever sent
                }
            } catch (java.io.IOException ignored) {
                // the phone app is gone
            }
            System.exit(0);
        }, "linkmeter-front-in");
        in.setDaemon(true);
        in.start();
        FrontWatch w = new FrontWatch(ShellMain.shellContext(), words);
        w.listen();
        long gone = 0;
        boolean said = false;
        while (true) {
            long now = SystemClock.elapsedRealtime();
            if (w.look()) {
                gone = 0;
                if (!said) {
                    said = true;
                    System.out.println(IN_FRONT);
                    System.out.flush();
                }
            } else if (gone == 0) {
                gone = now;
            } else if (now - gone >= GONE_MS) {
                return "OK left";
            }
            w.await(gone == 0 ? IN_FRONT_MS : Math.max(1, gone + GONE_MS - now));
        }
    }

    /** Sleeps until Android says that something changed or the next look is due, at most ms (0: for as long as it takes). */
    private void await(long ms) {
        long before = SystemClock.elapsedRealtime();
        SystemClock.sleep(GAP_MS);
        synchronized (lock) {
            if (!changed) {
                long wait = ms;
                if (!told) {
                    wait = ms == 0 ? ASK_MS : Math.min(ms, ASK_MS);
                } else {
                    for (long s : SETTLE_MS) {
                        if (lastWord + s > before) { // the first of them that the look just made did not cover
                            long left = Math.max(1, lastWord + s - SystemClock.elapsedRealtime());
                            wait = ms == 0 ? left : Math.min(ms, left);
                            break;
                        }
                    }
                }
                try {
                    lock.wait(wait);
                } catch (InterruptedException ignored) {
                    // looks again
                }
            }
            changed = false;
        }
    }

    /**
     * Asks Android to say when its tasks change. What it says is not read (that differs from one Android to the next): any word from it
     * means "look again". So the receiving end is a plain Binder, without the hidden class that an app cannot be built against.
     */
    private void listen() {
        try {
            final Binder ear = new Binder() {
                @Override
                protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws android.os.RemoteException {
                    if (code >= IBinder.FIRST_CALL_TRANSACTION && code <= IBinder.LAST_CALL_TRANSACTION) {
                        synchronized (lock) {
                            changed = true;
                            lastWord = SystemClock.elapsedRealtime();
                            lock.notifyAll();
                        }
                        return true;
                    }
                    return super.onTransact(code, data, reply, flags);
                }
            };
            Object service = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "activity_task");
            Object tasks = Class.forName("android.app.IActivityTaskManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, service);
            Object listener = Class.forName("android.app.ITaskStackListener$Stub").getMethod("asInterface", IBinder.class).invoke(null, ear);
            tasks.getClass().getMethod("registerTaskStackListener", Class.forName("android.app.ITaskStackListener")).invoke(tasks, listener);
            told = true;
        } catch (Throwable t) {
            System.err.println("the apps in front are asked for every second: " + t);
        }
    }

    /**
     * One look. In front is what can be seen on the phone's own screen (two apps side by side are two), and the app on top there when Android
     * calls none visible (behind the lock screen). An app's screen inside another app's task, and the other way round, count as well.
     */
    @SuppressWarnings("deprecation") // the shell user gets every task from it
    private boolean look() {
        try {
            List<ActivityManager.RunningTaskInfo> tasks = ((ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE)).getRunningTasks(10);
            boolean top = true;
            for (ActivityManager.RunningTaskInfo t : tasks) {
                if (field(t, "displayId", 0) != 0) {
                    continue;
                }
                if ((top || field(t, "isVisible", 0) == 1) && (listed(t.topActivity) || listed(t.baseActivity))) {
                    return true;
                }
                top = false;
            }
        } catch (RuntimeException e) {
            System.err.println("the apps in front are not known: " + e);
        }
        return false;
    }

    /** A hidden number or yes/no (1, 0) of a task; otherwise when this Android has no such field. */
    private static int field(Object o, String name, int otherwise) {
        try {
            Object v = o.getClass().getField(name).get(o);
            return v instanceof Boolean ? ((Boolean) v ? 1 : 0) : (Integer) v;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return otherwise;
        }
    }

    private boolean listed(ComponentName c) {
        if (c == null) {
            return false;
        }
        String pkg = c.getPackageName();
        Boolean is = known.get(pkg);
        if (is == null) {
            is = RealScreenRules.stays(pkg, null, words) || RealScreenRules.stays(null, label(pkg), words);
            known.put(pkg, is);
        }
        return is;
    }

    private String label(String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Exception e) {
            return "";
        }
    }
}
