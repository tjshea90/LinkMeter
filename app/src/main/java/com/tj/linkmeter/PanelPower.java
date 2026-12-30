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
 * Runs in the shell helper (app_process, see ShellMain, commands "panel on|off" and "panel-hold"): switches only the phone's display PANEL
 * off or on while the phone itself stays awake, so what runs on the phone (the shared screen, an app on a display of its own) keeps
 * running. This is the way scrcpy's "turn screen off" works (read from scrcpy's Device.setDisplayPower, SurfaceControl, DisplayControl,
 * Controller and CleanUp):
 * - every physical display gets SurfaceControl.setDisplayPowerMode (a foldable has two); Android 10 and later list them
 *   (getPhysicalDisplayIds + getPhysicalDisplayToken, on Android 14 and later in DisplayControl when SurfaceControl no longer has them),
 *   older Android has the one built-in display; a Honor phone on Android 14 is given the built-in display only (scrcpy's workaround);
 * - Android 14 and later keep the display tokens in the system server's classes: a class loader is made over SYSTEMSERVERCLASSPATH with
 *   com.android.internal.os.ClassLoaderFactory and libandroid_servers is loaded for DisplayControl;
 * - Android 15's own "requestDisplayPower" is NOT used (scrcpy found it does not work as expected);
 * - "panel-hold" is scrcpy's CleanUp idea: the helper keeps running with its input open, and when the input ends (the app was killed, the
 *   phone lost Shizuku, anything) or says "on", it switches the panel back on. It also does that when it is terminated.
 * Last resort when SurfaceControl will not do: the system's own "cmd display power-off|power-on 0" (Android 14 and later).
 * Not tried on a real phone when written; every failure is described in the answer so the tablet can show it.
 */
final class PanelPower {
    private static final int MODE_OFF = 0;
    private static final int MODE_NORMAL = 2;

    private PanelPower() {}

    /**
     * Switches the panel back ON, but only if Android has the display on (see {@link GuardRules#panelMayBeSwitchedOn}). A phone that went to
     * sleep while the panel was held off must stay dark: lighting it from here would leave it lit all night, since Android thinks it is off.
     */
    static String on() {
        int st = displayState();
        if (!GuardRules.panelMayBeSwitchedOn(st)) {
            return "OK left as it is (the phone's screen is off: display state " + st + ")";
        }
        return set(true);
    }

    /** The display's state as Android believes it (Display.STATE_*), or 0 when it cannot be read. */
    @SuppressLint("PrivateApi")
    private static int displayState() {
        try {
            Class<?> g = Class.forName("android.hardware.display.DisplayManagerGlobal");
            Object inst = g.getMethod("getInstance").invoke(null);
            Object info = g.getMethod("getDisplayInfo", int.class).invoke(inst, 0);
            return info.getClass().getField("state").getInt(info);
        } catch (Throwable t) {
            return 0;
        }
    }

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

    /**
     * The helper that keeps the panel off: says "OK ..." (or "ERR ...") once, then waits. "on" or the end of its input switches the panel
     * on again and ends it; "off" switches it off again (a power key press can turn it on).
     */
    static String hold() {
        final String first = set(false);
        System.out.println(first);
        System.out.flush();
        if (!first.startsWith("OK")) {
            return first;
        }
        final Thread hook = new Thread(PanelPower::on); // for a helper that is ended from outside
        Runtime.getRuntime().addShutdownHook(hook);
        try {
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(System.in));
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.equals("on")) {
                    break;
                }
                if (line.equals("off")) {
                    set(false);
                }
            }
        } catch (java.io.IOException ignored) {
            // the input is gone: same as the end of it
        }
        String last = on().replaceFirst("^OK", "OK restored:");
        try {
            // round 76 (F7): the panel is on. System.exit holds the lock that the hook needs to load the library again: the helper hung there, and
            // whoever had it switch the panel on waited up to 6 s for its end
            Runtime.getRuntime().removeShutdownHook(hook);
        } catch (IllegalStateException ignored) {
            // it is being ended already: the hook runs
        }
        return last;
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

    private static boolean has(Class<?> c, String name, Class<?>... args) {
        try {
            c.getMethod(name, args);
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    private static List<IBinder> tokens(Class<?> sc) throws Exception {
        boolean multi = Build.VERSION.SDK_INT >= 29;
        if (multi && Build.VERSION.SDK_INT >= 34 && "honor".equalsIgnoreCase(Build.BRAND) && has(sc, "getInternalDisplayToken")) {
            multi = false; // scrcpy: the list of displays misbehaves on a Honor with Android 14
        }
        List<IBinder> out = new ArrayList<>();
        Throwable last = null;
        if (multi) {
            // Android 14 moved the display list from SurfaceControl to DisplayControl
            Class<?> holder = sc;
            if (Build.VERSION.SDK_INT >= 34 && !has(sc, "getPhysicalDisplayIds")) {
                holder = displayControl();
            }
            try {
                long[] ids = (long[]) holder.getMethod("getPhysicalDisplayIds").invoke(null);
                Method tok = holder.getMethod("getPhysicalDisplayToken", long.class);
                for (long id : ids) {
                    IBinder t = (IBinder) tok.invoke(null, Long.valueOf(id));
                    if (t != null) {
                        out.add(t);
                    }
                }
            } catch (Throwable t) {
                last = t;
            }
        }
        if (out.isEmpty()) {
            // the one built-in display (older Android, or the display list gave nothing)
            try {
                IBinder t = Build.VERSION.SDK_INT < 29 ? (IBinder) sc.getMethod("getBuiltInDisplay", int.class).invoke(null, 0)
                        : (IBinder) sc.getMethod("getInternalDisplayToken").invoke(null);
                if (t != null) {
                    out.add(t);
                }
            } catch (Throwable t) {
                last = last == null ? t : last;
            }
        }
        if (out.isEmpty() && last != null) {
            throw last instanceof Exception ? (Exception) last : new IllegalStateException(describe(last));
        }
        return out;
    }

    /** Android 14 and later keep the display tokens in a class of the system server (the way scrcpy gets at them). */
    @SuppressLint("BlockedPrivateApi") // runs in the shell helper, where hidden-API checks do not apply
    private static Class<?> displayControl() throws Exception {
        Throwable first = null;
        String[][] tries = {{"com.android.internal.os.ClassLoaderFactory", System.getenv("SYSTEMSERVERCLASSPATH")},
            {"android.app.ClassLoaderFactory", "/system/framework/services.jar"}};
        for (String[] t : tries) {
            try {
                if (t[1] == null || t[1].isEmpty()) {
                    continue;
                }
                Class<?> factory = Class.forName(t[0]);
                Method create = factory.getDeclaredMethod("createClassLoader", String.class, String.class, String.class, ClassLoader.class,
                        int.class, boolean.class, String.class);
                create.setAccessible(true);
                ClassLoader loader = (ClassLoader) create.invoke(null, t[1], null, null, ClassLoader.getSystemClassLoader(), 0, true, null);
                Class<?> dc = loader.loadClass("com.android.server.display.DisplayControl");
                Method load = Runtime.class.getDeclaredMethod("loadLibrary0", Class.class, String.class);
                load.setAccessible(true);
                load.invoke(Runtime.getRuntime(), dc, "android_servers");
                return dc;
            } catch (Throwable e) {
                first = first == null ? e : first;
            }
        }
        throw first instanceof Exception ? (Exception) first : new IllegalStateException("DisplayControl not found");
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
