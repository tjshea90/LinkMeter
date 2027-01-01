"""Only for the simulated phone, never for a release: the app's shell commands go to a shell that waits on this device (127.0.0.1:9977) instead of to Shizuku, which is not there."""
F = "app/src/main/java/com/tj/linkmeter/Priv.java"
s = open(F).read()
a = "    static int state() {\n        try {"
b = "    private static Process start(String[] cmd) throws IOException {\n        try {"
assert s.count(a) == 1 and s.count(b) == 1
s = s.replace(a, "    static int state() {\n        if (true) {\n            return READY;\n        }\n        try {")
s = s.replace(b, "    private static Process start(String[] cmd) throws IOException {\n        if (true) {\n            return new LabShell(cmd[2]);\n        }\n        try {")
open(F, "w").write(s)
open("app/src/main/java/com/tj/linkmeter/LabShell.java", "w").write('''package com.tj.linkmeter;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;

final class LabShell extends Process {
    private final Socket s;
    private volatile boolean over;
    private static final String PID = "/data/local/tmp/labpid.";
    private static final java.util.concurrent.atomic.AtomicInteger NEXT = new java.util.concurrent.atomic.AtomicInteger();
    private final int me = NEXT.incrementAndGet();
    private boolean kills;

    LabShell(String line) throws IOException {
        s = new Socket("127.0.0.1", 9977);
        if (line.contains("screenrecord") || line.contains("own-watch")) { // ended for real by destroy(), as Shizuku's are: these do not notice a closed pipe
            kills = true;
            line = "echo $$ > " + PID + me + "; " + line;
        }
        s.getOutputStream().write(("exec sh -c '" + line.replace("'", "'\\\\''") + "' 2>&1\\n").getBytes("UTF-8")); // what follows on this socket is the command's own input
        s.getOutputStream().flush();
        if (!line.contains("ShellMain stream")) {
            // as Shizuku's process: the end of the command is known without anybody reading its output (the video is always read)
            pumped = new Pumped();
            final InputStream in = s.getInputStream();
            Thread t = new Thread(() -> {
                byte[] b = new byte[8192];
                try {
                    for (int n; (n = in.read(b)) >= 0; ) {
                        pumped.put(java.util.Arrays.copyOf(b, n));
                    }
                } catch (IOException ignored) {
                    // closed
                }
                over = true;
                pumped.put(new byte[0]);
            }, "lab-shell");
            t.setDaemon(true);
            t.start();
        }
    }

    private Pumped pumped;

    private static final class Pumped extends InputStream {
        private final java.util.concurrent.LinkedBlockingQueue<byte[]> q = new java.util.concurrent.LinkedBlockingQueue<>();
        private byte[] now = new byte[0];
        private int at;
        private boolean end;

        void put(byte[] b) {
            q.add(b);
        }

        @Override public synchronized int read(byte[] b, int off, int len) throws IOException {
            while (at == now.length) {
                if (end) {
                    return -1;
                }
                try {
                    now = q.take();
                } catch (InterruptedException e) {
                    throw new java.io.InterruptedIOException();
                }
                at = 0;
                end = now.length == 0;
            }
            int n = Math.min(len, now.length - at);
            System.arraycopy(now, at, b, off, n);
            at += n;
            return n;
        }

        @Override public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
        }

        @Override public synchronized int available() {
            return now.length - at + (q.isEmpty() ? 0 : 1);
        }
    }

    @Override public OutputStream getOutputStream() {
        try {
            return s.getOutputStream();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override public InputStream getInputStream() {
        if (pumped != null) {
            return pumped;
        }
        try {
            final InputStream in = s.getInputStream();
            return new java.io.FilterInputStream(in) {
                @Override public int read(byte[] b, int off, int len) throws IOException {
                    int n = super.read(b, off, len);
                    over |= n < 0;
                    return n;
                }
            };
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override public InputStream getErrorStream() {
        return new java.io.ByteArrayInputStream(new byte[0]);
    }

    @Override public int waitFor() throws InterruptedException {
        while (!over) {
            Thread.sleep(50);
        }
        return 0;
    }

    @Override public int exitValue() {
        if (!over) {
            throw new IllegalThreadStateException("process hasn't exited");
        }
        return 0;
    }

    @Override public void destroy() {
        over = true;
        try {
            s.close();
        } catch (IOException ignored) {
            // closed
        }
        if (kills) {
            kills = false;
            new Thread(() -> {
                try (Socket k = new Socket("127.0.0.1", 9977)) {
                    k.getOutputStream().write(("kill -9 $(cat " + PID + me + "); rm -f " + PID + me + "; exit\\n").getBytes("UTF-8"));
                    k.getOutputStream().flush();
                    while (k.getInputStream().read() >= 0) {
                        // until it is done
                    }
                } catch (IOException ignored) {
                    // closed
                }
            }, "lab-kill").start();
        }
    }
}
''')

# what the app says to its user goes to the log too, word for word, so a check can read it (lmsay)
import glob
D = "app/src/main/java/com/tj/linkmeter/"
for f in glob.glob(D + "*.java"):
    t = open(f).read()
    n = t.replace("import android.widget.Toast;\n", "").replace("android.widget.Toast.", "Toast.")
    if f.endswith("/AppStream.java"):
        n = n.replace("    private void say(String text) {\n", "    private void say(String text) {\n        android.util.Log.i(\"lmsay\", \"WINDOW \" + text.replace('\\n', ' '));\n")
        assert "WINDOW" in n
    if f.endswith("/ScreenTab.java"):
        i = n.index("void setStatus(String")
        j = n.index("{\n", i) + 2
        arg = n[i:j].split("String ")[1].split(")")[0]
        n = n[:j] + "        android.util.Log.i(\"lmsay\", \"STATUS \" + %s);\n" % arg + n[j:]
    if n != t:
        open(f, "w").write(n)
open(D + "Toast.java", "w").write('''package com.tj.linkmeter;

final class Toast {
    static final int LENGTH_SHORT = 0;
    static final int LENGTH_LONG = 1;

    static android.widget.Toast makeText(android.content.Context c, CharSequence t, int l) {
        android.util.Log.i("lmsay", "TOAST " + t);
        return android.widget.Toast.makeText(c, t, l);
    }
}
''')

# a check can ask the app what is on its screen (uiautomator waits for a quiet screen, which a window with moving numbers never has): broadcast lm.EYES -> log lines lmui
A = D + "LinkMeterApp.java"
t = open(A).read()
assert t.count("        CrashNote.install(this);\n") == 1
open(A, "w").write(t.replace("        CrashNote.install(this);\n", "        CrashNote.install(this);\n        LabEyes.open(this);\n"))
open(D + "LabEyes.java", "w").write('''package com.tj.linkmeter;

import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.List;

final class LabEyes {
    static void open(android.content.Context c) {
        android.content.BroadcastReceiver eyes = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(android.content.Context x, android.content.Intent i) {
                String id = i.getStringExtra("id");
                try {
                    Class<?> g = Class.forName("android.view.WindowManagerGlobal");
                    java.lang.reflect.Field f = g.getDeclaredField("mViews");
                    f.setAccessible(true);
                    List<?> all = new ArrayList<Object>((List<?>) f.get(g.getMethod("getInstance").invoke(null)));
                    for (int n = all.size() - 1; n >= 0; n--) {
                        walk((View) all.get(n), id);
                    }
                } catch (Throwable t) {
                    android.util.Log.i("lmui", id + " trouble " + t);
                }
                android.util.Log.i("lmui", id + " end");
            }
        };
        android.content.IntentFilter f = new android.content.IntentFilter("lm.EYES");
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            c.registerReceiver(eyes, f, android.content.Context.RECEIVER_EXPORTED);
        } else {
            c.registerReceiver(eyes, f);
        }
    }

    private static void walk(View v, String id) {
        if (!v.isShown() || v.getWidth() == 0 || v.getHeight() == 0) {
            return;
        }
        CharSequence s = v instanceof android.widget.TextView ? ((android.widget.TextView) v).getText() : null;
        if (s == null || s.length() == 0) {
            s = v.getContentDescription();
        }
        if (s != null && s.length() > 0) {
            int[] at = new int[2];
            v.getLocationOnScreen(at);
            android.util.Log.i("lmui", id + " " + at[0] + " " + at[1] + " " + (at[0] + v.getWidth()) + " " + (at[1] + v.getHeight()) + " " + s.toString().replace((char) 10, ' '));
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int n = g.getChildCount() - 1; n >= 0; n--) {
                walk(g.getChildAt(n), id);
            }
        }
    }
}
''')
# the phone's journal goes to the log at once (tag lmnote)
J = D + "HotspotJournal.java"
t = open(J).read()
k = "    static void note(String what) {\n"
assert t.count(k) == 1
t = t.replace(k, k + "        lab(what);\n")
t = t.replace(k, "    private static final StringBuilder LAB = new StringBuilder();\n    static synchronized void lab(String what) {\n        android.util.Log.w(\"lmnote\", what);\n        LAB.append(new java.text.SimpleDateFormat(\"HH:mm:ss.SSS\", java.util.Locale.US).format(new java.util.Date())).append(' ').append(what).append((char) 10);\n        if (LAB.length() > 6000) {\n            LAB.delete(0, LAB.length() - 4000);\n        }\n    }\n    static synchronized String lab() {\n        return LAB.toString();\n    }\n\n" + k)
open(J, "w").write(t)
J = D + "Screen.java"
t = open(J).read()
k = "Last videos (oldest first):\\n\" + RING.report();"
assert t.count(k) == 1, t.count(k)
open(J, "w").write(t.replace(k, k[:-1] + " + \"\\nLAB\\n\" + HotspotJournal.lab() + \"\\nLABEND\";"))
J = D + "ScreenEncoder.java"
t = open(J).read()
k = "                    System.err.println(\"no picture of the kept app: "
if k in t:
    open(J, "w").write(t.replace(k, "                    android.util.Log.w(\"lmnote\", \"HELPER off and on \" + offAndOn);\n" + k))
# how long the helper took to let an app wait and to show it again
J = D + "BuiltInVideo.java"
t = open(J).read()
if "awaitNote(true, ms) == ScreenEncoder.HELD;" in t:  # not in the released one
    t = t.replace("        return awaitNote(true, ms) == ScreenEncoder.HELD;\n", "        long labT = android.os.SystemClock.elapsedRealtime(); boolean labHeld = awaitNote(true, ms) == ScreenEncoder.HELD;\n        HotspotJournal.lab(\"held \" + labHeld + \" after \" + (android.os.SystemClock.elapsedRealtime() - labT) + \" ms\"); return labHeld;\n")
    t = t.replace("        return awaitNote(false, ms);\n", "        long labT = android.os.SystemClock.elapsedRealtime(); int labNote = awaitNote(false, ms);\n        HotspotJournal.lab(\"resumed \" + labNote + \" after \" + (android.os.SystemClock.elapsedRealtime() - labT) + \" ms\"); return labNote;\n")
    assert t.count("labT") == 4, t.count("labT")
    open(J, "w").write(t)

# round 77: what the watcher of the apps in front saw, each time it looked (tag lmfront)
J = D + "FrontWatch.java"
import os
if os.path.exists(J):
    t = open(J).read()
    k = "            boolean top = true;\n"
    assert t.count(k) == 1
    t = t.replace(k, "            StringBuilder lab = new StringBuilder();\n            for (ActivityManager.RunningTaskInfo t : tasks) {\n                lab.append(' ').append(t.topActivity == null ? \"-\" : t.topActivity.getPackageName()).append('/').append(field(t, \"displayId\", -9)).append('/').append(field(t, \"isVisible\", -9));\n            }\n            android.util.Log.i(\"lmfront\", (told ? \"told\" : \"ASKS EVERY SECOND\") + lab);\n" + k)
    open(J, "w").write(t)
