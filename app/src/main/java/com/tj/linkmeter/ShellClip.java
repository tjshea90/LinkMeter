package com.tj.linkmeter;

import android.content.ClipData;
import android.content.ClipDescription;
import android.net.Uri;
import android.os.IBinder;
import android.os.Parcel;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Locale;

/**
 * NOT part of the normal app: the phone's clipboard as the shell helper (ShellMain "inject", uid 2000) sees it. Round 50, the shared
 * copy and paste (docs/CLIPBOARD.md).
 *
 * Why the shell helper: since Android 10 an app may read the clipboard only while it has the focus or is the keyboard, and LinkMeter on
 * the phone has neither while the tablet shows a phone app. Android's own Shell package holds READ_CLIPBOARD_IN_BACKGROUND ("Shell can
 * access the clipboard for testing purposes", ClipboardService.clipboardAccessAllowed), so this process may read and watch it whatever
 * has the focus. It talks to the clipboard service's binder directly (IClipboard) in the name of com.android.shell, NOT through
 * ClipboardManager: Samsung's ClipboardManager goes through its own SemClipboardManager first, which fails for the shell user (scrcpy
 * issue 6224, "Given calling package android does not match caller's uid 2000"). The methods are found by name and their arguments filled
 * by type, so the Android 10 to 16 shapes (with or without the attribution tag and the device id) all work without a list of versions.
 *
 * What Android does that this cannot change: a locked phone reads as empty (ClipboardService gives nothing while the device is locked),
 * and Android may show its "Shell pasted from your clipboard" message once for each new copy that this reads (the Shell package is not
 * among those that skip it).
 */
final class ShellClip {
    private static final String PKG = "com.android.shell";
    private static final String LISTENER = "android.content.IOnPrimaryClipChangedListener";

    private final Object svc;
    private final Method get;
    private final Method set;
    private final Method addListener;
    /** The text this helper put there itself (the tablet's), until the change it causes has been seen. Guarded by this. */
    private String lastSet;
    private volatile boolean watching;
    /** One read at a time after a change; a change during a read gives one more read, never a pile. */
    private final Object readLock = new Object();
    private boolean readQueued;
    private boolean reading;

    ShellClip() throws Exception {
        IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "clipboard");
        if (b == null) {
            throw new IllegalStateException("this phone has no clipboard service");
        }
        svc = Class.forName("android.content.IClipboard$Stub").getMethod("asInterface", IBinder.class).invoke(null, b);
        get = pick("getPrimaryClip");
        set = pick("setPrimaryClip");
        addListener = pick("addPrimaryClipChangedListener");
        if (get == null || set == null) {
            throw new NoSuchMethodException("this phone's clipboard service has no usable getPrimaryClip/setPrimaryClip");
        }
    }

    /** The method with this name whose every argument this class can fill (see args); the one with the most arguments if several. */
    private Method pick(String name) {
        Method best = null;
        for (Method m : svc.getClass().getMethods()) {
            if (!m.getName().equals(name) || args(m, null, null) == null) {
                continue;
            }
            if (best == null || m.getParameterTypes().length > best.getParameterTypes().length) {
                best = m;
            }
        }
        return best;
    }

    /**
     * The arguments for a clipboard call: the clip, the listener, the calling package (the first String; any later String is the
     * attribution tag or similar: null), the user (the first int), the device (any later int: 0, Android's default device, the one a
     * display made by LinkMeter belongs to). Null when a parameter is of any other type.
     */
    private static Object[] args(Method m, ClipData clip, Object listener) {
        Class<?>[] p = m.getParameterTypes();
        Object[] a = new Object[p.length];
        boolean pkg = false;
        boolean user = false;
        for (int i = 0; i < p.length; i++) {
            if (p[i] == ClipData.class) {
                a[i] = clip;
            } else if (p[i].getName().equals(LISTENER)) {
                a[i] = listener;
            } else if (p[i] == String.class) {
                a[i] = pkg ? null : PKG;
                pkg = true;
            } else if (p[i] == int.class) {
                a[i] = Integer.valueOf(user ? 0 : android.os.Process.myUid() / 100000);
                user = true;
            } else {
                return null;
            }
        }
        return pkg ? a : null; // a call without the package would be made in nobody's name
    }

    /** The helper's CLIP line for what is on the phone's clipboard now (ClipRules.helperLine). */
    String readLine() throws Exception {
        ClipData cd = (ClipData) get.invoke(svc, args(get, null, null));
        return ClipRules.helperLine(text(cd), sensitive(cd));
    }

    /** The text of a clip: its first item's text, or a web, mail or phone address kept as a link. Null for anything else (a picture). */
    private static CharSequence text(ClipData cd) {
        if (cd == null || cd.getItemCount() == 0) {
            return null;
        }
        ClipData.Item it = cd.getItemAt(0);
        CharSequence t = it.getText();
        if (t != null && t.length() > 0) {
            return t;
        }
        Uri u = it.getUri();
        if (u != null && u.getScheme() != null) {
            String s = u.getScheme().toLowerCase(Locale.US);
            if (s.equals("http") || s.equals("https") || s.equals("mailto") || s.equals("tel")) {
                return u.toString();
            }
        }
        return null;
    }

    /** Android 13 and newer: the copying app marked it sensitive (ClipDescription.EXTRA_IS_SENSITIVE). */
    private static boolean sensitive(ClipData cd) {
        try {
            ClipDescription d = cd == null ? null : cd.getDescription();
            android.os.PersistableBundle x = d == null ? null : d.getExtras();
            return x != null && (x.getBoolean("android.content.extra.IS_SENSITIVE"));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Puts text on the phone's clipboard; "CLIPSET OK" or "CLIPSET ERR why". */
    String setLine(String b64) {
        String text = ClipRules.decode(b64);
        if (text == null || text.isEmpty() || text.length() > ClipRules.MAX_CHARS) {
            return "CLIPSET ERR the text did not arrive whole";
        }
        try {
            synchronized (this) {
                lastSet = text;
            }
            set.invoke(svc, args(set, ClipData.newPlainText("From the tablet", text), null));
            return "CLIPSET OK";
        } catch (Throwable t) {
            synchronized (this) {
                lastSet = null;
            }
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            return "CLIPSET ERR " + String.valueOf(c).replace('\n', ' ');
        }
    }

    /**
     * Starts watching the clipboard (once): after each change, a CLIP line on standard output, unless the change is only this helper's own
     * set. The listener is a binder of this process; the clipboard service calls it on one of this process's binder threads (app_process
     * runs them), and the read is made on a thread of its own.
     */
    synchronized String watch() {
        if (watching) {
            return null;
        }
        if (addListener == null) {
            return "CLIPWATCH ERR this phone cannot report clipboard changes";
        }
        try {
            final Class<?> li = Class.forName(LISTENER);
            final ListenerBinder binder = new ListenerBinder(this::changed);
            // this class's own loader (its parent is the boot loader that holds the interface); a null loader is not safe for a proxy on every ART
            Object proxy = Proxy.newProxyInstance(ShellClip.class.getClassLoader(), new Class<?>[] {li}, (o, m, a) -> {
                switch (m.getName()) {
                    case "asBinder":
                        return binder;
                    case "dispatchPrimaryClipChanged":
                        changed();
                        return null;
                    case "hashCode":
                        return Integer.valueOf(System.identityHashCode(o));
                    case "equals":
                        return Boolean.valueOf(a != null && a.length == 1 && a[0] == o);
                    case "toString":
                        return "LinkMeterClipListener";
                    default:
                        return null;
                }
            });
            binder.attachInterface((android.os.IInterface) proxy, LISTENER);
            addListener.invoke(svc, args(addListener, null, proxy));
            watching = true;
            return null;
        } catch (Throwable t) {
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            return "CLIPWATCH ERR " + String.valueOf(c).replace('\n', ' ');
        }
    }

    private void changed() {
        synchronized (readLock) {
            if (reading) {
                readQueued = true;
                return;
            }
            reading = true;
        }
        Thread t = new Thread(() -> {
            while (true) {
                report();
                synchronized (readLock) {
                    if (!readQueued) {
                        reading = false;
                        return;
                    }
                    readQueued = false;
                }
            }
        }, "linkmeter-clip");
        t.setDaemon(true);
        t.start();
    }

    private void report() {
        try {
            ClipData cd = (ClipData) get.invoke(svc, args(get, null, null));
            CharSequence t = text(cd);
            synchronized (this) {
                String now = t == null ? null : t.toString();
                if (ClipRules.isEcho(now, lastSet)) {
                    lastSet = null; // the tablet's own text: the tablet has it already
                    return;
                }
                lastSet = null;
            }
            if (t == null) {
                return; // a picture, or the phone locked: nothing to offer, and no line
            }
            String line = ClipRules.helperLine(t, sensitive(cd));
            synchronized (System.out) {
                System.out.println(line);
                System.out.flush();
            }
        } catch (Throwable ignored) {
            // the next change tries again; nothing is said about the text
        }
    }

    /** The listener's binder: the clipboard service's one call (dispatchPrimaryClipChanged, one-way) is its first transaction. */
    private static final class ListenerBinder extends android.os.Binder {
        private final Runnable onChange;

        ListenerBinder(Runnable onChange) {
            this.onChange = onChange;
        }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws android.os.RemoteException {
            if (code == FIRST_CALL_TRANSACTION) {
                onChange.run();
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }
    }
}
