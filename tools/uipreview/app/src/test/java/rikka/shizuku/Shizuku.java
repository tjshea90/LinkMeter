package rikka.shizuku;

/**
 * Test only: stands in for the Shizuku library, so that the phone's shell commands reach a pretend phone ({@code WarpPhonePreviewTest}). Without one
 * (shell is null, all the other tests) it says what the library says on a device where Shizuku does not run.
 */
public class Shizuku {
    public interface OnBinderReceivedListener { void onBinderReceived(); }

    public static void addBinderReceivedListener(OnBinderReceivedListener l) { }
    public static boolean removeBinderReceivedListener(OnBinderReceivedListener l) { return true; }
    public static void requestPermission(int code) { }
    public static int getServerPatchVersion() { return 0; }
    public static String getSELinuxContext() { return "u:r:shell:s0"; }

    public interface Shell { String exec(String cmd) throws InterruptedException; }
    public static volatile Shell shell;
    public static boolean pingBinder() { return shell != null; }
    public static int checkSelfPermission() { return 0; }
    public static int getUid() { return 2000; }
    public static int getVersion() { return 13; }

    @SuppressWarnings("unused")
    private static Process newProcess(String[] cmd, String[] env, String dir) {
        final java.io.PipedInputStream in = new java.io.PipedInputStream(1 << 16);
        final java.io.PipedOutputStream out;
        try { out = new java.io.PipedOutputStream(in); } catch (java.io.IOException e) { throw new IllegalStateException(e); }
        final Shell sh = shell;
        final Thread t = new Thread(() -> {
            String r;
            try { r = sh.exec(cmd[2]); } catch (InterruptedException e) { r = "killed"; }
            try { out.write((r + "\n[rc=0]\n").getBytes()); out.close(); } catch (java.io.IOException ignored) { }
        }, "pretend-shell");
        t.setDaemon(true);
        t.start();
        return new Process() {
            @Override public java.io.OutputStream getOutputStream() { return new java.io.ByteArrayOutputStream(); }
            @Override public java.io.InputStream getInputStream() { return in; }
            @Override public java.io.InputStream getErrorStream() { return new java.io.ByteArrayInputStream(new byte[0]); }
            @Override public int waitFor() throws InterruptedException { t.join(); return 0; }
            @Override public int exitValue() { if (t.isAlive()) throw new IllegalArgumentException("process hasn't exited"); return 0; }
            @Override public void destroy() { t.interrupt(); }
        };
    }
}
