package com.tj.linkmeter;

import android.annotation.SuppressLint;
import android.os.Build;
import android.os.IBinder;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs in the shell helper (app_process, see ShellMain, command "panel on|off"): switches only the phone's display PANEL off or on while
 * the phone itself stays awake, so an app on a display of its own keeps running. This is the way scrcpy's "turn screen off" works.
 * Two ways, the first that works wins, and the answer says which one it was:
 * 1. SurfaceControl.setDisplayPowerMode on every physical display (the display tokens come from DisplayControl on Android 14 and later,
 *    from SurfaceControl before);
 * 2. the system's own shell command "cmd display power-off 0" / "power-on 0" (Android 14 and later).
 * Not tried on a real phone when written; every failure is described in the answer so the tablet can show it.
 */
final class PanelPower {
    private static final int MODE_OFF = 0;
    private static final int MODE_NORMAL = 2;

    private PanelPower() {}

    /** "OK how" or "ERR why". */
    static String set(boolean on) {
        StringBuilder why = new StringBuilder();
        try {
            int n = viaSurfaceControl(on);
            return "OK surface control, " + n + " display" + (n == 1 ? "" : "s");
        } catch (Throwable t) {
            why.append("surface control: ").append(describe(t));
        }
        try {
            String out = viaCommand(on);
            if (out == null) {
                return "OK display command";
            }
            why.append("; display command: ").append(out);
        } catch (Throwable t) {
            why.append("; display command: ").append(describe(t));
        }
        return "ERR " + why;
    }

    private static String describe(Throwable t) {
        Throwable x = t;
        while (x.getCause() != null && x.getCause() != x) {
            x = x.getCause();
        }
        String m = x.getClass().getSimpleName() + (x.getMessage() == null ? "" : " " + x.getMessage());
        return m.length() > 160 ? m.substring(0, 160) : m;
    }

    private static int viaSurfaceControl(boolean on) throws Exception {
        Class<?> sc = Class.forName("android.view.SurfaceControl");
        Method setMode = sc.getMethod("setDisplayPowerMode", IBinder.class, int.class);
        List<IBinder> tokens = tokens(sc);
        if (tokens.isEmpty()) {
            throw new IllegalStateException("no display token");
        }
        for (IBinder t : tokens) {
            setMode.invoke(null, t, Integer.valueOf(on ? MODE_NORMAL : MODE_OFF));
        }
        return tokens.size();
    }

    private static List<IBinder> tokens(Class<?> sc) throws Exception {
        List<Class<?>> holders = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                holders.add(displayControl());
            } catch (Throwable ignored) {
                // fall back to SurfaceControl itself
            }
        }
        holders.add(sc);
        Throwable last = null;
        for (Class<?> h : holders) {
            try {
                long[] ids = (long[]) h.getMethod("getPhysicalDisplayIds").invoke(null);
                Method tok = h.getMethod("getPhysicalDisplayToken", long.class);
                List<IBinder> out = new ArrayList<>();
                for (long id : ids) {
                    IBinder t = (IBinder) tok.invoke(null, Long.valueOf(id));
                    if (t != null) {
                        out.add(t);
                    }
                }
                if (!out.isEmpty()) {
                    return out;
                }
            } catch (Throwable t) {
                last = t;
            }
            try {
                IBinder t = (IBinder) h.getMethod("getInternalDisplayToken").invoke(null);
                if (t != null) {
                    List<IBinder> out = new ArrayList<>();
                    out.add(t);
                    return out;
                }
            } catch (Throwable t) {
                last = t;
            }
        }
        throw last instanceof Exception ? (Exception) last : new IllegalStateException("no display token");
    }

    /** Android 14 and later keep the display tokens in a class of the system server's jar (the way scrcpy gets at them). */
    @SuppressLint("BlockedPrivateApi") // runs in the shell helper, where hidden-API checks do not apply
    private static Class<?> displayControl() throws Exception {
        Class<?> factory = Class.forName("android.app.ClassLoaderFactory");
        Method create = factory.getDeclaredMethod("createClassLoader", String.class, String.class, String.class, ClassLoader.class,
                int.class, boolean.class, String.class);
        create.setAccessible(true);
        ClassLoader loader = (ClassLoader) create.invoke(null, "/system/framework/services.jar", null, null,
                ClassLoader.getSystemClassLoader(), 0, true, null);
        Class<?> dc = loader.loadClass("com.android.server.display.DisplayControl");
        Method load = Runtime.class.getDeclaredMethod("loadLibrary0", Class.class, String.class);
        load.setAccessible(true);
        load.invoke(Runtime.getRuntime(), dc, "android_servers");
        return dc;
    }

    /** null = it worked; else what the command said. */
    private static String viaCommand(boolean on) throws Exception {
        Process p = new ProcessBuilder("cmd", "display", on ? "power-on" : "power-off", "0").redirectErrorStream(true).start();
        StringBuilder out = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null && out.length() < 200) {
                out.append(line).append(' ');
            }
        }
        if (!p.waitFor(10, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            return "no answer in 10 seconds";
        }
        String s = out.toString().trim();
        boolean bad = p.exitValue() != 0 || s.toLowerCase().contains("unknown") || s.toLowerCase().contains("exception")
                || s.toLowerCase().contains("error");
        return bad ? (s.isEmpty() ? "exit " + p.exitValue() : s) : null;
    }
}
