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

    LabShell(String line) throws IOException {
        s = new Socket("127.0.0.1", 9977);
        s.getOutputStream().write(("exec sh -c '" + line.replace("'", "'\\\\''") + "' 2>&1\\n").getBytes("UTF-8")); // what follows on this socket is the command's own input
        s.getOutputStream().flush();
    }

    @Override public OutputStream getOutputStream() {
        try {
            return s.getOutputStream();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override public InputStream getInputStream() {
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
    }
}
''')
